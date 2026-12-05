/*
 * Geekgram - 用 Telegram 机器人做真实检测
 *
 *  · 注册时间：@creationdatebot（给它发用户 ID，它回注册日期）
 *  · 双向限制：@SpamBot（官方机器人，发 /start 回当前账号有没有被限制）
 *
 * 检测方式是用当前登录的账号给机器人发一条消息，再读它的回复。
 * 所以对话里会留下这一条记录，这是机器人本身的工作方式，绕不开。
 */
package org.telegram.messenger;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GeekgramBotCheck {

    public static final String BOT_CREATION = "creationdatebot";
    public static final String BOT_SPAM = "SpamBot";

    private static final int TIMEOUT_MS = 30000;

    /** userId -> "2019 年 3 月 12 日" */
    private static final HashMap<Long, String> regDateCache = new HashMap<>();
    /** userId -> @creationdatebot 原文 */
    private static final HashMap<Long, String> regRawCache = new HashMap<>();
    /** account -> SpamBot 摘要 */
    private static final HashMap<Integer, String> spamSummaryCache = new HashMap<>();
    /** account -> SpamBot 原文 */
    private static final HashMap<Integer, String> spamDetailCache = new HashMap<>();
    /** username(小写) -> bot userId */
    private static final HashMap<String, Long> botIds = new HashMap<>();

    private static final ArrayList<Pending> pendingList = new ArrayList<>();
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static NotificationCenter.NotificationCenterDelegate delegate;
    private static final boolean[] observed = new boolean[16];

    public interface Callback {
        void onResult(boolean ok, String text);
    }

    private interface Parser {
        /** 返回 null 表示这条还不是最终答复，继续等 */
        String parse(String text);
    }

    private static class Pending {
        int account;
        String username;
        String payload;
        long botId;
        Parser parser;
        Callback cb;
        boolean done;
        String lastText;
        Runnable timeoutRunnable;

        void finish(boolean ok, String text) {
            if (done) {
                return;
            }
            done = true;
            pendingList.remove(this);
            if (timeoutRunnable != null) {
                handler.removeCallbacks(timeoutRunnable);
            }
            // 查完就把跟这个机器人的对话删掉，聊天列表里不留一排检测机器人
            scheduleDialogDelete(account, botId);
            final Callback c = cb;
            final boolean o = ok;
            final String t = text;
            handler.post(() -> {
                try {
                    c.onResult(o, t);
                } catch (Exception ignore) {
                }
            });
        }
    }

    /* ------------------------------------------------------------------ 对外 */

    /** 查询注册时间：给 @creationdatebot 发送用户 ID */
    public static void checkCreationDate(final int account, final long userId, final Callback cb) {
        if (userId <= 0) {
            cb.onResult(false, "这个账号没有可查的 ID");
            return;
        }
        sendToBot(account, BOT_CREATION, String.valueOf(userId), text -> {
            // 机器人可能分几条回复，累积起来一起判断，原文也一起留档
            String all = appendRaw(regRawCache.get(userId), text);
            regRawCache.put(userId, all);
            String date = extractDate(all);
            if (date != null) {
                // 关键：结果在拿到机器人的那一刻就落进缓存，资料页才读得到
                regDateCache.put(userId, date);
                return "注册时间：" + date;
            }
            String low = all.toLowerCase(Locale.US);
            if (low.contains("can't find") || low.contains("cannot find") || low.contains("not found")
                    || low.contains("invalid") || low.contains("unknown")) {
                return "没查到这个账号：\n" + text;
            }
            return null;
        }, (ok, text) -> {
            if (ok) {
                // 兜底：万一解析器没写进去，这里用原文再抽一次（原文，不是格式化后的文案）
                String raw = regRawCache.get(userId);
                String pure = extractDate(raw);
                if (pure != null && TextUtils.isEmpty(regDateCache.get(userId))) {
                    regDateCache.put(userId, pure);
                }
                if (!TextUtils.isEmpty(text) && TextUtils.isEmpty(raw)) {
                    regRawCache.put(userId, text);
                }
            }
            cb.onResult(ok, text);
        });
    }

    /** 用 @SpamBot 检测当前登录账号是否被限制（双向：别人能不能给你发消息） */
    public static void checkSpamStatus(final int account, final Callback cb) {
        spamSummaryCache.remove(account);
        spamDetailCache.remove(account);
        sendToBot(account, BOT_SPAM, "/start", text -> {
            String all = appendRaw(spamDetailCache.get(account), text);
            spamDetailCache.put(account, all);
            String verdict = verdictSpam(all);
            if (verdict != null) {
                spamSummaryCache.put(account, verdict);
                return verdict + "\n\n" + text;
            }
            // 欢迎语、介绍、让你点确认这些还不是结论，继续等
            return null;
        }, (ok, text) -> {
            if (ok) {
                String raw = spamDetailCache.get(account);
                if (TextUtils.isEmpty(raw) && !TextUtils.isEmpty(text)) {
                    raw = text;
                    spamDetailCache.put(account, raw);
                }
                String verdict = verdictSpam(raw);
                // 机器人回了话但给不出结论：如实说没判断出来，别让用户以为没查
                spamSummaryCache.put(account, verdict != null ? verdict
                        : (TextUtils.isEmpty(raw) ? "未查询" : "未能判断"));
            }
            cb.onResult(ok, text);
        });
    }

    /* ------------------------------------------------------------- 展示用 */

    /** 资料页「注册时间」显示：只认 @creationdatebot 的实测结果 */
    public static String registerDateText(long userId) {
        String real = regDateCache.get(userId);
        if (!TextUtils.isEmpty(real)) {
            return real;
        }
        // 兜底：缓存里没单存日期，就从机器人原文里现抽一次
        String raw = regRawCache.get(userId);
        String fromRaw = extractDate(raw);
        if (!TextUtils.isEmpty(fromRaw)) {
            regDateCache.put(userId, fromRaw);
            return fromRaw;
        }
        return TextUtils.isEmpty(raw) ? "未查询" : "未查到";
    }

    /** @creationdatebot 的回复原文（详情页直接用这个当内容） */
    public static String regRaw(long userId) {
        return regRawCache.get(userId);
    }

    public static boolean hasRealRegDate(long userId) {
        return !TextUtils.isEmpty(regDateCache.get(userId));
    }

    /** 资料页「双向限制」显示：只说有没有限制，详细内容点开看机器人原文 */
    public static String restrictionSummary(int account, TLRPC.User user) {
        String measured = spamSummaryCache.get(account);
        if (!TextUtils.isEmpty(measured)) {
            return measured;
        }
        return "未查询";
    }

    public static String spamDetail(int account) {
        return spamDetailCache.get(account);
    }

    /** 两条消息累积成一段，机器人分几条回复也不会丢前面那条 */
    private static String appendRaw(String old, String add) {
        if (TextUtils.isEmpty(add)) {
            return old;
        }
        if (TextUtils.isEmpty(old)) {
            return add;
        }
        if (old.contains(add.trim())) {
            return old;
        }
        return old + "\n\n" + add;
    }

    /** "some phone numbers may trigger" 是 SpamBot 受限回复里的固定说法 */
    private static final Pattern P_SPAM_LIMITED = Pattern.compile(
            "(?i)(account (is|was|has been|will be|is now|has now been) (temporarily |permanently )?limited"
                    + "|you (are|were|have been|will be) (now )?(temporarily |permanently )?limited"
                    + "|limited (your account|considerably)"
                    + "|some phone numbers may trigger"
                    + "|(account|you)( is| are| has been| were)? restricted"
                    + "|your account (is|was|has been) restricted)");

    /** 只看 @SpamBot 的话给结论：有双向限制 / 没有双向限制 / null（还不是结论） */
    private static String verdictSpam(String text) {
        if (TextUtils.isEmpty(text)) {
            return null;
        }
        String low = text.toLowerCase(Locale.US);
        if (low.contains("no limits") || low.contains("free as a bird")
                || low.contains("not limited") || low.contains("no restrictions")) {
            return "没有双向限制";
        }
        // 逐句看，跳过「whether your account is limited」这种疑问/介绍句，避免把欢迎语当结论
        for (String s : low.split("(?<=[.!?\\n])")) {
            if (s.contains("whether")) {
                continue;
            }
            if (P_SPAM_LIMITED.matcher(s).find()) {
                return "有双向限制";
            }
        }
        return null;
    }

    /* ------------------------------------------------------------ 日期解析 */

    private static final Pattern P_YMD = Pattern.compile(
            "(20\\d{2})\\s*[.\\-/年]\\s*(\\d{1,2})\\s*[.\\-/月]\\s*(\\d{1,2})");
    private static final Pattern P_DMY = Pattern.compile(
            "(\\d{1,2})\\s*[.\\-/]\\s*(\\d{1,2})\\s*[.\\-/]\\s*(20\\d{2})");
    private static final Pattern P_EN1 = Pattern.compile(
            "(?i)(\\d{1,2})\\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?,?\\s+(20\\d{2})");
    private static final Pattern P_EN2 = Pattern.compile(
            "(?i)(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?\\s+(\\d{1,2}),?\\s+(20\\d{2})");

    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun",
            "jul", "aug", "sep", "oct", "nov", "dec"};

    /** 从机器人回复里抠出年月日 */
    public static String extractDate(String text) {
        if (TextUtils.isEmpty(text)) {
            return null;
        }
        Matcher m = P_YMD.matcher(text);
        if (m.find()) {
            return buildDate(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        }
        m = P_EN1.matcher(text);
        if (m.find()) {
            return buildDate(Integer.parseInt(m.group(3)), monthIndex(m.group(2)) + 1, Integer.parseInt(m.group(1)));
        }
        m = P_EN2.matcher(text);
        if (m.find()) {
            return buildDate(Integer.parseInt(m.group(3)), monthIndex(m.group(1)) + 1, Integer.parseInt(m.group(2)));
        }
        m = P_DMY.matcher(text);
        if (m.find()) {
            return buildDate(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
        }
        return null;
    }

    private static int monthIndex(String name) {
        String n = name.toLowerCase(Locale.US).substring(0, 3);
        for (int i = 0; i < MONTHS.length; i++) {
            if (MONTHS[i].equals(n)) {
                return i;
            }
        }
        return 0;
    }

    private static String buildDate(int y, int m, int d) {
        if (y < 2000 || y > 2100 || m < 1 || m > 12 || d < 1 || d > 31) {
            return null;
        }
        return String.format(Locale.US, "%d 年 %d 月 %d 日", y, m, d);
    }

    /* ------------------------------------------------------------- 发送/收 */

    private static void ensureObserver(int account) {
        if (delegate == null) {
            delegate = (id, acc, args) -> {
                if (id != NotificationCenter.didReceiveNewMessages || args.length < 2) {
                    return;
                }
                if (!(args[1] instanceof ArrayList)) {
                    return;
                }
                long dialogId = args[0] instanceof Long ? (Long) args[0] : 0;
                ArrayList<?> messages = (ArrayList<?>) args[1];
                ArrayList<Pending> snapshot = new ArrayList<>(pendingList);
                for (Pending p : snapshot) {
                    if (p.done || p.account != acc || p.botId == 0 || dialogId != p.botId) {
                        continue;
                    }
                    for (Object o : messages) {
                        if (!(o instanceof MessageObject)) {
                            continue;
                        }
                        MessageObject mo = (MessageObject) o;
                        if (mo.isOut() || mo.messageOwner == null) {
                            continue;
                        }
                        String text = mo.messageOwner.message;
                        if (TextUtils.isEmpty(text)) {
                            continue;
                        }
                        p.lastText = text;
                        String result = p.parser.parse(text);
                        if (result != null) {
                            p.finish(true, result);
                            break;
                        }
                    }
                }
            };
        }
        if (account >= 0 && account < observed.length && !observed[account]) {
            observed[account] = true;
            NotificationCenter.getInstance(account).addObserver(delegate, NotificationCenter.didReceiveNewMessages);
        }
    }

    private static void sendToBot(final int account, final String username, final String payload,
                                  final Parser parser, final Callback cb) {
        final Pending p = new Pending();
        p.account = account;
        p.username = username;
        p.payload = payload;
        p.parser = parser;
        p.cb = cb;
        pendingList.add(p);
        p.timeoutRunnable = () -> {
            if (!TextUtils.isEmpty(p.lastText)) {
                p.finish(true, p.lastText);
            } else {
                p.finish(false, "等了 30 秒没收到 @" + username + " 的回复。\n可以先手动打开 @" + username
                        + " 发一条，把它点活之后再试。");
            }
        };
        handler.postDelayed(p.timeoutRunnable, TIMEOUT_MS);
        ensureObserver(account);

        Long cached = botIds.get(username.toLowerCase(Locale.US));
        if (cached != null && cached > 0) {
            p.botId = cached;
            doSend(p);
            return;
        }

        TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
        req.username = username;
        ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> {
            if (res instanceof TLRPC.TL_contacts_resolvedPeer) {
                TLRPC.TL_contacts_resolvedPeer rp = (TLRPC.TL_contacts_resolvedPeer) res;
                if (rp.users != null) {
                    MessagesController.getInstance(account).putUsers(rp.users, false);
                }
                if (rp.chats != null) {
                    MessagesController.getInstance(account).putChats(rp.chats, false);
                }
                if (rp.peer != null && rp.peer.user_id != 0) {
                    p.botId = rp.peer.user_id;
                    botIds.put(username.toLowerCase(Locale.US), p.botId);
                }
            }
            if (p.botId == 0) {
                p.finish(false, "找不到 @" + username + "，检查一下网络再试。");
                return;
            }
            doSend(p);
        });
    }

    private static void doSend(Pending p) {
        try {
            SendMessagesHelper.SendMessageParams params = new SendMessagesHelper.SendMessageParams();
            params.message = p.payload;
            params.peer = p.botId;
            params.notify = false;
            SendMessagesHelper.getInstance(p.account).sendMessage(params);
        } catch (Exception e) {
            p.finish(false, "发送失败：" + e.getClass().getSimpleName());
        }
    }

    /**
     * 查完把跟机器人的对话整段删掉（本地 + 服务器），聊天列表里不会留下检测机器人。
     * 延迟一点点，等那条消息真的落库之后再删，避免删完又冒出来。
     */
    private static void scheduleDialogDelete(final int account, final long botId) {
        if (botId == 0) {
            return;
        }
        handler.postDelayed(() -> {
            try {
                MessagesController.getInstance(account).deleteDialog(botId, 0);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }, 1200);
    }

    /* ------------------------------------------------------- 原有的本地估算 */

    /** 号段 → 大约的年月（Telegram 用户 ID 是递增分配的） */
    private static final long[][] SEGMENTS = {
            {1_000_000L, 2013, 8},
            {5_000_000L, 2014, 1},
            {10_000_000L, 2014, 8},
            {30_000_000L, 2015, 4},
            {60_000_000L, 2015, 12},
            {100_000_000L, 2016, 7},
            {150_000_000L, 2017, 2},
            {200_000_000L, 2017, 9},
            {300_000_000L, 2018, 8},
            {400_000_000L, 2019, 7},
            {500_000_000L, 2020, 5},
            {600_000_000L, 2021, 3},
            {700_000_000L, 2022, 2},
            {800_000_000L, 2023, 6},
            {900_000_000L, 2024, 6},
    };

    /** 按账号 ID 估算注册时间 */
    public static String registerDateEstimate(long userId) {
        if (userId <= 0) {
            return "未知";
        }
        long[] prev = null;
        for (long[] seg : SEGMENTS) {
            if (userId < seg[0]) {
                if (prev == null) {
                    return "2013 年以前（估算）";
                }
                double ratio = (double) (userId - prev[0]) / (double) (seg[0] - prev[0]);
                int month = (int) Math.round(prev[2] + ratio * ((seg[1] - prev[1]) * 12 + (seg[2] - prev[2])));
                int year = (int) prev[1] + (month - 1) / 12;
                month = (month - 1) % 12 + 1;
                return String.format(Locale.US, "%d 年 %d 月左右（估算）", year, month);
            }
            prev = seg;
        }
        double extra = (userId - SEGMENTS[SEGMENTS.length - 1][0]) / 100_000_000d;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set((int) SEGMENTS[SEGMENTS.length - 1][1], (int) SEGMENTS[SEGMENTS.length - 1][2] - 1, 1);
        cal.add(java.util.Calendar.MONTH, (int) Math.round(extra * 12));
        return String.format(Locale.US, "%d 年 %d 月左右（估算）",
                cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1);
    }

    /** 双向限制状态（一句话，服务器下发的标记） */
    public static String restrictionSummary(TLRPC.User user) {
        if (user == null) {
            return "读取中…";
        }
        if (user.restricted) {
            String reason = firstReason(user);
            return reason == null ? "受限" : "受限：" + reason;
        }
        if (user.scam) {
            return "被标记为诈骗账号";
        }
        if (user.fake) {
            return "被标记为虚假账号";
        }
        if (user.inactive) {
            return "长期未登录";
        }
        if (user.bot) {
            return "机器人账号";
        }
        return "正常（可私聊）";
    }

    /** 详细说明，点开看用 */
    public static String restrictionDetail(TLRPC.User user) {
        StringBuilder sb = new StringBuilder();
        if (user == null) {
            return "还没拿到这个账号的资料。";
        }
        sb.append("服务器标记：").append(restrictionSummary(user)).append('\n');
        if (user.restricted) {
            sb.append("限制原因：\n");
            ArrayList<TLRPC.RestrictionReason> rs = user.restriction_reason;
            if (rs == null || rs.isEmpty()) {
                sb.append("· 未给出具体原因\n");
            } else {
                for (TLRPC.RestrictionReason r : rs) {
                    if (r == null) {
                        continue;
                    }
                    sb.append("· ").append(r.platform).append("：").append(r.text).append('\n');
                }
            }
        }
        return sb.toString();
    }

    private static String firstReason(TLRPC.User user) {
        if (user.restriction_reason == null || user.restriction_reason.isEmpty()) {
            return null;
        }
        for (TLRPC.RestrictionReason r : user.restriction_reason) {
            if (r != null && r.text != null && !r.text.isEmpty()) {
                return r.text;
            }
        }
        return null;
    }

    /** 主动向服务器重新拉一次资料 */
    public static void refresh(int account, long userId, Runnable callback) {
        if (userId == 0) {
            if (callback != null) {
                callback.run();
            }
            return;
        }
        TLRPC.TL_users_getUsers req = new TLRPC.TL_users_getUsers();
        TLRPC.TL_inputUser inputUser = new TLRPC.TL_inputUser();
        inputUser.user_id = userId;
        inputUser.access_hash = 0;
        req.id.add(inputUser);
        ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> {
            if (res instanceof Vector) {
                ArrayList<Object> objects = ((Vector) res).objects;
                ArrayList<TLRPC.User> users = new ArrayList<>();
                for (int i = 0; i < objects.size(); ++i) {
                    if (objects.get(i) instanceof TLRPC.User) {
                        users.add((TLRPC.User) objects.get(i));
                    }
                }
                if (!users.isEmpty()) {
                    MessagesController.getInstance(account).putUsers(users, false);
                }
            }
            if (callback != null) {
                AndroidUtilities.runOnUIThread(callback);
            }
        });
    }
}
