/*
 * Geekgram - 设置里的专属页
 *
 * 界面完全按 Telegram 原生设置页来做：原生标题栏、分组卡片、原生行控件
 * （TextSettingsCell / TextCheckCell / HeaderCell / TextInfoPrivacyCell），
 * 跟随主题与深色模式，行为和其它设置页一致。
 *
 * 检查更新、云更新公告、防撤回开关、撤回记录、本地会员、节点、导出账号数据都在这里。
 */
package org.telegram.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.ClashCoreManager;
import org.telegram.messenger.GeekgramAnnounce;
import org.telegram.messenger.GeekgramRevokeCache;
import org.telegram.messenger.GeekgramUpdateChecker;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.ListView.AdapterWithDiffUtils;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Objects;

public class GeekgramSettingsActivity extends BaseFragment {

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_TEXT = 1;
    private static final int VIEW_TYPE_CHECK = 2;
    private static final int VIEW_TYPE_SHADOW = 3;

    private static final int ID_VERSION = 0;
    private static final int ID_UPDATE = 1;
    private static final int ID_ANNOUNCE = 2;
    private static final int ID_REVOKE = 3;
    private static final int ID_RECORDS = 4;
    private static final int ID_PREMIUM = 5;
    private static final int ID_NODES = 6;
    private static final int ID_HIDE_CORE = 7;
    private static final int ID_EXPORT = 8;
    private static final int ID_CLOUD = 9;

