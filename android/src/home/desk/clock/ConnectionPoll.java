package home.desk.clock;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** All route decisions and listener callbacks run on the owning (UI) thread. */
final class ConnectionPoll {
    static final long PROBE_INTERVAL_MS = 30_000;
    private static final long MIN_GAIN_MS = 50;

    interface Listener {
        void connected(StatusRoute route, JSONObject snapshot);
        void offline(Map<StatusRoute, StatusRoute.Problem> problems);
        default void directMetadata(JSONObject snapshot) {}
    }

    private static final class Reply {
        final JSONObject snapshot;
        final long millis;

        Reply(JSONObject snapshot, long millis) {
            this.snapshot = snapshot;
            this.millis = millis;
        }
    }

    private static final class Round {
        final StatusRoute primary;
        final boolean compare;
        final Map<StatusRoute, Future<?>> requests = new LinkedHashMap<>();
        final Map<StatusRoute, Reply> replies = new LinkedHashMap<>();
        final Map<StatusRoute, StatusRoute.Problem> failures = new LinkedHashMap<>();
        int outstanding;
        boolean delivered, metadataDelivered;

        Round(StatusRoute primary, boolean compare) {
            this.primary = primary;
            this.compare = compare;
        }
    }

    private final List<StatusRoute> routes;
    private final ExecutorService workers;
    private final Consumer<Runnable> dispatch;
    private final BiConsumer<Runnable, Long> later;
    private final LongSupplier clock;
    private final Listener listener;
    private StatusRoute preferred, quicker;
    private int wins;
    private long probeAfter;
    private Round round;

    ConnectionPoll(List<StatusRoute> routes, ExecutorService workers, Consumer<Runnable> dispatch,
                   BiConsumer<Runnable, Long> later, LongSupplier clock, Listener listener) {
        this.routes = new ArrayList<>(routes);
        this.workers = workers;
        this.dispatch = dispatch;
        this.later = later;
        this.clock = clock;
        this.listener = listener;
    }

    void check(boolean race) {
        if (round != null) {
            if (!race && !round.delivered) return;
            Round previous = round;
            cancel();
            // Slow standbys should never delay the next update after a task snapshot was shown.
            if (!race) finish(previous);
        }
        boolean compare = !race && preferred != null && routes.size() > 1 && clock.getAsLong() >= probeAfter;
        Round attempt = new Round(race ? null : preferred, compare);
        round = attempt;
        if (attempt.primary == null || compare) {
            for (StatusRoute route : routes) launch(attempt, route);
        } else {
            launch(attempt, attempt.primary);
        }
        if (attempt.outstanding == 0) finish(attempt);
    }

    void cancel() {
        if (round == null) return;
        for (Future<?> request : round.requests.values()) request.cancel(true);
        round = null;
    }

    private void launch(Round attempt, StatusRoute route) {
        attempt.outstanding++;
        Future<?> request = workers.submit(() -> {
            Reply reply = null;
            StatusRoute.Problem problem = null;
            long start = System.nanoTime();
            try {
                JSONObject snapshot = route.snapshot();
                reply = new Reply(snapshot, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            } catch (Exception error) {
                problem = StatusRoute.problem(error);
            }
            Reply result = reply;
            StatusRoute.Problem failure = problem;
            dispatch.accept(() -> receive(attempt, route, result, failure));
        });
        attempt.requests.put(route, request);
        later.accept(() -> {
            if (round != attempt || answered(attempt, route)) return;
            request.cancel(true);
            receive(attempt, route, null, StatusRoute.Problem.TIMEOUT);
        }, route.cloud ? 12_000L : 6_000L);
    }

    private boolean answered(Round attempt, StatusRoute route) {
        return attempt.replies.containsKey(route) || attempt.failures.containsKey(route);
    }

    private void receive(Round attempt, StatusRoute route, Reply reply, StatusRoute.Problem failure) {
        if (round != attempt || answered(attempt, route)) return;
        attempt.outstanding--;
        if (reply == null) {
            attempt.failures.put(route, failure);
            if (route == attempt.primary) {
                for (StatusRoute backup : routes) {
                    if (!attempt.requests.containsKey(backup)) launch(attempt, backup);
                }
            }
        } else {
            attempt.replies.put(route, reply);
            if (!route.cloud && !attempt.metadataDelivered &&
                    (attempt.primary == null || route == attempt.primary || preferred == null || preferred.cloud ||
                            attempt.failures.containsKey(attempt.primary))) {
                attempt.metadataDelivered = true;
                listener.directMetadata(reply.snapshot);
            }
        }
        if (!attempt.delivered) {
            StatusRoute winner = attempt.replies.containsKey(attempt.primary) ? attempt.primary : null;
            if (attempt.primary == null || attempt.failures.containsKey(attempt.primary))
                winner = quickest(attempt.replies);
            if (winner != null) {
                if (winner != preferred || attempt.primary == null) select(winner);
                attempt.delivered = true;
                if (!winner.cloud && !attempt.metadataDelivered) {
                    attempt.metadataDelivered = true;
                    listener.directMetadata(attempt.replies.get(winner).snapshot);
                }
                listener.connected(winner, attempt.replies.get(winner).snapshot);
            }
        }
        if (attempt.outstanding == 0) finish(attempt);
    }

    private static StatusRoute quickest(Map<StatusRoute, Reply> replies) {
        StatusRoute best = null;
        long time = Long.MAX_VALUE;
        for (Map.Entry<StatusRoute, Reply> entry : replies.entrySet()) {
            if (entry.getValue().millis < time) {
                best = entry.getKey();
                time = entry.getValue().millis;
            }
        }
        return best;
    }

    private void select(StatusRoute route) {
        preferred = route;
        quicker = null;
        wins = 0;
        probeAfter = clock.getAsLong() + PROBE_INTERVAL_MS;
    }

    private void finish(Round attempt) {
        round = null;
        if (!attempt.delivered) {
            select(null);
            Map<StatusRoute, StatusRoute.Problem> failures = new LinkedHashMap<>();
            for (StatusRoute route : routes) failures.put(route, attempt.failures.get(route));
            listener.offline(failures);
            return;
        }
        if (!attempt.compare || preferred != attempt.primary) return;
        probeAfter = clock.getAsLong() + PROBE_INTERVAL_MS;
        StatusRoute best = quickest(attempt.replies);
        long current = attempt.replies.get(preferred).millis;
        long candidate = attempt.replies.get(best).millis;
        // Switch a working route only after a meaningful gain on two successive comparisons.
        if (best != preferred && current - candidate >= MIN_GAIN_MS && candidate <= current * 0.75) {
            wins = best == quicker ? wins + 1 : 1;
            quicker = best;
            if (wins >= 2) select(best);
        } else {
            quicker = null;
            wins = 0;
        }
    }
}
