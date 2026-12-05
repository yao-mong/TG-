/*
 * Geekgram - 公告
 *
 * 后台（云更新）里写好的公告，APP 每次打开时拉一次：
 * - 普通/重要：弹窗可以关掉
 * - 紧急：弹窗关不掉，只能点「知道了」
 * - 「只弹一次」的公告点过之后不再出现；勾了「每次启动都弹」的每次都弹
 */
package org.telegram.messenger;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;

public class GeekgramAnnounce {

    private static final String PREF_READ = "geekgram_announce_read";
    private static final int MAX_SHOW = 8;

    public static class Item {
        public String id;
        public String title;
        public String body;
        public String level = "normal";
        public boolean pinned;
        public boolean repeat;

        public boolean isUrgent() {
            return "urgent".equals(level);
        }
    }

    private static SharedPreferences prefs() {
        return MessagesController.getGlobalMainSettings();
    }

    /** 启动时调用：拉公告，有没看过的就弹出来 */
    public static void checkOnStart(final Activity activity) {
        if (activity == null || !GeekgramUpdateChecker.isConfigured()) {
            return;
        }
        new Thread(() -> {
            ArrayList<Item> list;
            try {
                list = request();
            } catch (Throwable e) {
                return;
            }
            if (list == null || list.isEmpty()) {
                return;
            }
            final ArrayList<Item> pending = pickPending(list);
            if (pending.isEmpty()) {
                return;
            }
            // 稍微等一下主界面，别跟启动抢
            AndroidUtilities.runOnUIThread(() -> show(activity, pending), 2500);
        }, "geekgram-announce").start();
    }