    private RecyclerListView listView;
    private ListAdapter adapter;
    private final ArrayList<ItemInner> items = new ArrayList<>();
    private final ArrayList<ItemInner> oldItems = new ArrayList<>();

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);

        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle("Geekgram");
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
        frameLayout.addView(listView, org.telegram.ui.Components.LayoutHelper.createFrame(
                org.telegram.ui.Components.LayoutHelper.MATCH_PARENT,
                org.telegram.ui.Components.LayoutHelper.MATCH_PARENT));
        listView.setOnItemClickListener((view, position) -> onItemClick(view, position));

        updateItems(false);
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null) {
            updateItems(true);
        }
    }

    private void onItemClick(View view, int position) {
        if (position < 0 || position >= items.size()) {
            return;
        }
        final ItemInner item = items.get(position);
        switch (item.id) {
            case ID_UPDATE:
                checkUpdate();
                break;
            case ID_ANNOUNCE:
                try {
                    GeekgramAnnounce.showLatest(getParentActivity());
                } catch (Throwable e) {
                    toast("打不开公告");
                }
                break;
            case ID_REVOKE: {
                final boolean next = !GeekgramRevokeCache.isEnabled();
                GeekgramRevokeCache.setEnabled(next);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(next);
                }
                updateItems(true);
                toast(next ? "防撤回已开启" : "防撤回已关闭");
                break;
            }
            case ID_RECORDS:
                if (getParentActivity() != null) getParentActivity().startActivity(new android.content.Intent(getParentActivity(), GeekgramRevokeActivity.class));
                break;
            case ID_PREMIUM: {
                final boolean next = !UserConfig.isLocalPremiumEnabled();
                UserConfig.setLocalPremiumEnabled(next);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(next);
                }
                updateItems(true);
                toast(next ? "本地会员已开启" : "本地会员已关闭");
                break;
            }
            case ID_NODES:
                try {
                    if (getParentActivity() != null) getParentActivity().startActivity(new android.content.Intent(getParentActivity(), ProxyNodeActivity.class));
                } catch (Throwable e) {
                    toast("打不开节点选择");
                }
                break;
            case ID_HIDE_CORE: {
                final boolean next = !ClashCoreManager.isCorePanelHidden();
                ClashCoreManager.setCorePanelHidden(next);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(next);
                }
                updateItems(true);
                toast(next ? "代理页已隐藏内核面板入口" : "代理页已显示内核面板入口");
                break;
            }
            case ID_EXPORT:
                try {
                    if (getParentActivity() != null) getParentActivity().startActivity(new android.content.Intent(getParentActivity(), AccountDataExportActivity.class));
                } catch (Throwable e) {
                    toast("打不开导出页");
                }
                break;
            case ID_CLOUD:
                try {
                    presentFragment(new GeekgramCloudActivity());
                } catch (Throwable e) {
                    toast("打不开云端备份");
                }
                break;
        }
    }

    private void checkUpdate() {
        if (getParentActivity() == null) {
            return;
        }
        toast("正在检查…");
        GeekgramUpdateChecker.checkAsync(getParentActivity(), true, (ok, error, info) -> {
            if (getParentActivity() == null) {
                return;
            }
            if (!ok) {
                toast("检查失败：" + (error == null ? "网络不可用" : error));
                return;
            }
            updateItems(true);
            if (info == null || !info.hasUpdate) {
                toast("已是最新版本 " + GeekgramUpdateChecker.getVersionLine());
                return;
            }
            GeekgramUpdateChecker.showAnnouncement(getParentActivity(), info);
        });
    }

    private void toast(CharSequence text) {
        if (getParentActivity() == null) {
            return;
        }
        Toast.makeText(getParentActivity(), text, Toast.LENGTH_SHORT).show();
    }

    private void updateItems(boolean animated) {
        oldItems.clear();
        oldItems.addAll(items);
        items.clear();

        final boolean hasUpdate = GeekgramUpdateChecker.getLastInfo() != null
                && GeekgramUpdateChecker.getLastInfo().hasUpdate;

        items.add(new ItemInner(VIEW_TYPE_HEADER, -1, "关于"));
        items.add(new ItemInner(VIEW_TYPE_TEXT, ID_VERSION, GeekgramUpdateChecker.getVersionLine()));
        items.add(new ItemInner(VIEW_TYPE_TEXT, ID_UPDATE, hasUpdate ? "有新版本可更新" : "已是最新"));
        items.add(new ItemInner(VIEW_TYPE_TEXT, ID_ANNOUNCE, "查看后台发布的公告"));
        items.add(new ItemInner(VIEW_TYPE_SHADOW, -1, "更新走自有云更新服务器，官方 Telegram 更新通道已关闭。"));

        items.add(new ItemInner(VIEW_TYPE_HEADER, -2, "消息与隐私"));
        items.add(new ItemInner(VIEW_TYPE_CHECK, ID_REVOKE, null));
        items.add(new ItemInner(VIEW_TYPE_TEXT, ID_RECORDS,
                GeekgramRevokeCache.count() > 0 ? "共 " + GeekgramRevokeCache.count() + " 条" : "还没有记录"));
        items.add(new ItemInner(VIEW_TYPE_SHADOW, -1, GeekgramRevokeCache.isEnabled()
                ? "已缓存 " + GeekgramRevokeCache.count() + " 条。对方撤回消息时，原文会先存在本机，可以在「撤回记录」里翻看。"
                : "开启后，对方撤回消息时原文会留在本机，撤回的也能在「撤回记录」里翻看。"));

        items.add(new ItemInner(VIEW_TYPE_HEADER, -3, "会员"));
        items.add(new ItemInner(VIEW_TYPE_CHECK, ID_PREMIUM, null));
        items.add(new ItemInner(VIEW_TYPE_SHADOW, -1, "只改本机显示，不改服务器上的真实订阅状态。"));

        items.add(new ItemInner(VIEW_TYPE_HEADER, -4, "网络"));
        final String sel = ClashCoreManager.selectionText();
        items.add(new ItemInner(VIEW_TYPE_TEXT, ID_NODES,
                ClashCoreManager.isRunning()
                        ? (TextUtils.isEmpty(sel) ? "内核运行中 · 自动选择" : "内核运行中 · " + sel)
                        : "自动选择 / 地区分组 / 手动切换"));
        items.add(new ItemInner(VIEW_TYPE_CHECK, ID_HIDE_CORE, null));
        items.add(new ItemInner(VIEW_TYPE_SHADOW, -1, ClashCoreManager.isCorePanelHidden()
                ? "代理页现在不显示内核面板入口。"
                : "代理页里会显示内核面板入口，点一下可以隐藏。"));

        items.add(new ItemInner(VIEW_TYPE_HEADER, -5, "账号"));
        items.add(new ItemInner(VIEW_TYPE_TEXT, ID_CLOUD,
                org.telegram.messenger.GeekgramCloud.isLoggedIn()
                        ? org.telegram.messenger.GeekgramCloud.getEmail()
                        : "邮箱注册登录 · 换机取回"));
        items.add(new ItemInner(VIEW_TYPE_TEXT, ID_EXPORT, "打包成 zip · 换机免验证码登录"));
        items.add(new ItemInner(VIEW_TYPE_SHADOW, -1, "云端备份存在你自己的账号里：换台手机登录同一个邮箱，下载回来就能直接进，不用验证码。"));

        if (adapter == null) {
            return;
        }
        if (animated) {
            adapter.setItems(oldItems, items);
        } else {
            adapter.notifyDataSetChanged();
        }
    }

    private static class ItemInner extends AdapterWithDiffUtils.Item {
        public final CharSequence text;
        public final int id;

        public ItemInner(int viewType, int id, CharSequence text) {
            super(viewType, false);
            this.id = id;
            this.text = text;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            ItemInner item = (ItemInner) o;
            return id == item.id && Objects.equals(text, item.text);
        }
    }

    private class ListAdapter extends AdapterWithDiffUtils {

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final View view;
            if (viewType == VIEW_TYPE_HEADER) {
                view = new HeaderCell(getContext());
            } else if (viewType == VIEW_TYPE_CHECK) {
                view = new TextCheckCell(getContext());
            } else if (viewType == VIEW_TYPE_TEXT) {
                view = new TextSettingsCell(getContext());
            } else {
                view = new TextInfoPrivacyCell(getContext());
            }
            return new RecyclerListView.Holder(view);
        }

        @SuppressLint("SetTextI18n")
        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (position < 0 || position >= items.size()) {
                return;
            }
            final ItemInner item = items.get(position);
            final boolean divider = position + 1 < items.size() && items.get(position + 1).viewType == item.viewType;
            switch (holder.getItemViewType()) {
                case VIEW_TYPE_HEADER:
                    ((HeaderCell) holder.itemView).setText(item.text);
                    break;
                case VIEW_TYPE_SHADOW: {
                    final TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (TextUtils.isEmpty(item.text)) {
                        cell.setFixedSize(12);
                        cell.setText(null);
                    } else {
                        cell.setFixedSize(0);
                        cell.setText(item.text);
                    }
                    break;
                }
                case VIEW_TYPE_CHECK: {
                    final TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (item.id == ID_REVOKE) {
                        cell.setTextAndCheck("防撤回（本地缓存）", GeekgramRevokeCache.isEnabled(), divider);
                    } else if (item.id == ID_PREMIUM) {
                        cell.setTextAndCheck("本地会员（Premium）", UserConfig.isLocalPremiumEnabled(), divider);
                    } else if (item.id == ID_HIDE_CORE) {
                        cell.setTextAndCheck("隐藏内核面板入口", ClashCoreManager.isCorePanelHidden(), divider);
                    }
                    break;
                }
                case VIEW_TYPE_TEXT: {
                    final TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    CharSequence title = "";
                    CharSequence value = "";
                    switch (item.id) {
                        case ID_VERSION:
                            title = "版本";
                            value = item.text;
                            break;
                        case ID_UPDATE:
                            title = "检查更新";
                            value = item.text;
                            break;
                        case ID_ANNOUNCE:
                            title = "公告";
                            value = item.text;
                            break;
                        case ID_RECORDS:
                            title = "撤回记录";
                            value = item.text;
                            break;
                        case ID_NODES:
                            title = "节点选择";
                            value = item.text;
                            break;
                        case ID_EXPORT:
                            title = "导出账号数据";
                            value = item.text;
                            break;
                        case ID_CLOUD:
                            title = "云端备份";
                            value = item.text;
                            break;
                    }
                    cell.setTextAndValue(title, value, divider);
                    break;
                }
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            final int type = holder.getItemViewType();
            if (type == VIEW_TYPE_HEADER || type == VIEW_TYPE_SHADOW) {
                return false;
            }
            if (type == VIEW_TYPE_TEXT) {
                final int position = holder.getAdapterPosition();
                if (position >= 0 && position < items.size()) {
                    return items.get(position).id != ID_VERSION;
                }
            }
            return true;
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
