package com.codexbar.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.SSLException;

final class QuotaStore {
    static final String PREFS = "dashboard-v1";
    static final String PAIR_PATH = "/codexbar-mobile/v1/pair";
    static final String SNAPSHOT_PATH = "/codexbar-mobile/v1/snapshot";
    static final int OK = 0, WARN = 1, FAIL = 2;
    private static final String KEY = "codexbar-dashboard-token";
    private static final String CODE_CHARS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final Object LOCK = new Object();
    private static final String[] CONNECTION_KEYS = {"endpoint", "token", "iv", "revision", "cache", "error", "attempt",
            "unpaired"};
    final SharedPreferences prefs;

    /** A failed pairing attempt with a message for the person holding the phone. */
    static final class PairingException extends Exception {
        PairingException(String message) { super(message); }
    }

    QuotaStore(Context context) { prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    Dashboard dashboard() { return Dashboard.read(prefs.getString("cache", "")); }
    String endpoint() { return prefs.getString("endpoint", ""); }
    String lastError() { return prefs.getString("error", ""); }
    boolean unpaired() { return prefs.getBoolean("unpaired", false); }
    Set<String> hidden() { return prefs.getStringSet("hidden", Collections.emptySet()); }
    /** Server origin typed during the last pairing, kept so a retry does not need it again. */
    String pairOrigin() { return prefs.getString("pairOrigin", ""); }

    List<Dashboard.Provider> visibleProviders(Dashboard data, Set<String> onlyIds) {
        Set<String> hidden = hidden();
        List<Dashboard.Provider> out = new ArrayList<>();
        for (Dashboard.Provider p : data.providers) {
            if (onlyIds != null && !onlyIds.isEmpty()) {
                if (onlyIds.contains(p.id)) out.add(p);
            } else if (!hidden.contains(p.id)) {
                out.add(p);
            }
        }
        return out;
    }

    String status(Dashboard data) {
        String error = lastError();
        if (data.generatedAt <= 0) {
            if (!error.isEmpty()) return error;
            return endpoint().isEmpty() ? "尚未连接服务器" : "等待第一份配额快照";
        }
        String stamp = Dashboard.when(data.generatedAt);
        if (!error.isEmpty()) return error + " · 数据截至 " + stamp;
        switch (data.freshness(data.providers, data.serverNow())) {
            case Dashboard.MAC_OFFLINE: return "Mac 离线 · 数据截至 " + stamp;
            case Dashboard.NOT_SYNCED: return "未同步 · 数据截至 " + stamp;
            case Dashboard.PARTIAL: return "已同步 " + stamp + " · 部分数据过时";
            default: return "已同步 " + stamp;
        }
    }

    /** Status for cramped headers such as the 4x2 card: "Mac 离线 07:23". */
    String shortStatus(Dashboard data) {
        if (data.generatedAt <= 0) return status(data);
        String stamp = Dashboard.when(data.generatedAt);
        if (unpaired()) return "配对已失效";
        if (!lastError().isEmpty()) return "未连接 " + stamp;
        switch (data.freshness(data.providers, data.serverNow())) {
            case Dashboard.MAC_OFFLINE: return "Mac 离线 " + stamp;
            case Dashboard.NOT_SYNCED: return "未同步 " + stamp;
            case Dashboard.PARTIAL: return "部分过时 " + stamp;
            default: return "已同步 " + stamp;
        }
    }

    int health(Dashboard data) {
        if (!lastError().isEmpty() && (data.generatedAt <= 0 || unpaired())) return FAIL;
        if (!lastError().isEmpty()) return WARN;
        return data.freshness(data.providers, data.serverNow()) == Dashboard.FRESH ? OK : WARN;
    }

    // MARK: - Pairing

    /** "quota.example.com", "https://quota.example.com/", or a pasted snapshot URL all become the HTTPS origin. */
    static String origin(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) throw new IllegalArgumentException("请输入服务器地址");
        if (!text.contains("://")) text = "https://" + text;
        URI uri;
        try { uri = new URI(text); }
        catch (URISyntaxException e) { throw new IllegalArgumentException("服务器地址格式不对"); }
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new IllegalArgumentException("请使用 HTTPS 地址");
        String host = uri.getHost();
        if (host == null || host.isEmpty() || uri.getUserInfo() != null) throw new IllegalArgumentException("服务器地址格式不对");
        int port = uri.getPort();
        return "https://" + host.toLowerCase(Locale.ROOT) + (port > 0 && port != 443 ? ":" + port : "");
    }

