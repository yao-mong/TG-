/*
 * Geekgram - 心跳
 *
 * 每天早上 8:00 向云更新后台 POST /api/v1/heartbeat 报一次到：
 * 版本、机型、系统、账号数、设备标识（哈希，不含任何账号内容）。
 * 打开 APP 时如果距上次上报超过 6 小时也会补一次，保证装完能立刻在后台看到设备。
 */
package org.telegram.messenger;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Calendar;

public class GeekgramHeartbeat {

    /** 每天早上这个点上报（设备本地时间） */
    private static final int HOUR = 8;

    private static final String PREF_LAST_SENT = "geekgram_heartbeat_last";
    private static final String PREF_NEXT_AT = "geekgram_heartbeat_next";

    /** 打开 APP 时补报的最小间隔 */
    private static final long SEND_GAP_MS = 6 * 60 * 60 * 1000L;

    private static SharedPreferences prefs() {
        return MessagesController.getGlobalMainSettings();
    }

    private static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, GeekgramHeartbeatReceiver.class);
        intent.setAction(GeekgramHeartbeatReceiver.ACTION_HEARTBEAT);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, 0, intent, flags);
    }

    /** 算下一个 8:00（设备本地时间），已经过了今天 8 点就排到明天 */
    public static long nextEightAm() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, HOUR);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis() + 1000) {
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        return c.getTimeInMillis();
    }

    /** 排下一次闹钟：不要求精确闹钟权限，系统可能晚几分钟，够用 */
    public static void schedule(Context context) {
        if (context == null || !GeekgramUpdateChecker.isConfigured()) {
            return;
        }
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            long at = nextEightAm();
            PendingIntent pi = pendingIntent(context);
            if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi);
            }
            prefs().edit().putLong(PREF_NEXT_AT, at).apply();
        } catch (Throwable ignore) {
        }
    }

    /** APP 启动时调用：距上次超过 6 小时就补一次，并保证闹钟排好 */
    public static void onAppStart(Context context) {
        if (context == null || !GeekgramUpdateChecker.isConfigured()) {
            return;
        }
        schedule(context);
        long last = prefs().getLong(PREF_LAST_SENT, 0);
        if (System.currentTimeMillis() - last >= SEND_GAP_MS) {
            send(context);
        }
    }

    /** 异步发送，不阻塞调用方 */
    public static void send(Context context) {
        if (context == null || !GeekgramUpdateChecker.isConfigured()) {
            return;
        }
        final Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
        new Thread(() -> {
            try {
                sendSync(app);
            } catch (Throwable ignore) {
            }
        }, "geekgram-heartbeat").start();
    }

    /** 同步发送（接收器里用），返回是否成功 */
    public static boolean sendSync(Context context) {
        for (String base : GeekgramUpdateChecker.candidateBases()) {
            if (sendSyncTo(context, base)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sendSyncTo(Context context, final String base) {
        HttpURLConnection c = null;
        try {
            if (TextUtils.isEmpty(base)) {
                return false;
            }
            JSONObject body = new JSONObject();
            body.put("app", context.getPackageName());
            body.put("device", deviceId(context));
            body.put("versionCode", GeekgramUpdateChecker.getVersionCode());
            body.put("versionName", GeekgramUpdateChecker.getVersionName());
            body.put("abi", abi());
            body.put("channel", BuildVars.DEBUG_VERSION ? "beta" : "stable");
            body.put("accounts", accountsCount());
            body.put("model", (Build.MANUFACTURER == null ? "" : Build.MANUFACTURER) + " " + (Build.MODEL == null ? "" : Build.MODEL));
            body.put("os", "Android " + Build.VERSION.RELEASE);
            body.put("ts", System.currentTimeMillis());

            c = (HttpURLConnection) new URL(base + "/api/v1/heartbeat").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("User-Agent", "Geekgram-Android");
            c.setRequestProperty("Accept", "application/json");
            OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();

            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                byte[] buf = new byte[512];
                while (in.read(buf) > 0) {
                    // 读掉响应，避免连接卡住
                }
                in.close();
            }
            if (code >= 200 && code < 300) {
                prefs().edit().putLong(PREF_LAST_SENT, System.currentTimeMillis()).apply();
                return true;
            }
            return false;
        } catch (Throwable e) {
            return false;
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    private static String abi() {
        try {
            if (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0) {
                return Build.SUPPORTED_ABIS[0] == null ? "" : Build.SUPPORTED_ABIS[0];
            }
        } catch (Throwable ignore) {
        }
        return "";
    }

    private static int accountsCount() {
        try {
            return UserConfig.getActivatedAccountsCount();
        } catch (Throwable ignore) {
            return 0;
        }
    }

    /** 设备标识：包名 + ANDROID_ID 的哈希，只用于后台区分设备，不含账号信息 */
    private static String deviceId(Context context) {
        String raw = "";
        try {
            String androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
            raw = context.getPackageName() + "|" + (androidId == null ? "" : androidId);
        } catch (Throwable ignore) {
        }
        if (TextUtils.isEmpty(raw)) {
            raw = context.getPackageName() + "|unknown";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", d[i]));
            }
            return sb.toString();
        } catch (Throwable ignore) {
            return Integer.toHexString(raw.hashCode());
        }
    }
}
