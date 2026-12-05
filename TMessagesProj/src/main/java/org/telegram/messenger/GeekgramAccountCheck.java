/*
 * Geekgram - 账号检测（注册时间 / 双向限制）
 *
 * 注册时间：Telegram 不对外提供对方的注册日期，这里按账号 ID 的号段做估算，界面上明确写「估算」。
 * 双向限制：读服务器下发在该用户对象上的 restricted / restriction_reason / scam / fake 标记，
 *          并支持主动向服务器重新拉一次资料（users.getUsers）来刷新状态。
 */
package org.telegram.messenger;

import android.os.Bundle;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.Vector;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;

public class GeekgramAccountCheck {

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
        // 比表里都新：按最后一档往后推，每 1 亿 ID 约 1 年
        double extra = (userId - SEGMENTS[SEGMENTS.length - 1][0]) / 100_000_000d;
        Calendar cal = Calendar.getInstance();
        cal.set((int) SEGMENTS[SEGMENTS.length - 1][1], (int) SEGMENTS[SEGMENTS.length - 1][2] - 1, 1);
        cal.add(Calendar.MONTH, (int) Math.round(extra * 12));
        return String.format(Locale.US, "%d 年 %d 月左右（估算）",
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1);
    }

    /** 双向限制状态（一句话） */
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
        sb.append("限制标记：").append(restrictionSummary(user)).append('\n');
        sb.append("对方能否主动私聊你，取决于对方那边「隐私 → 谁能给我发消息」的设置；").append('\n');
        sb.append("如果你给他发消息被挡，客户端会提示对方只接受联系人消息，那就是双向限制。\n\n");
        if (user.restricted) {
            sb.append("服务器给出的限制原因：\n");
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
        } else {
            sb.append("这个账号在服务器上没有限制记录。");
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

    /** 主动向服务器重新拉一次资料，回来再读标记（探测双向限制用） */
    public static void refresh(final int account, final long userId, final Runnable callback) {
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
