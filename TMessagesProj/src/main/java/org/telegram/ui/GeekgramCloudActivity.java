/*
 * Geekgram - 云端账号备份
 *
 * 邮箱注册 / 登录；把本机账号文件打包上传；换台手机登录同一个邮箱下载回来直接导入。
 * 界面按 Telegram 原生设置页做（原生标题栏 / 分组卡片 / 原生行控件）。
 */
package org.telegram.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.GeekgramAccountImport;
import org.telegram.messenger.GeekgramBackupZip;
import org.telegram.messenger.GeekgramCloud;
import org.telegram.messenger.GeekgramRestart;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ListView.AdapterWithDiffUtils;
import org.telegram.ui.Components.RecyclerListView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;

public class GeekgramCloudActivity extends BaseFragment {

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_TEXT = 1;
    private static final int VIEW_TYPE_SHADOW = 2;

    private static final int ID_ACCOUNT = 0;
    private static final int ID_CREATED = 1;
    private static final int ID_UPLOAD = 2;
    private static final int ID_REFRESH = 3;
    private static final int ID_PASSWORD = 4;
    private static final int ID_LOGOUT = 5;
    private static final int ID_ITEM_BASE = 1000;

    private RecyclerListView listView;
    private ListAdapter adapter;
    private final ArrayList<ItemInner> items = new ArrayList<>();
    private final ArrayList<ItemInner> oldItems = new ArrayList<>();

