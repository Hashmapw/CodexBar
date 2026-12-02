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
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class QuotaStore {
    static final String PREFS = "dashboard-v1";
    private static final String KEY = "codexbar-dashboard-token";
    private static final Object LOCK = new Object();
    final SharedPreferences prefs;

    QuotaStore(Context context) { prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    Dashboard dashboard() { return Dashboard.read(prefs.getString("cache", "")); }
    String endpoint() { return prefs.getString("endpoint", ""); }
    String lastError() { return prefs.getString("error", ""); }
    Set<String> hidden() { return prefs.getStringSet("hidden", Collections.emptySet()); }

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

    boolean isStale(Dashboard data) {
        return data.generatedAt > 0 && (System.currentTimeMillis() - data.generatedAt) / 1000 > data.staleSeconds;
    }

    String status(Dashboard data) {
        String error = prefs.getString("error", "");
        if (data.generatedAt <= 0) {
            if (!error.isEmpty()) return error;
            return endpoint().isEmpty() ? "尚未连接主机" : "等待同步";
        }
        String stamp = Dashboard.time(data.generatedAt);
        if (!error.isEmpty()) return error + " · 缓存 " + stamp;
        return (isStale(data) ? "上次数据 " : "已同步 ") + stamp;
    }

    static URI address(String raw) {
        URI uri;
        try { uri = URI.create(raw.trim()); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("请输入有效的服务器地址"); }
        String host = uri.getHost(), scheme = uri.getScheme();
        if (host == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("地址需要包含协议和主机名，不含账号或查询参数");
        if (!"https".equalsIgnoreCase(scheme))
            throw new IllegalArgumentException("请使用中转服务器的 HTTPS 地址");
        String path = uri.getPath();
        if (path == null || path.isEmpty() || path.equals("/")) return uri.resolve("/dashboard/v1/snapshot");
        return uri;
    }

    private static SecretKey key() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (keys.containsAlias(KEY)) return (SecretKey) keys.getKey(KEY, null);
        KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    void configure(String raw, String token) throws Exception {
        String url = address(raw).toString();
        synchronized (LOCK) {
            if (url.equals(endpoint()) && token.isEmpty()) return;
            if (token.isEmpty() || !token.matches("[!-~]+")) throw new IllegalArgumentException("请填写有效的 Dashboard 令牌");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            String encrypted = Base64.encodeToString(cipher.doFinal(token.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
            prefs.edit().clear().putString("endpoint", url).putString("token", encrypted)
                    .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                    .putString("revision", UUID.randomUUID().toString()).apply();
        }
    }

    private String token() throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(prefs.getString("iv", ""), 0)));
        return new String(cipher.doFinal(Base64.decode(prefs.getString("token", ""), 0)), StandardCharsets.UTF_8);
    }

    void refresh() {
        String revision, endpoint, token;
        synchronized (LOCK) {
            revision = prefs.getString("revision", "");
            if (revision.isEmpty()) return;
            endpoint = endpoint();
            try { token = token(); }
            catch (Exception invalidKey) { prefs.edit().putString("error", "请重新输入令牌").apply(); return; }
        }
        HttpURLConnection connection = null;
        String error = "", cache = null;
        try {
            connection = (HttpURLConnection) address(endpoint).toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(45000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            int code = connection.getResponseCode();
            if (code == 200) {
                try (InputStream stream = connection.getInputStream()) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    for (int n; (n = stream.read(buf)) != -1;) {
                        if (bytes.size() + n > 4 * 1024 * 1024) throw new IOException("Snapshot too large");
                        bytes.write(buf, 0, n);
                    }
                    cache = Dashboard.compact(new JSONObject(bytes.toString("UTF-8"))).toString();
                }
            } else if (code == 401 || code == 403) error = "令牌未获授权";
            else error = "服务器返回 HTTP " + code;
        } catch (JSONException invalid) { error = "服务器返回的快照格式不兼容"; }
        catch (Exception network) { error = "无法连接主机"; }
        finally { if (connection != null) connection.disconnect(); }
        synchronized (LOCK) {
            if (!revision.equals(prefs.getString("revision", ""))) return;
            SharedPreferences.Editor edit = prefs.edit().putString("error", error);
            if (cache != null) edit.putString("cache", cache);
            edit.putLong("attempt", System.currentTimeMillis()).apply();
        }
    }
}
