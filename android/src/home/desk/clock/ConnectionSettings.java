package home.desk.clock;

import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class ConnectionSettings {
    private static final int DEFAULT_PORT = 13774;
    private static final int MAX_DIRECT_ROUTES = 4;
    private static final String KEY_ALIAS = "pixeldesk.t3-connect";

    static final class Direct {
        final List<String> hosts;
        final int port;
        final String key;

        Direct(List<String> addresses, int port, String key) throws IOException {
            if (port < 1 || port > 65535) throw new IOException("Invalid port");
            Set<String> unique = new LinkedHashSet<>();
            for (String value : addresses) {
                String host = value.trim().toLowerCase(Locale.ROOT);
                if (host.isEmpty()) continue;
                if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
                if (!host.matches("[a-z0-9_.:%-]{1,253}")) throw new IOException("Invalid address");
                unique.add(host);
            }
            if (unique.size() > MAX_DIRECT_ROUTES || (!unique.isEmpty() && (key.isEmpty() ||
                    key.getBytes(StandardCharsets.UTF_8).length > 96 || key.indexOf('\n') >= 0 || key.indexOf('\r') >= 0)))
                throw new IOException("Invalid address count or token");
            hosts = new ArrayList<>(unique);
            this.port = port;
            this.key = key;
        }

        static Direct fromPairingLink(String raw) throws IOException {
            Uri uri = Uri.parse(raw);
            if (!"pixeldesk".equals(uri.getScheme()) || !"pair".equals(uri.getHost()))
                throw new IOException("Invalid pairing link");
            String host = uri.getQueryParameter("host"), token = uri.getFragment(), port = uri.getQueryParameter("port");
            if (host == null || host.isEmpty() || token == null || !token.matches("[A-Za-z0-9_-]{16,96}"))
                throw new IOException("Invalid pairing link");
            List<String> hosts = new ArrayList<>();
            hosts.add(host);
            hosts.addAll(uri.getQueryParameters("alsoHost"));
            return new Direct(hosts, port == null ? DEFAULT_PORT : Integer.parseInt(port), token);
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("addresses", new JSONArray(hosts)).put("port", port).put("key", key);
        }

        static Direct fromJson(JSONObject config) throws IOException, JSONException {
            List<String> hosts = new ArrayList<>();
            hosts.add(config.optString("host", ""));
            JSONArray more = config.optJSONArray("addresses");
            if (more != null) for (int i = 0; i < more.length(); i++) hosts.add(more.getString(i));
            return new Direct(hosts, config.optInt("port", DEFAULT_PORT), config.optString("key", ""));
        }

        List<StatusRoute> routes(String environment) {
            List<StatusRoute> routes = new ArrayList<>();
            for (String host : hosts) routes.add(new StatusRoute.Direct(host, port, key, environment));
            return routes;
        }
    }

    final Direct direct;
    final URI cloudUrl;
    final T3Connect.Grant grant;

    ConnectionSettings(JSONObject config, SharedPreferences prefs, String prefix) throws IOException, JSONException {
        String override = prefs.getString(prefix + "directRoutes", "");
        direct = Direct.fromJson(override.isEmpty() ? config : new JSONObject(override));
        String url = prefs.getString(prefix + "cloudUrl", "");
        cloudUrl = url.isEmpty() ? null : T3Connect.endpoint(url);
        grant = cloudUrl == null ? null : loadGrant(prefs.getString(prefix + "cloudGrant", ""), cloudUrl, prefix);
    }

    List<StatusRoute> routes() {
        List<StatusRoute> routes = direct.routes(grant == null ? "" : grant.environment);
        if (cloudUrl != null) routes.add(new T3Connect(cloudUrl, grant));
        return routes;
    }

    static void save(SharedPreferences prefs, String prefix, Direct direct, URI cloudUrl, T3Connect.Grant grant)
            throws IOException, GeneralSecurityException, JSONException {
        SharedPreferences.Editor edit = prefs.edit().putString(prefix + "directRoutes", direct.toJson().toString());
        if (cloudUrl == null) {
            edit.remove(prefix + "cloudUrl").remove(prefix + "cloudGrant");
        } else {
            edit.putString(prefix + "cloudUrl", cloudUrl.toASCIIString());
            if (grant == null) edit.remove(prefix + "cloudGrant");
            else edit.putString(prefix + "cloudGrant", seal(grant.toJson().toString(), cloudUrl, prefix));
        }
        edit.apply();
    }

    private static synchronized SecretKey key(boolean create) throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(KEY_ALIAS, null);
        if (existing != null || !create) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    private static byte[] context(URI url, String prefix) {
        return (prefix + "|" + url.toASCIIString()).getBytes(StandardCharsets.UTF_8);
    }

    private static String seal(String value, URI url, String prefix) throws IOException, GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        cipher.updateAAD(context(url, prefix));
        return Base64.getEncoder().encodeToString(cipher.getIV()) + ":" +
                Base64.getEncoder().encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static T3Connect.Grant loadGrant(String value, URI url, String prefix) {
        if (value.isEmpty()) return null;
        try {
            String[] parts = value.split(":", 2);
            if (parts.length != 2) return null;
            Base64.Decoder decoder = Base64.getDecoder();
            SecretKey secret = key(false);
            if (secret == null) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secret, new GCMParameterSpec(128, decoder.decode(parts[0])));
            cipher.updateAAD(context(url, prefix));
            byte[] result = cipher.doFinal(decoder.decode(parts[1]));
            return new T3Connect.Grant(new JSONObject(new String(result, StandardCharsets.UTF_8)));
        } catch (IOException | GeneralSecurityException | JSONException | IllegalArgumentException error) {
            return null;
        }
    }
}
