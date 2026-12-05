package org.telegram.ui;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.TypedValue;
import android.util.Xml;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.json.JSONObject;
import org.telegram.messenger.GeekgramAccountImport;
import org.telegram.messenger.GeekgramBackupZip;
import org.telegram.messenger.GeekgramCloud;
import org.telegram.messenger.GeekgramRestart;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.AlertDialog;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Geekgram: 用账号数据文件登录。
 * 支持导入 Telegram 的账号数据文件（tgnet.dat / dcNconf.dat / userconfig.xml），
 * 也支持包含这些文件的 zip 包。导入完成后重启即可直接进入已登录状态。
 */
public class AccountDataImportActivity extends Activity {

    private static final int REQ_PICK = 4901;

    private final ArrayList<Uri> picked = new ArrayList<>();
    private TextView pickedView;
    private TextView logView;
    private TextView pickValue;
    private TextView cloudValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GeekgramUi.applySystemBars(this);

        GeekgramUi.Screen screen = GeekgramUi.screen(this, "用账号文件登录", this::finish);
        setContentView(screen.root);

        GeekgramUi.section(screen.content, "账号数据");
        LinearLayout files = GeekgramUi.card(this);
        pickValue = GeekgramUi.addAction(files, "选择账号数据文件", "未选", GeekgramUi.accent(), true,
                v -> pickFiles());
        pickedView = GeekgramUi.note(this, "还没选文件");
        files.addView(pickedView);
        GeekgramUi.addCard(screen.content, files, 0);

        GeekgramUi.section(screen.content, "云端账号");
        LinearLayout cloud = GeekgramUi.card(this);
        cloudValue = GeekgramUi.addAction(cloud, "从云端账号取回", cloudLabel(),
                GeekgramUi.accent(), true, v -> cloudFetch());
        cloud.addView(GeekgramUi.note(this, "登录你存账号文件时用的邮箱，直接取回那份备份"));
        GeekgramUi.addCard(screen.content, cloud, 0);

        TextView doImport = GeekgramUi.primaryButton(this, "开始导入", v -> runImport());
        LinearLayout.LayoutParams importParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        importParams.topMargin = dp(16);
        screen.content.addView(doImport, importParams);

        GeekgramUi.section(screen.content, "导入日志");
        LinearLayout logs = GeekgramUi.card(this);
        logView = GeekgramUi.mono(this, "");
        logs.addView(logView);
        GeekgramUi.addCard(screen.content, logs, 0);