    /** Same mapping as the relay: upper case, no separators, O→0 and I/L→1. Null unless 8 code characters remain. */
    static String normalizeCode(String raw) {
        if (raw == null) return null;
        StringBuilder out = new StringBuilder();
        for (char ch : raw.toUpperCase(Locale.ROOT).toCharArray()) {
            if (ch == ' ' || ch == '-') continue;
            if (ch == 'O') ch = '0';
            if (ch == 'I' || ch == 'L') ch = '1';
            out.append(ch);
        }
        if (out.length() != 8) return null;
        for (int i = 0; i < out.length(); i++) if (CODE_CHARS.indexOf(out.charAt(i)) < 0) return null;
        return out.toString();
    }

    /**
     * Exchanges a one-time code from `codexbar pair` for this phone's own token and saves the connection.
     * Performs network I/O; never call on the main thread.
     */
    void pair(String rawOrigin, String rawCode, String deviceName) throws PairingException {
        String origin;
        try { origin = origin(rawOrigin); }
        catch (IllegalArgumentException e) { throw new PairingException(e.getMessage()); }
        prefs.edit().putString("pairOrigin", origin).apply();
        String code = normalizeCode(rawCode);
        if (code == null) throw new PairingException("配对码不对：请输入服务器显示的 8 位数字和大写字母");
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(origin + PAIR_PATH).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] body = new JSONObject().put("code", code).put("name", deviceName).toString()
                    .getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = connection.getOutputStream()) { out.write(body); }
            int status = connection.getResponseCode();
            JSONObject reply = readJson(status < 400 ? connection.getInputStream() : connection.getErrorStream());
            if (status == 200) {
                String token = reply.optString("token", "");
                String path = reply.optString("snapshotPath", SNAPSHOT_PATH);
                if (!token.matches("[A-Za-z0-9_-]{32,128}") || !path.startsWith("/")) {
                    throw new PairingException("服务器的配对回应无效");
                }
                String oldEndpoint = endpoint();
                String oldToken = null;
                try { if (!oldEndpoint.isEmpty()) oldToken = token(); } catch (Exception ignored) { oldToken = null; }
                save(origin + path, token);
                // Re-pairing replaces this phone's previous credential; drop it on its server too.
                if (oldToken != null && !oldToken.equals(token)) revoke(oldEndpoint, oldToken);
                return;
            }
            if (status == 403) throw new PairingException("配对码无效或已过期。请在服务器上重新运行 codexbar pair");
            if (status == 429) {
                long wait = Math.max(1, reply.optLong("retryAfter", 60));
                throw new PairingException("尝试次数过多，请 " + (wait >= 60 ? (wait + 59) / 60 + " 分钟" : wait + " 秒") + "后再试");
            }
            if (status == 404 || status == 405) {
                throw new PairingException("这台服务器还没有启用配对。请先在 Mac 上运行 server/install.py 更新中转服务");
            }
            if (status >= 300 && status < 400) throw new PairingException("服务器把请求重定向了，请直接填写 HTTPS 地址");
            throw new PairingException("服务器返回 HTTP " + status);
        } catch (SSLException e) {
            throw new PairingException("HTTPS 证书无效，无法安全连接这台服务器");
        } catch (UnknownHostException e) {
            throw new PairingException("找不到这个服务器地址，请检查拼写");
        } catch (IOException | JSONException e) {
            throw new PairingException("无法连接服务器，请检查地址和网络");
        } catch (Exception e) {
            if (e instanceof PairingException) throw (PairingException) e;
            throw new PairingException("无法保存配对信息");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * Forgets the connection on this phone. When the server is reachable the phone's token is revoked there too;
     * network I/O, so call it off the main thread.
     */
    void disconnect() {
        String endpoint = endpoint();
        String token = null;
        try { if (!endpoint.isEmpty()) token = token(); }
        catch (Exception ignored) { token = null; }
        if (token != null) revoke(endpoint, token);
        synchronized (LOCK) {
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : CONNECTION_KEYS) edit.remove(key);
            edit.apply();
        }
    }

    /** Best effort: offline, the token stays listed in `codexbar devices` until revoked there. */
    private static void revoke(String endpoint, String token) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(8000);
            connection.setRequestMethod("DELETE");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.getResponseCode();
        } catch (IOException ignored) {
            // Revocation is a courtesy; the phone forgets the token regardless.
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static JSONObject readJson(InputStream stream) {
        if (stream == null) return new JSONObject();
        try (InputStream in = stream) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) != -1;) {
                if (bytes.size() + n > 65536) break;
                bytes.write(buf, 0, n);
            }
            return new JSONObject(bytes.toString("UTF-8"));
        } catch (IOException | JSONException e) {
            return new JSONObject();
        }
    }

    // MARK: - Token storage

    private static SecretKey key() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (keys.containsAlias(KEY)) return (SecretKey) keys.getKey(KEY, null);
        KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    private void save(String endpoint, String token) throws Exception {
        synchronized (LOCK) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            String encrypted = Base64.encodeToString(cipher.doFinal(token.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
            SharedPreferences.Editor edit = prefs.edit();
            for (String k : CONNECTION_KEYS) edit.remove(k);
            edit.putString("endpoint", endpoint).putString("token", encrypted)
                    .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                    .putString("revision", UUID.randomUUID().toString()).apply();
        }
    }

    private String token() throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(prefs.getString("iv", ""), 0)));
        return new String(cipher.doFinal(Base64.decode(prefs.getString("token", ""), 0)), StandardCharsets.UTF_8);
    }

    // MARK: - Sync

    void refresh() {
        String revision, endpoint, token;
        synchronized (LOCK) {
            revision = prefs.getString("revision", "");
            if (revision.isEmpty()) return;
            endpoint = endpoint();
            try { token = token(); }
            catch (Exception invalidKey) {
                prefs.edit().putString("error", "本机令牌无法读取，请重新配对").putBoolean("unpaired", true).apply();
                return;
            }
        }
        HttpURLConnection connection = null;
        String error = "", cache = null;
        boolean unpaired = false;
        try {
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(45000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            int code = connection.getResponseCode();
            if (code == 200) {
                long localNow = System.currentTimeMillis();
                // The server's clock judges how old the Mac's data is; the phone's clock may be off.
                long serverDate = connection.getDate();
                try (InputStream stream = connection.getInputStream()) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    for (int n; (n = stream.read(buf)) != -1;) {
                        if (bytes.size() + n > 4 * 1024 * 1024) throw new IOException("Snapshot too large");
                        bytes.write(buf, 0, n);
                    }
                    cache = Dashboard.merge(new JSONObject(bytes.toString("UTF-8")), prefs.getString("cache", ""),
                            serverDate > 0 ? serverDate : localNow, localNow).toString();
                }
            } else if (code == 401 || code == 403) {
                error = "配对已失效，请重新配对";
                unpaired = true;
            } else if (code == 503) {
                error = "服务器还没收到 Mac 的数据";
            } else {
                error = "服务器返回 HTTP " + code;
            }
        } catch (JSONException invalid) { error = "服务器返回的快照格式不兼容"; }
        catch (Exception network) { error = "无法连接服务器"; }
        finally { if (connection != null) connection.disconnect(); }
        synchronized (LOCK) {
            if (!revision.equals(prefs.getString("revision", ""))) return;
            SharedPreferences.Editor edit = prefs.edit().putString("error", error).putBoolean("unpaired", unpaired);
            if (cache != null) edit.putString("cache", cache);
            edit.putLong("attempt", System.currentTimeMillis()).apply();
        }
    }
}
