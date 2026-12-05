/*
 * Geekgram - 云端账号备份客户端
 *
 * 账号文件（tgnet.dat / dcNconf.dat / userconfig*.xml）打包后的 zip 可以存到自己的云端账号里，
 * 换台手机登录同一个邮箱就能取回来。服务端就是我们自己的后台（云更新 / 公告 / 心跳同一套）。
 *
 * 所有网络调用都是阻塞的，必须在后台线程里调。
 */
package org.telegram.messenger;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;

public class GeekgramCloud {

    /** 云端服务地址（和云更新后台同一个域名） */
    public static final String DEFAULT_BASE = "https://admintg.geeksv.cn";

    private static final String PREF_TOKEN = "geekgram_cloud_token";
    private static final String PREF_EMAIL = "geekgram_cloud_email";
    private static final String PREF_CREATED = "geekgram_cloud_created";

    public static class Result {
        public boolean ok;
        public String error;
        public JSONObject data;
        public JSONArray list;

        static Result fail(String error) {
            Result r = new Result();
            r.ok = false;
            r.error = error;
            return r;
        }
    }

    // ------------------------------------------------------------ 账号状态

    public static String getBaseUrl() {
        return DEFAULT_BASE;
    }

    public static String getToken() {
        return MessagesController.getGlobalMainSettings().getString(PREF_TOKEN, "");
    }

    public static String getEmail() {
        return MessagesController.getGlobalMainSettings().getString(PREF_EMAIL, "");
    }

    public static String getCreatedAt() {
        return MessagesController.getGlobalMainSettings().getString(PREF_CREATED, "");
    }

    public static boolean isLoggedIn() {
        return !TextUtils.isEmpty(getToken());
    }

    private static void saveSession(String token, String email, String createdAt) {
        MessagesController.getGlobalMainSettings().edit()
                .putString(PREF_TOKEN, token == null ? "" : token)
                .putString(PREF_EMAIL, email == null ? "" : email)
                .putString(PREF_CREATED, createdAt == null ? "" : createdAt)
                .apply();
    }

    public static void logout() {
        saveSession("", "", "");
    }

    // ------------------------------------------------------------ HTTP 基础

