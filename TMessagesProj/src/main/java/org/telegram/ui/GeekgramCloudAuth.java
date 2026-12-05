/*
 * Geekgram - 云端账号登录 / 注册（带邮箱验证码）
 *
 * 账号文件存在云端时，换手机只要登同一个邮箱就能取回来。
 * 注册必须过邮箱验证码，防止乱填邮箱占位。
 */
package org.telegram.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.GeekgramCloud;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

public class GeekgramCloudAuth {

    public interface Callback {
        /** 登录或注册成功 */
        void onDone();
    }

    public static void show(final Activity ctx, final Callback cb) {
        if (ctx == null) {
            return;
        }
        final LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);

        final EditTextBoldCursor email = field(ctx, "邮箱", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        final EditTextBoldCursor password = field(ctx, "密码（至少 6 位）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditTextBoldCursor code = field(ctx, "邮箱验证码（注册时填）", InputType.TYPE_CLASS_NUMBER);
        box.addView(email, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 24, 10, 24, 0));
        box.addView(password, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 24, 4, 24, 0));

        LinearLayout codeRow = new LinearLayout(ctx);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        codeRow.addView(code, LayoutHelper.createLinear(0, 44, 1f, 0, 0, 8, 0));

        final TextView send = new TextView(ctx);
        send.setText("获取验证码");
        send.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        send.setGravity(Gravity.CENTER);
        send.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(4), 0);
        ThemeBind.textColor(send, Theme.key_windowBackgroundWhiteBlueText, null);
        codeRow.addView(send, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44));
        box.addView(codeRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 24, 4, 24, 0));

        TextView hint = new TextView(ctx);
        hint.setText("注册要填邮箱收到的 6 位验证码；已有账号直接登录。");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        ThemeBind.textColor(hint, Theme.key_windowBackgroundWhiteGrayText, null);
        box.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 8, 24, 0));

        LinearLayout buttons = new LinearLayout(ctx);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);

        TextView cancel = actionText(ctx, "取消");
        TextView register = actionText(ctx, "注册");
        TextView login = actionText(ctx, "登录");
        buttons.addView(cancel, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44, 0, 0, 16, 0));
        buttons.addView(register, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44, 0, 0, 20, 0));
        buttons.addView(login, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44, 0, 0, 4, 0));
        box.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 24, 6, 16, 0));

        final AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle(GeekgramCloud.isLoggedIn() ? "切换云端账号" : "云端账号")
                .setView(box)
                .create();

        cancel.setOnClickListener(v -> dialog.dismiss());
        login.setOnClickListener(v -> submit(ctx, dialog, email, password, code, false, cb));
        register.setOnClickListener(v -> submit(ctx, dialog, email, password, code, true, cb));

        send.setOnClickListener(v -> {
            final String mail = email.getText().toString().trim();
            if (!mail.contains("@") || !mail.contains(".")) {
                toast(ctx, "先填一个正确的邮箱");
                return;
            }
            send.setEnabled(false);
            send.setText("发送中…");
            new Thread(() -> {
                final GeekgramCloud.Result r = GeekgramCloud.sendCode(mail, "register");
                AndroidUtilities.runOnUIThread(() -> {
                    if (r.ok) {
                        toast(ctx, "验证码已发到 " + (r.data != null ? r.data.optString("email", mail) : mail));
                        startCountdown(send, 60);
                    } else {
                        send.setEnabled(true);
                        send.setText("获取验证码");
                        toast(ctx, r.error == null ? "发送失败" : r.error);
                    }
                });
            }, "gk-code").start();
        });

        dialog.show();
    }

    private static TextView actionText(Context ctx, String text) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        v.setGravity(Gravity.CENTER);
        v.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
        ThemeBind.textColor(v, Theme.key_windowBackgroundWhiteBlueText, null);
        return v;
    }

    private static void startCountdown(final TextView btn, int seconds) {
        final Handler h = new Handler(Looper.getMainLooper());
        btn.setEnabled(false);
        final int[] remain = {seconds};
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (remain[0] > 0) {
                    btn.setText(remain[0] + " 秒后重发");
                    remain[0]--;
                    h.postDelayed(this, 1000);
                } else {
                    btn.setEnabled(true);
                    btn.setText("重新发送");
                }
            }
        };
        h.post(tick);
    }

    private static void submit(final Activity ctx, final AlertDialog dialog, EditText email,
                               EditText password, EditText code, final boolean register,
                               final Callback cb) {
        final String mail = email.getText().toString().trim();
        final String pw = password.getText().toString();
        final String cd = code.getText().toString().trim();
        if (!mail.contains("@") || !mail.contains(".")) {
            toast(ctx, "先填一个正确的邮箱");
            return;
        }
        if (pw.length() < 6) {
            toast(ctx, "密码至少 6 位");
            return;
        }
        if (register && TextUtils.isEmpty(cd)) {
            toast(ctx, "注册要先点「获取验证码」，再填收到的 6 位数字");
            return;
        }
        new Thread(() -> {
            final GeekgramCloud.Result r = register
                    ? GeekgramCloud.register(mail, pw, cd)
                    : GeekgramCloud.login(mail, pw);
            AndroidUtilities.runOnUIThread(() -> {
                if (!r.ok) {
                    toast(ctx, (register ? "注册失败：" : "登录失败：") + (r.error == null ? "" : r.error));
                    return;
                }
                dialog.dismiss();
                toast(ctx, register ? "注册成功，已经登录" : "登录成功");
                if (cb != null) {
                    cb.onDone();
                }
            });
        }, "gk-auth").start();
    }

    private static void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
    }

    private static EditTextBoldCursor field(Context ctx, String hint, int inputType) {
        EditTextBoldCursor f = new EditTextBoldCursor(ctx);
        f.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ThemeBind.hintTextColor(f, Theme.key_windowBackgroundWhiteHintText, null);
        ThemeBind.textColor(f, Theme.key_windowBackgroundWhiteBlackText, null);
        f.setBackgroundDrawable(null);
        ThemeBind.lineColors(f, Theme.key_windowBackgroundWhiteInputField,
                Theme.key_windowBackgroundWhiteInputFieldActivated, Theme.key_text_RedRegular, null);
        f.setMaxLines(1);
        f.setLines(1);
        f.setSingleLine(true);
        f.setGravity(Gravity.LEFT);
        f.setInputType(inputType);
        f.setImeOptions(EditorInfo.IME_ACTION_DONE);
        f.setHint(hint);
        ThemeBind.cursorColor(f, Theme.key_windowBackgroundWhiteBlackText, null);
        f.setCursorSize(AndroidUtilities.dp(20));
        f.setCursorWidth(1.5f);
        return f;
    }
}
