package home.desk.clock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

public class ConnectionPollTest {
    private static final class Workers extends AbstractExecutorService {
        private final List<Runnable> work = new ArrayList<>();

        @Override public void execute(Runnable command) { work.add(command); }
        @Override public void shutdown() {}
        @Override public List<Runnable> shutdownNow() { return work; }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long time, TimeUnit unit) { return false; }

        void run(int index) { work.remove(index).run(); }
    }

    private static final class Route extends StatusRoute {
        boolean available = true;
        long pause;

        Route(String label) { super(label,false); }

        @Override JSONObject fetch() throws IOException {
            if (pause > 0) try {
                Thread.sleep(pause);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
            if (!available) throw new Failure(Problem.NETWORK);
            return new JSONObject().put("state","idle").put("live",new JSONArray()).put("recent",new JSONArray())
                    .put("quotas",new JSONArray());
        }
    }

    private static final class DeskFixture implements ConnectionPoll.Listener {
        final Route first = new Route("LAN"), second = new Route("Tailscale");
        final Workers workers = new Workers();
        final List<Runnable> responses = new ArrayList<>();
        final List<Runnable> deadlines = new ArrayList<>();
        final List<StatusRoute> updates = new ArrayList<>();
        final ConnectionPoll poll = new ConnectionPoll(Arrays.asList(first,second),workers,responses::add,
                (timer, delay)->deadlines.add(timer),this::now,this);
        long time;
        Map<StatusRoute,StatusRoute.Problem> failures;

        private long now() { return time; }
        @Override public void connected(StatusRoute route,JSONObject snapshot) { updates.add(route); }
        @Override public void offline(Map<StatusRoute,StatusRoute.Problem> problems) { failures=problems; }

        void deliver(int index) { workers.run(index); responses.remove(0).run(); }
        void lastRoute(StatusRoute route) {
            if (updates.isEmpty() || updates.get(updates.size()-1)!=route) throw new AssertionError("Unexpected route");
        }
        void pending(int count) {
            if (workers.work.size()!=count) throw new AssertionError("Unexpected number of requests: "+workers.work.size());
        }
    }

    public static void main(String[] args) {
        DeskFixture f = new DeskFixture();
        f.poll.check(true);
        f.pending(2);
        f.deliver(1);
        f.lastRoute(f.second);
        f.deliver(0);
        f.lastRoute(f.second);
        if (f.updates.size()!=1) throw new AssertionError("A slow reply replaced the first valid reply");

        f.second.available=false;
        f.poll.check(false);
        f.pending(1);
        f.deliver(0);
        f.pending(1);
        f.deliver(0);
        f.lastRoute(f.first);
        if (f.failures!=null) throw new AssertionError("Reported offline before testing the backup");

        f.first.available=false;
        f.poll.check(true);
        f.deliver(0);
        if (f.failures!=null) throw new AssertionError("Went offline while a route was still being tested");
        f.deliver(0);
        if (f.failures==null || f.failures.size()!=2) throw new AssertionError("Missing diagnostics");

        f.first.available=true;
        f.poll.check(false);
        f.workers.run(0);
        f.poll.check(true);
        int before=f.updates.size();
        f.responses.remove(0).run();
        if (f.updates.size()!=before) throw new AssertionError("An earlier poll overrode a manual retry");
        f.workers.run(0); // Canceled request for the other address.
        f.deliver(0);
        f.deliver(0);
        f.lastRoute(f.first);

        DeskFixture stable=new DeskFixture();
        stable.poll.check(true);
        stable.deliver(0);
        stable.deliver(0);
        stable.first.pause=90;
        for(int i=0;i<2;i++){
            stable.time+=ConnectionPoll.PROBE_INTERVAL_MS;
            stable.poll.check(false);
            stable.pending(2);
            stable.deliver(1);
            stable.lastRoute(stable.first);
            stable.deliver(0);
            stable.lastRoute(stable.first);
        }
        stable.poll.check(false);
        stable.pending(1);
        stable.deliver(0);
        stable.lastRoute(stable.second);

        DeskFixture timed=new DeskFixture();
        timed.poll.check(true);
        timed.deliver(0);
        timed.deadlines.get(1).run();
        timed.workers.run(0); // The unresponsive request was canceled.
        timed.poll.check(false);
        timed.pending(1);
        timed.deliver(0);
        timed.lastRoute(timed.first);
        if(timed.failures!=null)throw new AssertionError("A stalled backup prevented regular updates");

        DeskFixture linger=new DeskFixture();
        linger.poll.check(true);
        linger.deliver(0);
        linger.poll.check(false);
        linger.pending(2);
        linger.workers.run(0); // The stale standby may still be in the worker queue.
        linger.deliver(0);
        if(linger.updates.size()!=2)throw new AssertionError("A slow comparison delayed the next poll");
    }
}