    /** 设置页里「公告」入口：把后台当前有效公告全部列出来（不过滤已读） */
    public static void showLatest(final Activity activity) {
        if (activity == null) {
            return;
        }
        new Thread(() -> {
            ArrayList<Item> list;
            String error = null;
            try {
                list = request();
            } catch (Throwable e) {
                list = null;
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final ArrayList<Item> result = list;
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (activity.isFinishing()) {
                    return;
                }
                if (result == null) {
                    AlertDialog.Builder b = new AlertDialog.Builder(activity);
                    b.setTitle("公告");
                    b.setMessage("拉取失败：" + (err == null ? "网络不可用" : err));
                    b.setPositiveButton("好", null);
                    b.show();
                    return;
                }
                if (result.isEmpty()) {
                    AlertDialog.Builder b = new AlertDialog.Builder(activity);
                    b.setTitle("公告");
                    b.setMessage("目前没有公告");
                    b.setPositiveButton("好", null);
                    b.show();
                    return;
                }
                show(activity, result);
            });
        }, "geekgram-announce-history").start();
    }

    private static ArrayList<Item> pickPending(ArrayList<Item> all) {
        HashSet<String> read = readIdSet();
        ArrayList<Item> out = new ArrayList<>();
        for (Item a : all) {
            if (TextUtils.isEmpty(a.id)) {
                continue;
            }
            if (a.repeat || !read.contains(a.id)) {
                out.add(a);
                if (out.size() >= MAX_SHOW) {
                    break;
                }
            }
        }
        return out;
    }

    private static ArrayList<Item> request() throws Exception {
        Exception last = null;
        for (String base : GeekgramUpdateChecker.candidateBases()) {
            try {
                return requestFrom(base);
            } catch (Throwable e) {
                last = e instanceof Exception ? (Exception) e : new Exception(e.getMessage());
            }
        }
        throw last == null ? new Exception("网络不可用") : last;
    }

    private static ArrayList<Item> requestFrom(final String base) throws Exception {
        StringBuilder sb = new StringBuilder(base);
        sb.append("/api/v1/announce?app=")
                .append(URLEncoder.encode(ApplicationLoader.applicationContext.getPackageName(), "UTF-8"));
        sb.append("&vc=").append(GeekgramUpdateChecker.getVersionCode());

        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(sb.toString()).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "Geekgram-Android");
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) {
                throw new Exception("HTTP " + code);
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                body.append(line);
            }
            r.close();

            JSONObject root = new JSONObject(body.toString());
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                if (root.optInt("code", 0) != 0) {
                    throw new Exception(root.optString("message", "服务返回错误"));
                }
                data = root;
            }
            JSONArray arr = data.optJSONArray("announcements");
            ArrayList<Item> out = new ArrayList<>();
            if (arr == null) {
                return out;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                Item item = new Item();
                item.id = o.optString("id", "");
                item.title = o.optString("title", "");
                item.body = o.optString("body", "");
                item.level = o.optString("level", "normal");
                item.pinned = o.optBoolean("pinned", false);
                item.repeat = o.optBoolean("repeat", false);
                if (TextUtils.isEmpty(item.title) && TextUtils.isEmpty(item.body)) {
                    continue;
                }
                out.add(item);
            }
            return out;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private static void show(final Activity activity, final ArrayList<Item> list) {
        if (activity == null || list.isEmpty()) {
            return;
        }
        if (activity.isFinishing()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed()) {
            return;
        }

        final boolean force;
        boolean f = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).isUrgent()) {
                f = true;
                break;
            }
        }
        force = f;

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(activity, 22);
        container.setPadding(padH, dp(activity, 6), padH, dp(activity, 2));

        for (int i = 0; i < list.size(); i++) {
            Item item = list.get(i);
            if (i > 0) {
                View sep = new View(activity);
                sep.setBackgroundColor(Theme.getColor(Theme.key_divider));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(activity, 0.7f)));
                lp.topMargin = dp(activity, 14);
                lp.bottomMargin = dp(activity, 14);
                container.addView(sep, lp);
            }
            if (list.size() > 1) {
                TextView title = new TextView(activity);
                title.setText(item.title);
                title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setTextColor(levelColor(item, activity));
                container.addView(title, wrapParams(false));
            }
            if (!TextUtils.isEmpty(item.body)) {
                TextView body = new TextView(activity);
                body.setText(item.body);
                body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
                body.setLineSpacing(dp(activity, 4), 1.0f);
                body.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
                LinearLayout.LayoutParams lp = wrapParams(true);
                container.addView(body, lp);
            }
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(container);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(list.size() == 1 ? list.get(0).title : "公告（" + list.size() + " 条）");
        builder.setView(scroll);
        builder.setPositiveButton("知道了", (dialog, which) -> markRead(list));
        AlertDialog dialog = builder.create();
        dialog.setCancelable(!force);
        dialog.setCanceledOnTouchOutside(!force);
        try {
            dialog.show();
        } catch (Throwable ignore) {
        }
    }

    private static int levelColor(Item item, Activity activity) {
        if ("urgent".equals(item.level)) {
            return 0xffe0483f;
        }
        if ("important".equals(item.level)) {
            return 0xffe08510;
        }
        return Theme.getColor(Theme.key_dialogTextBlack);
    }

    private static LinearLayout.LayoutParams wrapParams(boolean withTop) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (withTop) {
            lp.topMargin = AndroidUtilities.dp(4);
        }
        return lp;
    }

    private static int dp(Activity activity, float value) {
        if (activity != null) {
            return AndroidUtilities.dp(value);
        }
        return (int) (value * (ApplicationLoader.applicationContext.getResources().getDisplayMetrics().density));
    }

    private static HashSet<String> readIdSet() {
        HashSet<String> set = new HashSet<>();
        String raw = prefs().getString(PREF_READ, "");
        if (!TextUtils.isEmpty(raw)) {
            String[] parts = raw.split(",");
            for (String p : parts) {
                if (!TextUtils.isEmpty(p)) {
                    set.add(p);
                }
            }
        }
        return set;
    }

    private static void markRead(ArrayList<Item> list) {
        try {
            HashSet<String> set = readIdSet();
            for (Item a : list) {
                if (!TextUtils.isEmpty(a.id)) {
                    set.add(a.id);
                }
            }
            StringBuilder sb = new StringBuilder();
            for (String id : set) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(id);
            }
            // 只留最近 200 个，别把 preferences 撑大
            String[] all = sb.toString().split(",");
            if (all.length > 200) {
                StringBuilder cut = new StringBuilder();
                for (int i = all.length - 200; i < all.length; i++) {
                    if (cut.length() > 0) {
                        cut.append(',');
                    }
                    cut.append(all[i]);
                }
                sb = cut;
            }
            prefs().edit().putString(PREF_READ, sb.toString()).apply();
        } catch (Throwable ignore) {
        }
    }
}
