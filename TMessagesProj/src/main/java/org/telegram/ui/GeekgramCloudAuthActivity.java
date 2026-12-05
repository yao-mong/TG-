/*
 * Geekgram - 云端账号：登录 / 注册分成两个页面
 *
 * 以前是一个弹窗里同时摆邮箱、密码、验证码和「注册 / 登录」两个按钮，
 * 填起来分不清当前是在登录还是注册。现在拆成两页：
 *   登录页：邮箱 + 密码 → 登录
 *   注册页：邮箱 + 验证码 + 密码 → 注册
 * 两页互相跳转，外观跟 Telegram 自己的设置页一致（同一个标题栏、同一套卡片和行）。
 */
package org.telegram.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.GeekgramCloud;
import org.telegram.ui.Components.EditTextBoldCursor;

public class GeekgramCloudAuthActivity extends Activity {

    public static final String EXTRA_MODE = "gk_cloud_mode";
    public static final int MODE_LOGIN = 0;
    public static final int MODE_REGISTER = 1;

    private static Runnable pendingCallback;

    /** 从任意位置打开登录 / 注册页；成功后回调（用于刷新调用方的列表） */
    public static void start(Activity ctx, int mode, Runnable onDone) {
        if (ctx == null) {
            return;
        }
        pendingCallback = onDone;
        try {
            Intent intent = new Intent(ctx, GeekgramCloudAuthActivity.class);
            intent.putExtra(EXTRA_MODE, mode);
            ctx.startActivity(intent);
        } catch (Throwable e) {
            pendingCallback = null;
            Toast.makeText(ctx, "打不开云端账号页面", Toast.LENGTH_SHORT).show();
        }
    }

    private int mode;
    private EditTextBoldCursor emailField;
    private EditTextBoldCursor passwordField;
    private EditTextBoldCursor codeField;
    private TextView sendButton;
    private LinearLayout submitButton;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mode = getIntent() == null ? MODE_LOGIN : getIntent().getIntExtra(EXTRA_MODE, MODE_LOGIN);
        build();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }

    private void build() {
        GeekgramUi.applySystemBars(this);
        final boolean register = mode == MODE_REGISTER;

        GeekgramUi.Screen screen = GeekgramUi.screen(this, register ? "注册云端账号" : "登录云端账号",
                this::finish);
        setContentView(screen.root);

        GeekgramUi.section(screen.content, register ? "注册" : "登录");
        LinearLayout card = GeekgramUi.card(this);

        emailField = GeekgramUi.input(this, "邮箱",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        GeekgramUi.addInput(card, emailField);
        GeekgramUi.addDivider(card);

        if (register) {
            codeField = GeekgramUi.input(this, "邮箱验证码（6 位数字）", InputType.TYPE_CLASS_NUMBER);
            sendButton = new TextView(this);
            sendButton.setText("获取验证码");
            GeekgramUi.addInputWithAction(card, codeField, sendButton);
            GeekgramUi.addDivider(card);
        }

        passwordField = GeekgramUi.input(this, "密码（至少 6 位）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        GeekgramUi.addInput(card, passwordField);
        GeekgramUi.addCard(screen.content, card, 0);

        submitButton = GeekgramUi.primaryButton(this, register ? "注册" : "登录", v -> submit());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = GeekgramUi.dp(16);
        screen.content.addView(submitButton, params);

        TextView switchMode = GeekgramUi.textButton(this,
                register ? "已有账号？返回登录" : "没有账号？注册一个",
                v -> switchPage(register ? MODE_LOGIN : MODE_REGISTER));
        screen.content.addView(switchMode, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        GeekgramUi.section(screen.content, "说明");
        LinearLayout noteCard = GeekgramUi.card(this);
        noteCard.addView(GeekgramUi.note(this, register
                ? "先点「获取验证码」，把邮箱收到的 6 位数字填进去再注册。\n验证码 10 分钟内有效，只能用一次。\n注册好之后，账号文件就存在你自己的云端账号里，别人看不到。"
                : "用注册时的邮箱和密码登录。登录后可以取回你存在云端的账号文件，也可以在换手机时先上传一份。\n忘记密码就先去注册页，用邮箱验证码重新设一个。"));
        GeekgramUi.addCard(screen.content, noteCard, 0);

        if (register && sendButton != null) {
            sendButton.setOnClickListener(v -> sendCode());
        }
    }

    private void switchPage(int newMode) {
        mode = newMode;
        build();
    }

    private void sendCode() {
        final String mail = emailField.getText().toString().trim();
        if (!mail.contains("@") || !mail.contains(".")) {
            toast("先填一个正确的邮箱");
            return;
        }
        sendButton.setEnabled(false);
        sendButton.setText("发送中…");
        new Thread(() -> {
            final GeekgramCloud.Result r = GeekgramCloud.sendCode(mail, "register");
            AndroidUtilities.runOnUIThread(() -> {
                if (r.ok) {
                    toast("验证码已发到 " + (r.data != null ? r.data.optString("email", mail) : mail));
                    countdown(sendButton, 60);
                } else {
                    sendButton.setEnabled(true);
                    sendButton.setText("获取验证码");
                    toast(r.error == null ? "发送失败" : r.error);
                }
            });
        }, "gk-code").start();
    }

    private void submit() {
        if (busy) {
            return;
        }
        final boolean register = mode == MODE_REGISTER;
        final String mail = emailField.getText().toString().trim();
        final String pw = passwordField.getText().toString();
        final String cd = register ? codeField.getText().toString().trim() : "";
        if (!mail.contains("@") || !mail.contains(".")) {
            toast("先填一个正确的邮箱");
            return;
        }
        if (pw.length() < 6) {
            toast("密码至少 6 位");
            return;
        }
        if (register && TextUtils.isEmpty(cd)) {
            toast("注册要先点「获取验证码」，再填收到的 6 位数字");
            return;
        }
        busy = true;
        submitButton.setEnabled(false);
        submitButton.setText(register ? "注册中…" : "登录中…");
        new Thread(() -> {
            final GeekgramCloud.Result r = register
                    ? GeekgramCloud.register(mail, pw, cd)
                    : GeekgramCloud.login(mail, pw);
            AndroidUtilities.runOnUIThread(() -> {
                busy = false;
                submitButton.setEnabled(true);
                submitButton.setText(register ? "注册" : "登录");
                if (!r.ok) {
                    toast((register ? "注册失败：" : "登录失败：") + (r.error == null ? "" : r.error));
                    return;
                }
                toast(register ? "注册成功，已经登录" : "登录成功");
                runCallback();
                finish();
            });
        }, "gk-auth").start();
    }

    private static void runCallback() {
        final Runnable cb = pendingCallback;
        pendingCallback = null;
        if (cb != null) {
            AndroidUtilities.runOnUIThread(cb);
        }
    }

    private static void countdown(final TextView btn, int seconds) {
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

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
    }
}
