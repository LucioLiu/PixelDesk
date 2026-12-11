package home.desk.clock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

abstract class StatusRoute {
    static final int CONNECT_TIMEOUT = 2000;
    static final int READ_TIMEOUT = 3500;
    private static final List<String> STATES = Arrays.asList("idle", "busy", "wait", "done", "error");

    enum Problem { ADDRESS, NETWORK, TIMEOUT, NO_REPLY, TASK_SOURCE, AUTHORIZATION, INVALID, WRONG_HOST }

    static final class Failure extends IOException {
        final Problem problem;

        Failure(Problem problem) {
            this.problem = problem;
        }
    }

    final String label;
    final boolean cloud;

    StatusRoute(String label, boolean cloud) {
        this.label = label;
        this.cloud = cloud;
    }

    abstract JSONObject fetch() throws IOException, JSONException;

    final JSONObject snapshot() throws IOException, JSONException {
        JSONObject data = fetch();
        JSONArray live = data.getJSONArray("live");
        JSONArray recent = data.getJSONArray("recent");
        if (!STATES.contains(data.getString("state")) || (!cloud && data.optJSONArray("quotas") == null))
            throw new JSONException("Invalid status snapshot");
        for (int i = 0; i < live.length(); i++) live.getJSONArray(i).getString(0);
        for (int i = 0; i < recent.length(); i++) recent.getJSONArray(i).getString(0);
        return data;
    }

    static Problem problem(Exception error) {
        if (error instanceof Failure) return ((Failure) error).problem;
        if (error instanceof UnknownHostException) return Problem.ADDRESS;
        if (error instanceof SocketTimeoutException) return Problem.TIMEOUT;
        if (error instanceof JSONException) return Problem.INVALID;
        return Problem.NETWORK;
    }

    // A status server or event stream can return a line without a terminator.
    static String readLine(BufferedReader reader, int limit) throws IOException {
        StringBuilder line = new StringBuilder();
        int ch;
        while ((ch = reader.read()) != -1 && ch != '\n') {
            if (line.length() >= limit) throw new Failure(Problem.INVALID);
            if ((line.length() & 1023) == 0 && Thread.currentThread().isInterrupted())
                throw new InterruptedIOException();
            line.append((char) ch);
        }
        if (ch == -1 && line.length() == 0) return null;
        int length = line.length();
        if (length > 0 && line.charAt(length - 1) == '\r') line.setLength(length - 1);
        return line.toString();
    }

    static final class Direct extends StatusRoute {
        private final String host, key, environment;
        private final int port;

        Direct(String host, int port, String key, String environment) {
            super(host, false);
            this.host = host;
            this.port = port;
            this.key = key;
            this.environment = environment;
        }

        @Override JSONObject fetch() throws IOException, JSONException {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT);
                socket.setSoTimeout(READ_TIMEOUT);
                socket.getOutputStream().write((key + "\n").getBytes(StandardCharsets.UTF_8));
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                String line = readLine(reader, 512 * 1024);
                if (line == null) throw new Failure(Problem.NO_REPLY);
                JSONObject data = new JSONObject(line);
                String reported = data.optString("environmentId", "");
                if ("task_source_unavailable".equals(data.optString("error")))
                    throw new Failure(Problem.TASK_SOURCE);
                if (!environment.isEmpty()) {
                    if (!reported.isEmpty() && !environment.equals(reported)) throw new Failure(Problem.WRONG_HOST);
                    JSONArray tasks = data.optJSONArray("tasks");
                    if (tasks != null) for (int i = 0; i < tasks.length(); i++) {
                        if (!"T3".equals(tasks.getJSONObject(i).optString("agent"))) throw new Failure(Problem.WRONG_HOST);
                    }
                }
                return data;
            }
        }
    }
}
