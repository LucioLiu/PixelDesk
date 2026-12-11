package home.desk.clock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** The official T3 Connect MCP endpoint, authorized for orchestration:read only. */
final class T3Connect extends StatusRoute {
    static final String READ_SCOPE = "orchestration:read";
    private static final String PROTOCOL = "2025-06-18";
    private static final int RESPONSE_LIMIT = 1024 * 1024;
    private static final Set<String> RUNNING = new LinkedHashSet<>(Arrays.asList("queued", "preparing", "starting", "running"));

    static final class Grant {
        final String token, environment;
        final long expiresAt;

        Grant(String token, String environment, long expiresAt) {
            this.token = token;
            this.environment = environment;
            this.expiresAt = expiresAt;
        }

        Grant(JSONObject saved) throws JSONException {
            this(saved.getString("token"), saved.optString("environment"), saved.getLong("expiresAt"));
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("token", token).put("environment", environment).put("expiresAt", expiresAt);
        }
    }

    static URI endpoint(String address) throws IOException {
        try {
            URI url = new URI(address.trim());
            String path = url.getRawPath();
            if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null || url.getRawUserInfo() != null ||
                    url.getRawQuery() != null || url.getRawFragment() != null ||
                    !("/mcp".equals(path) || "/mcp/".equals(path)))
                throw new IOException("Expected a T3 Connect HTTPS MCP URL");
            int port = url.getPort() == 443 ? -1 : url.getPort();
            if (port == 0 || port > 65535) throw new IOException("Invalid port");
            return new URI("https", null, url.getHost().toLowerCase(Locale.ROOT), port, "/mcp", null, null);
        } catch (URISyntaxException error) {
            throw new IOException("Invalid T3 Connect URL", error);
        }
    }

    final URI url;
    final Grant grant;
    private final AtomicInteger nextId = new AtomicInteger();
    private volatile Session session;

    T3Connect(URI url, Grant grant) {
        super("T3 Connect", true);
        this.url = url;
        this.grant = grant;
    }

    private static final class Session {
        final String id;

        Session(String id) {
            this.id = id;
        }
    }

    static final class HttpError extends IOException {
        final int status;

        HttpError(int status) {
            this.status = status;
        }
    }

    static HttpURLConnection request(URI url, String method) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.toURL().openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(CONNECT_TIMEOUT);
        connection.setReadTimeout(READ_TIMEOUT);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        return connection;
    }

    static void send(HttpURLConnection connection, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", contentType);
        connection.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream output = connection.getOutputStream()) {
            output.write(bytes);
        }
    }

    static void requireSuccess(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) throw new HttpError(status);
    }

    static JSONObject readObject(InputStream input, boolean eventStream, int id)
            throws IOException, JSONException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            StringBuilder data = new StringBuilder();
            String line;
            int consumed = 0;
            while ((line = readLine(reader, RESPONSE_LIMIT)) != null) {
                consumed += line.length() + 1;
                if (consumed > RESPONSE_LIMIT) throw new Failure(Problem.INVALID);
                if (!eventStream) {
                    data.append(line).append('\n');
                } else if (line.startsWith("data:")) {
                    data.append(line.substring(5)).append('\n');
                } else if (line.isEmpty() && data.length() > 0) {
                    JSONObject message = new JSONObject(data.toString());
                    if (message.optInt("id", -1) == id) return message;
                    data.setLength(0);
                }
            }
            if (data.length() > 0) return new JSONObject(data.toString());
            throw new Failure(Problem.NO_REPLY);
        }
    }

    private JSONObject rpc(String method, JSONObject params, Session current, String[] sessionId, boolean notify)
            throws IOException, JSONException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("Canceled");
        int id = nextId.incrementAndGet();
        JSONObject body = new JSONObject().put("jsonrpc", "2.0").put("method", method);
        if (!notify) body.put("id", id);
        if (params != null) body.put("params", params);
        HttpURLConnection connection = request(url, "POST");
        try {
            connection.setRequestProperty("Authorization", "Bearer " + grant.token);
            connection.setRequestProperty("Accept", "application/json, text/event-stream");
            connection.setRequestProperty("MCP-Protocol-Version", PROTOCOL);
            if (current != null && current.id != null) connection.setRequestProperty("Mcp-Session-Id", current.id);
            send(connection, "application/json", body.toString());
            requireSuccess(connection);
            if (sessionId != null) sessionId[0] = connection.getHeaderField("Mcp-Session-Id");
            if (notify) return null;
            String contentType = connection.getContentType();
            JSONObject response = readObject(connection.getInputStream(),
                    contentType != null && contentType.startsWith("text/event-stream"), id);
            if (response.optInt("id", -1) != id || !"2.0".equals(response.optString("jsonrpc")))
                throw new Failure(Problem.INVALID);
            if (response.has("error")) throw new Failure(Problem.TASK_SOURCE);
            return response.getJSONObject("result");
        } finally {
            connection.disconnect();
        }
    }

    private Session initialize() throws IOException, JSONException {
        String[] id = new String[1];
        JSONObject params = new JSONObject().put("protocolVersion", PROTOCOL).put("capabilities", new JSONObject())
                .put("clientInfo", new JSONObject().put("name", "PixelDesk").put("version", "1"));
        JSONObject response = rpc("initialize", params, null, id, false);
        if (!PROTOCOL.equals(response.optString("protocolVersion"))) throw new Failure(Problem.INVALID);
        Session opened = new Session(id[0]);
        rpc("notifications/initialized", null, opened, null, true);
        session = opened;
        return opened;
    }

    private void checkGrant() throws Failure {
        if (grant == null || System.currentTimeMillis() >= grant.expiresAt)
            throw new Failure(Problem.AUTHORIZATION);
    }

    private JSONObject tool(Session current, String name, JSONObject args) throws IOException, JSONException {
        JSONObject result = rpc("tools/call", new JSONObject().put("name", name).put("arguments", args), current, null, false);
        if (result.optBoolean("isError")) throw new Failure(Problem.TASK_SOURCE);
        JSONObject content = result.optJSONObject("structuredContent");
        if (content != null) return content;
        JSONArray text = result.getJSONArray("content");
        return new JSONObject(text.getJSONObject(0).getString("text"));
    }

    String environment() throws IOException, JSONException {
        checkGrant();
        Session current = session;
        if (current == null) current = initialize();
        return tool(current, "t3_environment_read", new JSONObject()).getString("environmentId");
    }

    @Override JSONObject fetch() throws IOException, JSONException {
        checkGrant();
        Session current = session;
        try {
            return threads(current == null ? initialize() : current);
        } catch (HttpError error) {
            if (error.status == 401 || error.status == 403) throw new Failure(Problem.AUTHORIZATION);
            // An MCP session is discarded by the host on restart, even when the OAuth grant is still valid.
            if (error.status == 404 && current != null && current.id != null && session == current) session = null;
            if (error.status == 429 || error.status >= 500) throw new Failure(Problem.NO_REPLY);
            throw error;
        }
    }

    private JSONObject threads(Session current) throws IOException, JSONException {
        JSONObject args = new JSONObject().put("allProjects", true).put("includeSubagents", false).put("limit", 24);
        JSONObject page = tool(current, "t3_thread_list", args);
        JSONArray threads = page.getJSONArray("threads");
        JSONArray active = threads;
        if (page.has("nextCursor") && !page.isNull("nextCursor")) {
            JSONArray states = new JSONArray(RUNNING).put("waiting");
            active = tool(current, "t3_thread_list", args.put("statuses", states).put("limit", 16)).getJSONArray("threads");
        }
        return snapshotFromThreads(active, threads);
    }

    static JSONObject snapshotFromThreads(JSONArray active, JSONArray recentThreads) throws JSONException {
        JSONArray tasks = new JSONArray(), live = new JSONArray(), recent = new JSONArray();
        Set<String> activeIds = new LinkedHashSet<>();
        boolean waiting = false;
        for (int i = 0; i < active.length() && live.length() < 16; i++) {
            JSONObject row = active.getJSONObject(i);
            String status = row.getString("status");
            if (!"waiting".equals(status) && !RUNNING.contains(status)) continue;
            String id = row.getString("threadId"), title = row.getString("title");
            if (!activeIds.add(id)) continue;
            // A T3 thread can be waiting on its own background work without asking the user.
            boolean needsInput = row.optBoolean("waitingForInput");
            waiting |= needsInput;
            tasks.put(task(id, title, needsInput ? "waiting" : "running"));
            live.put(new JSONArray().put(title).put(needsInput ? 1 : 0));
        }
        for (int i = 0; i < recentThreads.length() && recent.length() < 16; i++) {
            JSONObject row = recentThreads.getJSONObject(i);
            String status = row.getString("status");
            if (!"completed".equals(status) && !"failed".equals(status)) continue;
            String id = row.getString("threadId"), title = row.getString("title");
            if (!activeIds.add(id)) continue;
            tasks.put(task(id, title, status));
            // The MCP list returns a run ID but not a completion timestamp or a synchronized unread flag.
            recent.put(new JSONArray().put(id).put(status).put("").put(title).put(row.optString("latestRunId", "")));
        }
        String state = waiting ? "wait" : live.length() > 0 ? "busy" : "idle";
        return new JSONObject().put("state", state).put("tasks", tasks).put("live", live).put("recent", recent);
    }

    private static JSONObject task(String id, String title, String status) throws JSONException {
        return new JSONObject().put("id", id).put("agent", "T3").put("title", title).put("status", status);
    }
}