    private static Result call(String method, String path, JSONObject body, byte[] rawBody,
                               String fileName, String fileSha, String note) {
        HttpURLConnection c = null;
        try {
            URL url = new URL(getBaseUrl() + path);
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(12000);
            c.setReadTimeout(30000);
            c.setRequestMethod(method);
            c.setRequestProperty("User-Agent", "Geekgram-Android");
            c.setRequestProperty("Accept", "application/json");
            String token = getToken();
            if (!TextUtils.isEmpty(token)) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (fileName != null) {
                c.setRequestProperty("X-File-Name", URLEncoder.encode(fileName, "UTF-8"));
            }
            if (fileSha != null) {
                c.setRequestProperty("X-File-Sha256", fileSha);
            }
            if (note != null) {
                c.setRequestProperty("X-Note", URLEncoder.encode(note, "UTF-8"));
            }

            byte[] payload = null;
            if (rawBody != null) {
                payload = rawBody;
                c.setRequestProperty("Content-Type", "application/octet-stream");
            } else if (body != null) {
                payload = body.toString().getBytes("UTF-8");
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            }
            if (payload != null) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(payload.length);
                OutputStream os = c.getOutputStream();
                os.write(payload);
                os.close();
            }

            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = readAll(in);
            Result r = new Result();
            JSONObject obj;
            try {
                obj = new JSONObject(TextUtils.isEmpty(text) ? "{}" : text);
            } catch (Throwable e) {
                r.error = "服务器返回异常（HTTP " + code + "）";
                return r;
            }
            int rc = obj.optInt("code", code >= 400 ? code : 0);
            if (code >= 400 || rc != 0) {
                r.error = obj.optString("message", "请求失败（HTTP " + code + "）");
                return r;
            }
            r.ok = true;
            r.data = obj.optJSONObject("data");
            r.list = obj.optJSONArray("data");
            return r;
        } catch (Throwable e) {
            Result r = Result.fail(describe(e));
            return r;
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    private static String describe(Throwable e) {
        String msg = e.getMessage();
        if (TextUtils.isEmpty(msg)) {
            msg = e.getClass().getSimpleName();
        }
        if (msg != null && (msg.contains("Unable to resolve host") || msg.contains("UnknownHost"))) {
            return "连不上云端服务器，检查一下网络";
        }
        if (msg != null && (msg.contains("timed out") || msg.contains("timeout"))) {
            return "连接超时，稍后再试";
        }
        return msg == null ? "网络错误" : msg;
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toString("UTF-8");
    }

    // ------------------------------------------------------------ 账号接口

    /** 发送邮箱验证码（register 注册 / reset 重置密码） */
    public static Result sendCode(String email, String purpose) {
        JSONObject body = new JSONObject();
        try {
            body.put("email", email);
            body.put("purpose", TextUtils.isEmpty(purpose) ? "register" : purpose);
        } catch (Throwable ignore) {
        }
        return call("POST", "/api/auth/send-code", body, null, null, null, null);
    }

    public static Result register(String email, String password, String code) {
        JSONObject body = new JSONObject();
        try {
            body.put("email", email);
            body.put("password", password);
            body.put("code", code);
        } catch (Throwable ignore) {
        }
        Result r = call("POST", "/api/auth/register", body, null, null, null, null);
        if (r.ok && r.data != null) {
            saveSession(r.data.optString("token"), r.data.optString("email"), r.data.optString("createdAt"));
        }
        return r;
    }

    public static Result login(String email, String password) {
        JSONObject body = new JSONObject();
        try {
            body.put("email", email);
            body.put("password", password);
        } catch (Throwable ignore) {
        }
        Result r = call("POST", "/api/auth/login", body, null, null, null, null);
        if (r.ok && r.data != null) {
            saveSession(r.data.optString("token"), r.data.optString("email"), r.data.optString("createdAt"));
        }
        return r;
    }


    /** 忘记密码：邮箱验证码 + 新密码，成功后直接登录 */
    public static Result resetPassword(String email, String code, String password) {
        JSONObject body = new JSONObject();
        try {
            body.put("email", email);
            body.put("code", code);
            body.put("password", password);
        } catch (Throwable ignore) {
        }
        Result r = call("POST", "/api/auth/reset", body, null, null, null, null);
        if (r.ok && r.data != null) {
            saveSession(r.data.optString("token"), r.data.optString("email"), r.data.optString("createdAt"));
        }
        return r;
    }

    public static Result changePassword(String password) {
        JSONObject body = new JSONObject();
        try {
            body.put("password", password);
        } catch (Throwable ignore) {
        }
        return call("POST", "/api/auth/password", body, null, null, null, null);
    }
    public static Result list() {
        return call("GET", "/api/vault/list", null, null, null, null, null);
    }

    public static Result upload(File zip, String note) {
        try {
            byte[] data = readFile(zip);
            String sha = sha256(data);
            return call("POST", "/api/vault/upload", null, data, zip.getName(), sha, note);
        } catch (Throwable e) {
            return Result.fail(describe(e));
        }
    }

    /** 把云端的一份备份下载到本地文件 */
    public static Result download(String id, File out) {
        HttpURLConnection c = null;
        try {
            URL url = new URL(getBaseUrl() + "/api/vault/file/" + URLEncoder.encode(id, "UTF-8"));
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(12000);
            c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent", "Geekgram-Android");
            String token = getToken();
            if (!TextUtils.isEmpty(token)) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            int code = c.getResponseCode();
            if (code != 200) {
                InputStream err = c.getErrorStream();
                String text = readAll(err);
                Result r = new Result();
                r.error = "下载失败（HTTP " + code + "）" + (TextUtils.isEmpty(text) ? "" : " " + text);
                return r;
            }
            FileOutputStream fos = new FileOutputStream(out);
            InputStream in = c.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            String expect = c.getHeaderField("X-File-Sha256");
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
                md.update(buf, 0, n);
            }
            in.close();
            fos.close();
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format("%02x", b));
            }
            Result r = new Result();
            if (!TextUtils.isEmpty(expect) && !expect.equalsIgnoreCase(sb.toString())) {
                r.error = "下载的文件校验不通过，重试一次";
                return r;
            }
            r.ok = true;
            return r;
        } catch (Throwable e) {
            return Result.fail(describe(e));
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    public static Result delete(String id) {
        return call("DELETE", "/api/vault/delete/" + id, null, null, null, null, null);
    }

    // ------------------------------------------------------------ 工具

    private static byte[] readFile(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    private static String sha256(byte[] data) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(data)) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    public static String readableSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024f);
        }
        return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024f * 1024f));
    }

    public static ArrayList<JSONObject> toList(JSONArray arr) {
        ArrayList<JSONObject> out = new ArrayList<>();
        if (arr != null) {
            for (int a = 0; a < arr.length(); a++) {
                JSONObject o = arr.optJSONObject(a);
                if (o != null) {
                    out.add(o);
                }
            }
        }
        return out;
    }
}