    private static final ArrayList<JSONObject> backups = new ArrayList<>();
    private static String statusLine = "";
    private static boolean busy;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);

        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle("云端账号备份");
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        fragmentView = new android.widget.FrameLayout(context);
        android.widget.FrameLayout frameLayout = (android.widget.FrameLayout) fragmentView;

        listView = new RecyclerListView(context);
        listView.setSections();
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setVerticalScrollBarEnabled(false);
        listView.setSectionsDrawBackground(true);
        listView.setLayoutAnimation(null);
        listView.setAdapter(adapter = new ListAdapter());
        DefaultItemAnimator itemAnimator = new DefaultItemAnimator();
        itemAnimator.setDurations(350);
        itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        itemAnimator.setDelayAnimations(false);
        itemAnimator.setSupportsChangeAnimations(false);
        listView.setItemAnimator(itemAnimator);
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        listView.setOnItemClickListener((view, position) -> onItemClick(position));

        updateItems(false);
        if (GeekgramCloud.isLoggedIn() && backups.isEmpty()) {
            loadList(false);
        }
        return fragmentView;
    }

    // ------------------------------------------------------------ 操作

    private void onItemClick(int position) {
        if (position < 0 || position >= items.size()) {
            return;
        }
        final ItemInner item = items.get(position);
        if (item.id >= ID_ITEM_BASE) {
            final int index = item.id - ID_ITEM_BASE;
            if (index >= 0 && index < backups.size()) {
                showBackupMenu(backups.get(index));
            }
            return;
        }
        switch (item.id) {
            case ID_ACCOUNT:
                showAuthDialog();
                break;
            case ID_UPLOAD:
                doUpload();
                break;
            case ID_REFRESH:
                loadList(true);
                break;
            case ID_PASSWORD:
                showPasswordDialog();
                break;
            case ID_LOGOUT:
                confirmLogout();
                break;
        }
    }

    private void confirmLogout() {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle("退出云端账号");
        b.setMessage("退出后本机的账号备份还在，重新登录同一个邮箱就能再取回来。");
        b.setPositiveButton("退出", (d, w) -> {
            GeekgramCloud.logout();
            backups.clear();
            updateItems(true);
        });
        b.setNegativeButton("取消", null);
        showDialog(b.create());
    }

    private void showAuthDialog() {
        if (getParentActivity() == null) {
            return;
        }
        final Context ctx = getParentActivity();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditTextBoldCursor email = field(ctx, "邮箱", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        final EditTextBoldCursor password = field(ctx, "密码（至少 6 位）", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(email, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 24, 12, 24, 0));
        box.addView(password, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 24, 6, 24, 0));

        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle(GeekgramCloud.isLoggedIn() ? "切换云端账号" : "云端备份账号");
        b.setMessage("用邮箱注册一个账号，账号文件就存在你自己的云端，换手机登录同一个邮箱取回。");
        b.setView(box);
        b.setPositiveButton("登录", (d, w) -> doAuth(email.getText().toString().trim(),
                password.getText().toString(), false));
        b.setNeutralButton("注册", (d, w) -> doAuth(email.getText().toString().trim(),
                password.getText().toString(), true));
        b.setNegativeButton("取消", null);
        showDialog(b.create());
    }

    private void showPasswordDialog() {
        if (getParentActivity() == null) {
            return;
        }
        final Context ctx = getParentActivity();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditTextBoldCursor pw = field(ctx, "新密码（至少 6 位）", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(pw, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 24, 12, 24, 0));

        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("修改云端密码");
        b.setView(box);
        b.setPositiveButton("保存", (d, w) -> {
            final String p = pw.getText().toString();
            if (p.length() < 6) {
                toast("密码至少 6 位");
                return;
            }
            new Thread(() -> {
                final GeekgramCloud.Result r = GeekgramCloud.changePassword(p);
                AndroidUtilities.runOnUIThread(() -> toast(r.ok ? "密码已改" : "改失败：" + r.error));
            }, "gk-cloud-pw").start();
        });
        b.setNegativeButton("取消", null);
        showDialog(b.create());
    }

    private EditTextBoldCursor field(Context ctx, String hint, int inputType) {
        EditTextBoldCursor f = new EditTextBoldCursor(ctx);
        f.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        org.telegram.ui.ActionBar.ThemeBind.hintTextColor(f, Theme.key_windowBackgroundWhiteHintText, null);
        org.telegram.ui.ActionBar.ThemeBind.textColor(f, Theme.key_windowBackgroundWhiteBlackText, null);
        f.setBackgroundDrawable(null);
        org.telegram.ui.ActionBar.ThemeBind.lineColors(f, Theme.key_windowBackgroundWhiteInputField,
                Theme.key_windowBackgroundWhiteInputFieldActivated, Theme.key_text_RedRegular, null);
        f.setMaxLines(1);
        f.setLines(1);
        f.setSingleLine(true);
        f.setGravity(Gravity.LEFT);
        f.setInputType(inputType);
        f.setImeOptions(EditorInfo.IME_ACTION_DONE);
        f.setHint(hint);
        org.telegram.ui.ActionBar.ThemeBind.cursorColor(f, Theme.key_windowBackgroundWhiteBlackText, null);
        f.setCursorSize(AndroidUtilities.dp(20));
        f.setCursorWidth(1.5f);
        return f;
    }

    private void doAuth(String email, String password, boolean register) {
        if (TextUtils.isEmpty(email) || TextUtils.isEmpty(password)) {
            toast("邮箱和密码都要填");
            return;
        }
        statusLine = register ? "正在注册…" : "正在登录…";
        updateItems(true);
        new Thread(() -> {
            final GeekgramCloud.Result r = register
                    ? GeekgramCloud.register(email, password)
                    : GeekgramCloud.login(email, password);
            AndroidUtilities.runOnUIThread(() -> {
                if (!r.ok) {
                    statusLine = "";
                    updateItems(true);
                    toast((register ? "注册失败：" : "登录失败：") + r.error);
                    return;
                }
                statusLine = "";
                toast(register ? "注册好了，账号已经登录" : "登录成功");
                updateItems(true);
                loadList(false);
            });
        }, "gk-cloud-auth").start();
    }

    private void loadList(boolean toastResult) {
        if (!GeekgramCloud.isLoggedIn()) {
            if (toastResult) {
                toast("先登录云端账号");
            }
            return;
        }
        if (busy) {
            return;
        }
        busy = true;
        statusLine = "正在读取云端备份…";
        updateItems(true);
        new Thread(() -> {
            final GeekgramCloud.Result r = GeekgramCloud.list();
            AndroidUtilities.runOnUIThread(() -> {
                busy = false;
                statusLine = "";
                if (!r.ok) {
                    if (TextUtils.isEmpty(r.error) || r.error.contains("401") || r.error.contains("未登录")) {
                        GeekgramCloud.logout();
                    }
                    updateItems(true);
                    if (toastResult) {
                        toast("读取失败：" + r.error);
                    }
                    return;
                }
                backups.clear();
                if (r.data != null) {
                    backups.addAll(GeekgramCloud.toList(r.data.optJSONArray("files")));
                }
                updateItems(true);
                if (toastResult) {
                    toast(backups.isEmpty() ? "云端还没有备份" : "共 " + backups.size() + " 份备份");
                }
            });
        }, "gk-cloud-list").start();
    }

    private void doUpload() {
        if (!GeekgramCloud.isLoggedIn()) {
            toast("先登录云端账号");
            return;
        }
        if (busy) {
            return;
        }
        busy = true;
        statusLine = "正在打包并上传…";
        updateItems(true);
        new Thread(() -> {
            String error = null;
            int count = 0;
            try {
                File cache = new File(ApplicationLoader.applicationContext.getCacheDir(), "gk-cloud");
                if (!cache.exists()) {
                    cache.mkdirs();
                }
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
                File zip = new File(cache, "geekgram-account-" + stamp + ".zip");
                count = GeekgramBackupZip.buildZip(zip);
                if (count == 0) {
                    error = "本机没扫到账号数据，先登录一个账号再上传";
                } else {
                    GeekgramCloud.Result r = GeekgramCloud.upload(zip, "本机 " + count + " 个文件");
                    if (!r.ok) {
                        error = r.error;
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
                error = e.getMessage() == null ? "打包失败" : e.getMessage();
            }
            final String err = error;
            final int cnt = count;
            AndroidUtilities.runOnUIThread(() -> {
                busy = false;
                statusLine = "";
                updateItems(true);
                if (err != null) {
                    toast("上传失败：" + err);
                    return;
                }
                toast("已上传 " + cnt + " 个文件到云端");
                loadList(false);
            });
        }, "gk-cloud-upload").start();
    }

    private void showBackupMenu(JSONObject obj) {
        if (getParentActivity() == null) {
            return;
        }
        final String id = obj.optString("id");
        final String name = obj.optString("name", "备份");
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle(name);
        b.setMessage("大小 " + GeekgramCloud.readableSize(obj.optLong("size"))
                + "\n上传时间 " + fmtTime(obj.optString("createdAt"))
                + "\n\n「下载并导入」会把这份备份写进本机，然后重启一次让账号生效。");
        b.setPositiveButton("下载并导入", (d, w) -> doDownloadAndImport(id, name));
        b.setNeutralButton("删除这份", (d, w) -> confirmDelete(id, name));
        b.setNegativeButton("取消", null);
        showDialog(b.create());
    }

    private void confirmDelete(String id, String name) {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle("删除备份");
        b.setMessage("删掉「" + name + "」？删了就取不回来了。");
        b.setPositiveButton("删除", (d, w) -> new Thread(() -> {
            final GeekgramCloud.Result r = GeekgramCloud.delete(id);
            AndroidUtilities.runOnUIThread(() -> {
                toast(r.ok ? "已删除" : "删除失败：" + r.error);
                loadList(false);
            });
        }, "gk-cloud-del").start());
        b.setNegativeButton("取消", null);
        showDialog(b.create());
    }

    private void doDownloadAndImport(String id, String name) {
        if (busy) {
            return;
        }
        busy = true;
        statusLine = "正在下载备份…";
        updateItems(true);
        new Thread(() -> {
            String error = null;
            int docs = 0, xml = 0;
            try {
                File cache = new File(ApplicationLoader.applicationContext.getCacheDir(), "gk-cloud");
                if (!cache.exists()) {
                    cache.mkdirs();
                }
                File zip = new File(cache, "cloud-" + id + ".zip");
                GeekgramCloud.Result r = GeekgramCloud.download(id, zip);
                if (!r.ok) {
                    error = r.error;
                } else {
                    GeekgramAccountImport.begin();
                    int[] res = GeekgramBackupZip.importZip(zip, null);
                    docs = res[0];
                    xml = res[1];
                    if (docs == 0 && xml == 0) {
                        error = "这份备份里没有可用的账号文件";
                    } else if (!GeekgramAccountImport.commit()) {
                        error = "写入暂存区失败";
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
                error = e.getMessage() == null ? "导入失败" : e.getMessage();
            }
            final String err = error;
            final int d = docs, x = xml;
            AndroidUtilities.runOnUIThread(() -> {
                busy = false;
                statusLine = "";
                updateItems(true);
                if (err != null) {
                    toast("导入失败：" + err);
                    return;
                }
                toast("已导入 " + d + " 个凭据 / " + x + " 份配置，正在重启…");
                if (getParentActivity() != null) {
                    GeekgramRestart.cold(getParentActivity());
                }
            });
        }, "gk-cloud-download").start();
    }

    // ------------------------------------------------------------ 列表

    private void updateItems(boolean animated) {
        oldItems.clear();
        oldItems.addAll(items);
        items.clear();

        items.add(new ItemInner(VIEW_TYPE_HEADER, -1, "云端账号"));
        if (GeekgramCloud.isLoggedIn()) {
            items.add(new ItemInner(VIEW_TYPE_TEXT, ID_ACCOUNT, GeekgramCloud.getEmail()));
            items.add(new ItemInner(VIEW_TYPE_TEXT, ID_CREATED, "点击切换账号"));
            items.add(new ItemInner(VIEW_TYPE_TEXT, ID_PASSWORD, "改云端密码"));
        } else {
            items.add(new ItemInner(VIEW_TYPE_TEXT, ID_ACCOUNT, "点这里登录或注册"));
        }
        items.add(new ItemInner(VIEW_TYPE_SHADOW, -1, TextUtils.isEmpty(statusLine)
                ? "账号文件是你账号的钥匙，存在你自己的云端账号里，别人看不到。"
                : statusLine));

        if (GeekgramCloud.isLoggedIn()) {
            items.add(new ItemInner(VIEW_TYPE_HEADER, -2, "备份"));
            items.add(new ItemInner(VIEW_TYPE_TEXT, ID_UPLOAD, busy ? "处理中…" : "打包本机账号并上传"));
            items.add(new ItemInner(VIEW_TYPE_TEXT, ID_REFRESH, backups.isEmpty()
                    ? "还没有云端备份" : "共 " + backups.size() + " 份 · 点击刷新"));
            for (int a = 0; a < backups.size(); a++) {
                JSONObject o = backups.get(a);
                String name = o.optString("name", "备份");
                String sub = GeekgramCloud.readableSize(o.optLong("size")) + " · " + fmtTime(o.optString("createdAt"));
                items.add(new ItemInner(VIEW_TYPE_TEXT, ID_ITEM_BASE + a, sub, name));
            }
            items.add(new ItemInner(VIEW_TYPE_SHADOW, -1,
                    "换手机装同一个 App → 登录同一个邮箱 → 点开一份备份 → 下载并导入，会自动重启一次。"));

            items.add(new ItemInner(VIEW_TYPE_HEADER, -3, "其它"));
            items.add(new ItemInner(VIEW_TYPE_TEXT, ID_LOGOUT, "退出云端账号"));
            items.add(new ItemInner(VIEW_TYPE_SHADOW, -1, null));
        }

        if (adapter == null) {
            return;
        }
        if (animated) {
            adapter.setItems(oldItems, items);
        } else {
            adapter.notifyDataSetChanged();
        }
    }

    private static String fmtTime(String iso) {
        if (TextUtils.isEmpty(iso)) {
            return "-";
        }
        try {
            String s = iso.replace("Z", "+00:00");
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            Date d = in.parse(s.length() >= 19 ? s.substring(0, 19) : s);
            SimpleDateFormat out = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
            return d == null ? iso : out.format(d);
        } catch (Throwable e) {
            return iso;
        }
    }

    private void toast(CharSequence text) {
        if (getParentActivity() == null) {
            return;
        }
        Toast.makeText(getParentActivity(), text, Toast.LENGTH_SHORT).show();
    }

    private static class ItemInner extends AdapterWithDiffUtils.Item {
        public final CharSequence title;
        public final CharSequence value;
        public final int id;

        ItemInner(int viewType, int id, CharSequence value) {
            this(viewType, id, value, null);
        }

        ItemInner(int viewType, int id, CharSequence value, CharSequence title) {
            super(viewType, false);
            this.id = id;
            this.value = value;
            this.title = title;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            ItemInner item = (ItemInner) o;
            return id == item.id && Objects.equals(value, item.value) && Objects.equals(title, item.title);
        }
    }

    private class ListAdapter extends AdapterWithDiffUtils {

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final View view;
            if (viewType == VIEW_TYPE_HEADER) {
                view = new HeaderCell(getContext());
            } else if (viewType == VIEW_TYPE_TEXT) {
                view = new TextSettingsCell(getContext());
            } else {
                view = new TextInfoPrivacyCell(getContext());
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (position < 0 || position >= items.size()) {
                return;
            }
            final ItemInner item = items.get(position);
            final boolean divider = position + 1 < items.size() && items.get(position + 1).viewType == item.viewType;
            if (holder.getItemViewType() == VIEW_TYPE_HEADER) {
                ((HeaderCell) holder.itemView).setText(item.value);
            } else if (holder.getItemViewType() == VIEW_TYPE_SHADOW) {
                final TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                if (TextUtils.isEmpty(item.value)) {
                    cell.setFixedSize(12);
                    cell.setText(null);
                } else {
                    cell.setFixedSize(0);
                    cell.setText(item.value);
                }
            } else {
                final TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                CharSequence title = item.title != null ? item.title : "";
                if (TextUtils.isEmpty(title)) {
                    switch (item.id) {
                        case ID_ACCOUNT:
                            title = "云端账号";
                            break;
                        case ID_CREATED:
                            title = "注册时间";
                            break;
                        case ID_PASSWORD:
                            title = "修改密码";
                            break;
                        case ID_UPLOAD:
                            title = "上传当前账号备份";
                            break;
                        case ID_REFRESH:
                            title = "云端备份";
                            break;
                        case ID_LOGOUT:
                            title = "退出登录";
                            break;
                        default:
                            title = "备份";
                            break;
                    }
                }
                cell.setTextAndValue(title, item.value, divider);
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == VIEW_TYPE_TEXT;
        }

        @Override
        public int getItemViewType(int position) {
            if (position < 0 || position >= items.size()) {
                return 0;
            }
            return items.get(position).viewType;
        }
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Nullable
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }
}