        GeekgramUi.section(screen.content, "其他");
        LinearLayout others = GeekgramUi.card(this);
        GeekgramUi.addAction(others, "热重启", GeekgramUi.accent(), true, v -> {
            if (!GeekgramRestart.hot(this)) {
                Toast.makeText(this, "有一份导入还没生效，退出应用重新打开后才生效", Toast.LENGTH_LONG).show();
            }
        });
        GeekgramUi.addAction(others, "导出当前账号数据（zip）", GeekgramUi.accent(), false, v -> {
            try {
                startActivity(new Intent(this, AccountDataExportActivity.class));
            } catch (Throwable e) {
                Toast.makeText(this, "打不开导出页", Toast.LENGTH_SHORT).show();
            }
        });
        GeekgramUi.addCard(screen.content, others, 0);
    }

    // ------------------------------------------------------------ 云端取回

    private String cloudLabel() {
        return GeekgramCloud.isLoggedIn() ? GeekgramCloud.getEmail() : "未登录";
    }

    private void cloudFetch() {
        if (!GeekgramCloud.isLoggedIn()) {
            GeekgramCloudAuthActivity.start(this, GeekgramCloudAuthActivity.MODE_LOGIN, this::cloudFetch);
            return;
        }
        Toast.makeText(this, "正在读取云端备份…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final GeekgramCloud.Result r = GeekgramCloud.list();
            runOnUiThread(() -> {
                if (cloudValue != null) {
                    cloudValue.setText(cloudLabel());
                }
                if (!r.ok) {
                    Toast.makeText(this, "读取失败：" + (r.error == null ? "" : r.error),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                ArrayList<JSONObject> files = GeekgramCloud.toList(
                        r.data == null ? null : r.data.optJSONArray("files"));
                if (files.isEmpty()) {
                    new AlertDialog.Builder(this)
                            .setTitle("云端备份")
                            .setMessage("这个云端账号下还没有备份。\n\n先在旧手机上「设置 → Geekgram → 云端备份」上传一份，这里就能取回。")
                            .setPositiveButton("切换账号", (d, w) -> switchCloudAccount())
                            .setNegativeButton("知道了", null)
                            .show();
                    return;
                }
                CharSequence[] names = new CharSequence[files.size()];
                for (int a = 0; a < files.size(); a++) {
                    JSONObject o = files.get(a);
                    names[a] = o.optString("name", "备份") + "  ·  "
                            + GeekgramCloud.readableSize(o.optLong("size"));
                }
                new AlertDialog.Builder(this)
                        .setTitle("云端备份 · " + GeekgramCloud.getEmail())
                        .setItems(names, (d, which) -> downloadAndImport(files.get(which)))
                        .setNeutralButton("切换账号", (d, w) -> switchCloudAccount())
                        .setNegativeButton("取消", null)
                        .show();
            });
        }, "gk-import-cloud").start();
    }

    /** 退出当前云端账号，回到登录页换一个邮箱 */
    private void switchCloudAccount() {
        GeekgramCloud.logout();
        if (cloudValue != null) {
            cloudValue.setText(cloudLabel());
        }
        GeekgramCloudAuthActivity.start(this, GeekgramCloudAuthActivity.MODE_LOGIN, this::cloudFetch);
    }

    private void downloadAndImport(final JSONObject obj) {
        final String id = obj.optString("id");
        final String name = obj.optString("name", "备份");
        logView.setText("");
        log("正在下载：" + name);
        new Thread(() -> {
            try {
                File cache = new File(getCacheDir(), "gk-cloud");
                if (!cache.exists()) {
                    cache.mkdirs();
                }
                File zip = new File(cache, "cloud-" + id + ".zip");
                GeekgramCloud.Result r = GeekgramCloud.download(id, zip);
                if (!r.ok) {
                    log("下载失败：" + (r.error == null ? "" : r.error));
                    return;
                }
                log("下载完成，开始导入…");
                GeekgramAccountImport.begin();
                ArrayList<String> lines = new ArrayList<>();
                int[] res = GeekgramBackupZip.importZip(zip, lines);
                for (String line : lines) {
                    log(line);
                }
                log("—— 完成：数据文件 " + res[0] + " 个，账号配置 " + res[1] + " 份");
                if (res[0] + res[1] == 0) {
                    log("这份备份里没有可用的账号文件");
                    return;
                }
                if (!GeekgramAccountImport.commit()) {
                    log("暂存失败，换个存储位置再试。");
                    return;
                }
                log("数据已暂存，正在重启…");
                runOnUiThread(() -> GeekgramRestart.cold(AccountDataImportActivity.this));
            } catch (Throwable e) {
                FileLog.e(e);
                log("出错：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
            }
        }, "gk-import-cloud-dl").start();
    }

    private void pickFiles() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQ_PICK);
        } catch (Throwable e) {
            Toast.makeText(this, "打不开文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float v) {
        return AndroidUtilities.dp(v);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null) {
            return;
        }
        picked.clear();
        if (data.getClipData() != null) {
            int count = data.getClipData().getItemCount();
            for (int a = 0; a < count; a++) {
                picked.add(data.getClipData().getItemAt(a).getUri());
            }
        } else if (data.getData() != null) {
            picked.add(data.getData());
        }
        StringBuilder sb = new StringBuilder("已选 " + picked.size() + " 个文件：\n");
        for (Uri uri : picked) {
            sb.append("· ").append(displayName(uri)).append('\n');
        }
        pickedView.setText(sb.toString());
        if (pickValue != null) {
            pickValue.setText("已选 " + picked.size() + " 个");
        }
    }

    private String displayName(Uri uri) {
        String name = null;
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    name = cursor.getString(idx);
                }
            }
        } catch (Throwable ignore) {
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignore) {
                }
            }
        }
        if (TextUtils.isEmpty(name)) {
            name = uri.getLastPathSegment();
        }
        return name == null ? "未知文件" : name;
    }

    private void log(String line) {
        runOnUiThread(() -> logView.append(line + "\n"));
    }

    private void runImport() {
        if (picked.isEmpty()) {
            Toast.makeText(this, "先选文件", Toast.LENGTH_SHORT).show();
            return;
        }
        logView.setText("");
        GeekgramAccountImport.begin();
        new Thread(() -> {
            int docs = 0;
            int xml = 0;
            int skipped = 0;
            for (Uri uri : picked) {
                String name = displayName(uri);
                String lower = name == null ? "" : name.toLowerCase();
                try {
                    if (lower.endsWith(".zip")) {
                        int[] r = importZip(uri);
                        docs += r[0];
                        xml += r[1];
                        skipped += r[2];
                    } else if (accountOfConfigName(name) >= 0) {
                        if (stageUserConfig(uri, accountOfConfigName(name))) {
                            xml++;
                        } else {
                            skipped++;
                        }
                    } else if (lower.endsWith(".dat")) {
                        if (stageDat(uri, name)) {
                            docs++;
                        } else {
                            skipped++;
                        }
                    } else {
                        skipped++;
                        log("跳过：" + name);
                    }
                } catch (Throwable e) {
                    skipped++;
                    FileLog.e(e);
                    log("出错：" + name + " " + e.getMessage());
                }
            }
            log("—— 完成：数据文件 " + docs + " 个，账号配置 " + xml + " 份，跳过 " + skipped + " 个");
            if (docs == 0 && xml == 0) {
                log("没导入到有效文件，确认一下选的是 tgnet.dat / dc1conf.dat / userconfig.xml");
                return;
            }
            int[] accounts = GeekgramAccountImport.stagedAccounts();
            if (accounts.length > 1) {
                log("这次带了 " + accounts.length + " 个账号的数据。");
            }
            if (!GeekgramAccountImport.commit()) {
                log("暂存失败，换个存储位置再试。");
                return;
            }
            log("数据已暂存。现在立刻重启，重启之后才算真正写进去（这一步不做的话会被旧的登录状态盖回去）。");
            runOnUiThread(() -> {
                Toast.makeText(this, "导入好了，正在重启…", Toast.LENGTH_SHORT).show();
                GeekgramRestart.cold(AccountDataImportActivity.this);
            });
        }).start();
    }

    /** .dat 写进暂存区：accountN 目录的记到账号 N，根级的记到账号 0 */
    private boolean stageDat(Uri uri, String name) {
        try {
            int account = 0;
            String base = name;
            if (name != null && name.startsWith("account") && name.contains("_")) {
                // account2_tgnet.dat 这种命名：记到账号 2
                String num = name.substring("account".length(), name.indexOf('_'));
                try {
                    account = Integer.parseInt(num);
                } catch (Throwable ignore) {
                    account = 0;
                }
                base = name.substring(name.indexOf('_') + 1);
            }
            if (!GeekgramAccountImport.acceptDatName(base)) {
                log("跳过：" + name + "（不是 tgnet.dat / dcNconf.dat）");
                return false;
            }
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return false;
            }
            boolean ok = GeekgramAccountImport.stageDat(account, base, in);
            in.close();
            log((ok ? "已暂存：" : "写入失败：") + base + (account == 0 ? "" : "（账号 " + (account + 1) + "）"));
            return ok;
        } catch (Throwable e) {
            FileLog.e(e);
            log("写入失败：" + name + " " + e.getMessage());
            return false;
        }
    }

    /** 从 zip 内路径里认出 accountN 目录名；根级 "account2/tgnet.dat" 和 "x/account2/tgnet.dat" 都认 */
    private String accountDirOf(String path) {
        if (TextUtils.isEmpty(path)) {
            return null;
        }
        String p = path.replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        String[] parts = p.split("/");
        if (parts.length < 2) {
            return null;
        }
        for (int a = 0; a < parts.length - 1; a++) {
            String seg = parts[a];
            if (seg.startsWith("account") && seg.length() > 7) {
                boolean allDigits = true;
                for (int b = 7; b < seg.length(); b++) {
                    if (!Character.isDigit(seg.charAt(b))) {
                        allDigits = false;
                        break;
                    }
                }
                if (allDigits) {
                    return seg;
                }
            }
        }
        return null;
    }

    /** 解压 zip，内部按路径分清是哪个账号，全部写进暂存区 */
    private int[] importZip(Uri uri) {
        int docs = 0, xml = 0, skipped = 0;
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            ZipInputStream zin = new ZipInputStream(in);
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String path = entry.getName();
                String base = path.substring(path.lastIndexOf('/') + 1);
                String lower = base.toLowerCase();
                int accountOfDir = accountOfDirName(accountDirOf(path));
                if (accountOfConfigName(base) >= 0) {
                    if (GeekgramAccountImport.stagePrefs(accountOfConfigName(base), zin)) {
                        xml++;
                        log("已暂存配置：账号 " + (accountOfConfigName(base) + 1));
                    } else {
                        skipped++;
                    }
                } else if (lower.endsWith(".dat")) {
                    if (!GeekgramAccountImport.acceptDatName(base)) {
                        skipped++;
                    } else if (GeekgramAccountImport.stageDat(accountOfDir < 0 ? 0 : accountOfDir, base, zin)) {
                        docs++;
                        log("已暂存：" + base + (accountOfDir > 0 ? "（账号 " + (accountOfDir + 1) + "）" : ""));
                    } else {
                        skipped++;
                    }
                } else {
                    skipped++;
                }
                zin.closeEntry();
            }
            zin.close();
        } catch (Throwable e) {
            FileLog.e(e);
            log("解压失败：" + e.getMessage());
        }
        return new int[]{docs, xml, skipped};
    }

    /** "account2" → 2；认不出返回 -1 */
    private int accountOfDirName(String dir) {
        if (TextUtils.isEmpty(dir) || !dir.startsWith("account")) {
            return -1;
        }
        try {
            int v = Integer.parseInt(dir.substring("account".length()));
            return v >= 0 && v < 4 ? v : -1;
        } catch (Throwable e) {
            return -1;
        }
    }

    /** userconfig 写进暂存区（等到开机再解析落盘） */
    private boolean stageUserConfig(Uri uri, int account) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return false;
            }
            boolean ok = GeekgramAccountImport.stagePrefs(account, in);
            in.close();
            log((ok ? "已暂存配置：账号 " : "配置写入失败：账号 ") + (account + 1));
            return ok;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        }
    }

    /**
     * 从配置文件名认出账号序号：userconfig.xml / userconfing.xml = 0，userconfigN.xml = N；不认返回 -1。
     * Telegram 的多账号配置是分开存的（账号 0 → userconfing，账号 N → userconfigN），
     * 不是同一份 xml 里的 user2/user3。以前只认账号 0 那一个名字，其余账号的配置直接跳过。
     */
    private int accountOfConfigName(String name) {
        if (name == null) {
            return -1;
        }
        String n = name.toLowerCase(Locale.US);
        int slash = n.lastIndexOf('/');
        if (slash >= 0) {
            n = n.substring(slash + 1);
        }
        if (n.equals("userconfing.xml") || n.equals("userconfig.xml")) {
            return 0;
        }
        if (!n.startsWith("userconfig") || !n.endsWith(".xml")) {
            return -1;
        }
        String tail = n.substring("userconfig".length(), n.length() - 4);
        if (tail.isEmpty()) {
            return -1;
        }
        for (int a = 0; a < tail.length(); a++) {
            if (!Character.isDigit(tail.charAt(a))) {
                return -1;
            }
        }
        try {
            int acc = Integer.parseInt(tail);
            return acc >= 0 && acc < 4 ? acc : -1;
        } catch (Throwable e) {
            return -1;
        }
    }


}
