package home.desk.clock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** A public OAuth client with PKCE and a callback on this phone only. */
final class T3Authorization implements AutoCloseable {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CALLBACK = "/pixeldesk-callback";
    private boolean closed;
    private ServerSocket receiver;

    T3Connect.Grant signIn(URI resource, Consumer<URI> openBrowser)
            throws IOException, JSONException, GeneralSecurityException {
        URI origin = resource.resolve("/");
        JSONObject metadata = getJson(origin.resolve("/.well-known/oauth-authorization-server"), null, null);
        String server = origin.toASCIIString();
        String issuer = server.substring(0, server.length() - 1);
        if (!issuer.equals(metadata.getString("issuer")))
            throw new StatusRoute.Failure(StatusRoute.Problem.INVALID);
        URI register = fromIssuer(origin, metadata.getString("registration_endpoint"));
        URI authorize = fromIssuer(origin, metadata.getString("authorization_endpoint"));
        URI tokenEndpoint = fromIssuer(origin, metadata.getString("token_endpoint"));

        String state = random(), verifier = random();
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        try (ServerSocket callback = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            synchronized (this) {
                if (closed) throw new IOException("Canceled");
                receiver = callback;
            }
            String redirect = "http://127.0.0.1:" + callback.getLocalPort() + CALLBACK;
            JSONObject registration = new JSONObject().put("client_name", "PixelDesk")
                    .put("redirect_uris", new JSONArray().put(redirect))
                    .put("grant_types", new JSONArray().put("authorization_code"))
                    .put("response_types", new JSONArray().put("code"))
                    .put("token_endpoint_auth_method", "none");
            String clientId = getJson(register, "application/json", registration.toString()).getString("client_id");
            if (callback.isClosed()) throw new IOException("Canceled");
            openBrowser.accept(URI.create(authorize + "?" + form(
                    "response_type", "code", "client_id", clientId, "redirect_uri", redirect,
                    "code_challenge_method", "S256", "code_challenge", challenge, "scope", T3Connect.READ_SCOPE,
                    "resource", resource.toASCIIString(), "state", state)));
            String code = awaitCode(callback, state, issuer);
            JSONObject token = getJson(tokenEndpoint, "application/x-www-form-urlencoded", form(
                    "grant_type", "authorization_code", "client_id", clientId, "redirect_uri", redirect,
                    "resource", resource.toASCIIString(), "code", code, "code_verifier", verifier));
            long seconds = token.getLong("expires_in");
            String access = token.getString("access_token");
            if (!T3Connect.READ_SCOPE.equals(token.optString("scope").trim()) ||
                    !"Bearer".equalsIgnoreCase(token.getString("token_type")) ||
                    !access.matches("[!-~]{1,8192}") || seconds < 1 || seconds > 365L * 86400)
                throw new StatusRoute.Failure(StatusRoute.Problem.AUTHORIZATION);
            long expiry = System.currentTimeMillis() + seconds * 1000;
            T3Connect route = new T3Connect(resource, new T3Connect.Grant(access, "", expiry));
            String environment = route.environment();
            route.snapshot();
            return new T3Connect.Grant(access, environment, expiry);
        }
    }

    private static String awaitCode(ServerSocket callback, String state, String issuer) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        while (true) {
            long millis = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (millis < 1) throw new SocketTimeoutException();
            callback.setSoTimeout((int) millis);
            try (Socket request = callback.accept()) {
                request.setSoTimeout(1000);
                BufferedReader input = new BufferedReader(new InputStreamReader(request.getInputStream(), StandardCharsets.UTF_8));
                Map<String, String> query = callbackQuery(StatusRoute.readLine(input, 16 * 1024));
                boolean matched = state.equals(query.get("state")) &&
                        (!query.containsKey("iss") || issuer.equals(query.get("iss")));
                String code = query.get("code");
                respond(request, matched && code != null && !code.isEmpty());
                if (!matched) continue;
                if (code == null || code.isEmpty()) throw new StatusRoute.Failure(StatusRoute.Problem.AUTHORIZATION);
                return code;
            } catch (SocketTimeoutException error) {
                if (System.nanoTime() >= deadline) throw error;
            }
        }
    }

    private static Map<String, String> callbackQuery(String request) throws IOException {
        Map<String, String> query = new HashMap<>();
        if (request == null) return query;
        String[] parts = request.split(" ");
        if (parts.length != 3 || !"GET".equals(parts[0]) || !parts[1].startsWith(CALLBACK + "?")) return query;
        try {
            for (String part : parts[1].substring(CALLBACK.length() + 1).split("&")) {
                int equals = part.indexOf('=');
                if (equals < 1) continue;
                query.put(URLDecoder.decode(part.substring(0, equals), "UTF-8"),
                        URLDecoder.decode(part.substring(equals + 1), "UTF-8"));
            }
        } catch (IllegalArgumentException invalidEncoding) {
            query.clear();
        }
        return query;
    }

    private static void respond(Socket request, boolean approved) throws IOException {
        String status = approved ? "200 OK" : "400 Bad Request";
        String message = approved ? "已收到授权，请返回 PixelDesk。 / Authorization received. Return to PixelDesk."
                : "未收到授权。 / Authorization was not completed.";
        byte[] body = ("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                + "<p>" + message + "</p><p><a href='pixeldesk://return'>打开 PixelDesk / Open PixelDesk</a></p>")
                .getBytes(StandardCharsets.UTF_8);
        request.getOutputStream().write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8"
                + "\r\nContent-Length: " + body.length + "\r\nCache-Control: no-store"
                + "\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        request.getOutputStream().write(body);
    }

    private static URI fromIssuer(URI origin, String value) throws IOException {
        try {
            URI target = URI.create(value);
            if (!origin.equals(target.resolve("/")) || target.getRawUserInfo() != null ||
                    target.getRawQuery() != null || target.getRawFragment() != null)
                throw new StatusRoute.Failure(StatusRoute.Problem.INVALID);
            return target;
        } catch (IllegalArgumentException error) {
            throw new StatusRoute.Failure(StatusRoute.Problem.INVALID);
        }
    }

    private static JSONObject getJson(URI url, String contentType, String body) throws IOException, JSONException {
        HttpURLConnection connection = T3Connect.request(url, body == null ? "GET" : "POST");
        try {
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) T3Connect.send(connection, contentType, body);
            T3Connect.requireSuccess(connection);
            return T3Connect.readObject(connection.getInputStream(), false, 0);
        } finally {
            connection.disconnect();
        }
    }

    private static String random() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String form(String... fields) throws IOException {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < fields.length; i += 2) {
            if (i > 0) out.append('&');
            out.append(URLEncoder.encode(fields[i], "UTF-8")).append('=')
                    .append(URLEncoder.encode(fields[i + 1], "UTF-8"));
        }
        return out.toString();
    }

    @Override public synchronized void close() {
        closed = true;
        if (receiver != null) try {
            receiver.close();
        } catch (IOException ignored) {}
    }
}
