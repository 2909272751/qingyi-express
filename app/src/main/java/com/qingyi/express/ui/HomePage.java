package com.qingyi.express.ui;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.qingyi.express.MainActivity;
import com.qingyi.express.QingYiApp;
import com.qingyi.express.R;
import com.qingyi.express.core.CainiaoClient;
import com.qingyi.express.core.Model;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;

import java.util.ArrayList;
import java.util.List;

/** 首页：状态概览 + 自动捕获提示 + 在途/待取件/已签收列表。 */
public class HomePage {
    public interface Host {
        void openDetail(String packageId);
        void openAlerts();
        void openSettings();
        void showLoginSheet();
        void openChannels();
        void pasteText();
    }

    private final Activity activity;
    private final Host host;
    private final FrameLayout root;
    private final ScrollView scroll;
    private final LinearLayout content;
    private int filter = 3; // 0 在途 1 待取件 2 已签收 3 全部（默认）
    private final EditText search;

    public HomePage(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        root = new FrameLayout(activity);
        LinearLayout col = Ui.column(activity);
        col.setBackgroundColor(Ui.bg());
        col.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶栏
        LinearLayout top = Ui.row(activity);
        top.setPadding(Ui.dpi(activity, 18), Ui.dpi(activity, 14), Ui.dpi(activity, 14), Ui.dpi(activity, 6));
        android.widget.ImageView logo = new android.widget.ImageView(activity);
        logo.setImageResource(R.drawable.ic_logo);
        LinearLayout.LayoutParams llp = Ui.lp(Ui.dpi(activity, 38), Ui.dpi(activity, 38));
        llp.rightMargin = Ui.dpi(activity, 10);
        top.addView(logo, llp);
        LinearLayout brandCol = Ui.column(activity);
        TextView brand = Ui.text(activity, "轻驿", 21, Ui.ink(), true);
        TextView sub = Ui.text(activity, "快递聚合 · 自动识别", 11.5f, Ui.ink3(), false);
        brandCol.addView(brand);
        brandCol.addView(sub);
        top.addView(brandCol, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(iconButton(R.drawable.ic_bell, "提醒", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openAlerts();
            }
        }));
        top.addView(iconButton(R.drawable.ic_settings, "设置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openSettings();
            }
        }));
        col.addView(top);

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(activity);
        content.setPadding(Ui.dpi(activity, 14), 0, Ui.dpi(activity, 14), Ui.dpi(activity, 24));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(scroll, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // 底部快捷输入条
        LinearLayout bottom = Ui.row(activity);
        bottom.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 8), Ui.dpi(activity, 14), Ui.dpi(activity, 12));
        bottom.setBackgroundColor(Ui.surface());
        search = new EditText(activity);
        search.setHint("输入或粘贴单号 / 短信文本");
        search.setHintTextColor(Ui.ink3());
        search.setTextColor(Ui.ink());
        search.setTextSize(13.5f);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(Ui.stroke(Ui.surface2(), Ui.line(), 1, Ui.dp(activity, 12)));
        search.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 9), Ui.dpi(activity, 12), Ui.dpi(activity, 9));
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                submitManual();
                return true;
            }
        });
        bottom.addView(search, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView paste = Ui.text(activity, "粘贴", 12.5f, Ui.jade(), true);
        paste.setGravity(Gravity.CENTER);
        paste.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 8));
        paste.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 12)));
        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pasteFromClipboard();
            }
        });
        bottom.addView(paste);
        TextView go = Ui.text(activity, "查询", 12.5f, 0xFFFFFFFF, true);
        go.setGravity(Gravity.CENTER);
        go.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 8), Ui.dpi(activity, 12), Ui.dpi(activity, 8));
        go.setBackground(Ui.rippleRound(Ui.jade(), Ui.dp(activity, 12)));
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submitManual();
            }
        });
        bottom.addView(go);
        col.addView(bottom);

        root.addView(col);
        rebuild();
    }

    public View getView() {
        return root;
    }

    public void setFilter(int f) {
        filter = f;
        rebuild();
    }

    public void refresh() {
        rebuild();
    }

    private View iconButton(int res, String label, View.OnClickListener l) {
        FrameLayout box = new FrameLayout(activity);
        box.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8));
        box.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        box.addView(Icons.view(activity, res, Ui.ink2(), 21));
        box.setOnClickListener(l);
        box.setContentDescription(label);
        return box;
    }

    private void pasteFromClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            CharSequence t = cm == null ? null : cm.getText();
            if (t != null && t.length() > 0) {
                search.setText(t.toString());
                search.setSelection(search.getText().length());
            }
        } catch (Throwable ignored) {
        }
    }

    private void submitManual() {
        String text = search.getText().toString().trim();
        if (text.isEmpty()) return;
        final QingYiApp app = QingYiApp.get();
        search.setText("");
        Toast.makeText(activity, "正在识别…", Toast.LENGTH_SHORT).show();
        app.addFromText(text, "", new QingYiApp.Callback<List<PackageItem>>() {
            @Override
            public void onDone(List<PackageItem> result, String error) {
                if (result != null && !result.isEmpty()) {
                    Toast.makeText(activity, "已添加 " + result.size() + " 件包裹", Toast.LENGTH_SHORT).show();
                    host.openDetail(result.get(0).id);
                } else {
                    Toast.makeText(activity, error == null ? "查询失败" : error, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    /** 供「渠道页 → 粘贴抖音物流文本」调用：读取剪贴板文本并识别入库 */
    public void pasteAndIdentify() {
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            CharSequence t = cm == null ? null : cm.getText();
            if (t != null && t.length() > 0) {
                search.setText(t.toString());
                search.setSelection(search.getText().length());
                submitManual();
            } else {
                Toast.makeText(activity, "剪贴板是空的，请先在抖音订单页复制物流信息", Toast.LENGTH_LONG).show();
            }
        } catch (Throwable e) {
            Toast.makeText(activity, "无法读取剪贴板，请在首页输入框粘贴物流文本", Toast.LENGTH_LONG).show();
        }
    }

    private void rebuild() {
        QingYiApp app = QingYiApp.get();
        Config cfg = app.store.getConfig();
        List<PackageItem> all = app.store.visiblePackages();
        content.removeAllViews();

        // ---- 自动捕获状态卡 ----
        content.addView(buildCaptureCard(app, cfg));

        // ---- 同步按钮行 ----
        LinearLayout syncRow = Ui.row(activity);
        syncRow.setPadding(0, Ui.dpi(activity, 10), 0, Ui.dpi(activity, 4));
        final boolean syncing = app.isSyncing();
        String syncText = syncing ? "正在同步…" : (app.lastSyncAt() == 0 ? "同步菜鸟账号" : "同步菜鸟 · " + relativeShort(app.lastSyncAt()));
        if (!app.lastSyncMessage().isEmpty() && !syncing) syncText = "再次同步";
        TextView syncBtn = Ui.text(activity, syncing ? "正在同步…" : (app.lastSyncExpired() ? "登录已过期 · 重新登录" : syncText), 12.5f, Ui.jade(), true);
        syncBtn.setGravity(Gravity.CENTER);
        syncBtn.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 8), Ui.dpi(activity, 12), Ui.dpi(activity, 8));
        syncBtn.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 12)));
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (QingYiApp.get().lastSyncExpired() || QingYiApp.get().store.getConfig().cainiaoCookie.isEmpty()) {
                    host.showLoginSheet();
                    return;
                }
                Toast.makeText(activity, "开始同步…", Toast.LENGTH_SHORT).show();
                QingYiApp.get().syncAll(new QingYiApp.Callback<String>() {
                    @Override
                    public void onDone(String result, String error) {
                        Toast.makeText(activity, result == null ? (error == null ? "同步完成" : error) : result, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
        syncRow.addView(syncBtn);
        TextView more = Ui.text(activity, "更多渠道", 12.5f, Ui.ink2(), true);
        more.setGravity(Gravity.CENTER);
        more.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 8));
        more.setBackground(Ui.rippleRound(Ui.surface(), Ui.dp(activity, 12)));
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openChannels();
            }
        });
        LinearLayout.LayoutParams mlp = Ui.wrapWrap();
        mlp.leftMargin = Ui.dpi(activity, 6);
        syncRow.addView(more, mlp);
        if (!app.lastSyncMessage().isEmpty() && !syncing) {
            TextView msg = Ui.text(activity, app.lastSyncMessage(), 11.5f, app.lastSyncOk() ? Ui.ink3() : Ui.seal(), false);
            msg.setPadding(Ui.dpi(activity, 10), 0, 0, 0);
            msg.setMaxLines(1);
            msg.setEllipsize(android.text.TextUtils.TruncateAt.END);
            syncRow.addView(msg, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        } else {
            syncRow.addView(new View(activity), Ui.lp(0, 1, 1));
        }
        content.addView(syncRow);

        // ---- 统计 ----
        int pickup = 0, transit = 0, delivered = 0, exception = 0;
        for (PackageItem p : all) {
            if (p.status == Status.PICKUP) pickup++;
            else if (p.status == Status.DELIVERED) delivered++;
            else if (p.status == Status.EXCEPTION || p.status == Status.RETURNED) exception++;
            else if (p.status != Status.UNKNOWN) transit++;
        }
        LinearLayout stats = Ui.row(activity);
        stats.setPadding(0, Ui.dpi(activity, 8), 0, Ui.dpi(activity, 4));
        stats.addView(statCard("待取件", pickup, pickup > 0 ? Ui.seal() : Ui.ink(), 1), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        stats.addView(statCard("在途", transit, Ui.ink(), 0), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        stats.addView(statCard("已签收", delivered, Ui.ink(), 2), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        stats.addView(statCard("异常", exception, exception > 0 ? Ui.seal() : Ui.ink(), 3), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(stats);

        // ---- 待取件分组（按驿站汇总）：全部/在途/待取件视图下都置顶展示 ----
        List<PackageItem> pickups = new ArrayList<>();
        for (PackageItem p : all) if (p.status == Status.PICKUP && !p.archived) pickups.add(p);
        boolean showPickupGroup = pickup > 0 && (filter == 3 || filter == 0 || filter == 1);
        if (showPickupGroup) {
            content.addView(sectionTitle("待取件 " + pickups.size() + " 件 · 按驿站汇总"));
            content.addView(buildPickupGroup(pickups));
        }

        // ---- 在途 / 已签收 / 异常 / 全部 ----
        List<PackageItem> list = new ArrayList<>();
        for (PackageItem p : all) {
            if (p.archived) continue;
            if (filter == 1) continue; // 待取件已在上方按驿站分组展示
            if (filter == 2 && p.status != Status.DELIVERED) continue;
            if (filter == 0 && (p.status == Status.DELIVERED || p.status == Status.RETURNED || p.status == Status.PICKUP)) continue;
            if (filter == 3 && p.status == Status.PICKUP) continue; // 全部视图下待取件已在上方分组
            list.add(p);
        }
        sortPackages(list);
        String title;
        if (filter == 0) title = "在途与派送 " + list.size() + " 件";
        else if (filter == 1) title = showPickupGroup ? "" : "待取件 " + list.size() + " 件";
        else if (filter == 2) title = "已签收 " + list.size() + " 件";
        else title = list.isEmpty() ? "" : "其它包裹 " + list.size() + " 件";
        if (!title.isEmpty()) content.addView(sectionTitle(title));

        if (list.isEmpty() && !showPickupGroup) {
            content.addView(emptyView(all.isEmpty()));
        } else {
            for (PackageItem p : list) content.addView(packageRow(p));
        }
    }

    private View buildCaptureCard(QingYiApp app, Config cfg) {
        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        card.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 12), Ui.dpi(activity, 14), Ui.dpi(activity, 12));

        boolean notifOn = MainActivity.isNotificationListenerEnabled(activity);
        boolean loggedIn = !cfg.cainiaoCookie.isEmpty();
        boolean smsPerm = MainActivity.hasSmsPermission(activity);
        int ready = (notifOn ? 1 : 0) + (loggedIn ? 1 : 0);
        LinearLayout head = Ui.row(activity);
        head.addView(Icons.view(activity, R.drawable.ic_qr, Ui.jade(), 16));
        TextView t = Ui.text(activity, ready == 2 ? "自动识别已开启" : (ready == 1 ? "自动识别已开启 1/2" : "开启自动识别，无需输入单号"), 13.5f, Ui.ink(), true);
        t.setPadding(Ui.dpi(activity, 6), 0, 0, 0);
        head.addView(t, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (ready < 2) {
            TextView act = Ui.text(activity, "去开启", 12.5f, Ui.jade(), true);
            act.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 5), Ui.dpi(activity, 8), Ui.dpi(activity, 5));
            act.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 10)));
            act.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!loggedIn) host.showLoginSheet();
                    else MainActivity.openNotificationAccess(activity);
                }
            });
            head.addView(act);
        }
        card.addView(head);

        LinearLayout steps = Ui.row(activity);
        steps.setPadding(0, Ui.dpi(activity, 10), 0, 0);
        steps.addView(stepChip("① 登录菜鸟/淘宝", loggedIn, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.showLoginSheet();
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        steps.addView(stepChip("② 通知使用权", notifOn, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MainActivity.openNotificationAccess(activity);
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        steps.addView(stepChip("③ 短信权限", smsPerm, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MainActivity.hasSmsPermission(activity)) MainActivity.openAppSettings(activity);
                else MainActivity.requestSmsPermission(activity);
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(steps);

        TextView hint = Ui.text(activity, loggedIn
                ? "菜鸟账号会按手机号自动拉取名下全部包裹与取件码；淘宝/京东/拼多多/抖音等通知与快递短信也会自动识别入库。"
                : "登录淘宝/菜鸟账号后，自动按手机号同步名下全部包裹和取件码；再开启通知使用权与短信权限，购物 App 的物流通知会自动入库。", 11.5f, Ui.ink2(), false);
        hint.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        card.addView(hint);
        return card;
    }

    private View stepChip(String label, boolean done, View.OnClickListener l) {
        LinearLayout chip = Ui.row(activity);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Ui.dpi(activity, 6), Ui.dpi(activity, 7), Ui.dpi(activity, 6), Ui.dpi(activity, 7));
        chip.setBackground(Ui.rippleRound(done ? Ui.jadeSoft() : Ui.surface2(), Ui.dp(activity, 10)));
        TextView tv = Ui.text(activity, (done ? "✓ " : "") + label, 11.5f, done ? Ui.jade() : Ui.ink2(), done);
        chip.addView(tv);
        chip.setOnClickListener(l);
        return chip;
    }

    private View statCard(String label, int value, int color, final int f) {
        LinearLayout card = Ui.column(activity);
        card.setGravity(Gravity.CENTER);
        card.setPadding(Ui.dpi(activity, 4), Ui.dpi(activity, 10), Ui.dpi(activity, 4), Ui.dpi(activity, 10));
        card.setBackground(Ui.rippleRound(filter == f ? Ui.jadeSoft() : Ui.surface(), Ui.dp(activity, 14)));
        TextView num = Ui.text(activity, String.valueOf(value), 20, color, true);
        TextView lab = Ui.text(activity, label, 11.5f, Ui.ink2(), false);
        lab.setPadding(0, Ui.dpi(activity, 2), 0, 0);
        card.addView(num);
        card.addView(lab);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 再次点击同一统计卡片返回"全部"
                setFilter(f == filter ? 3 : f);
            }
        });
        return card;
    }

    private View sectionTitle(String title) {
        TextView tv = Ui.text(activity, title, 13, Ui.ink2(), true);
        tv.setPadding(Ui.dpi(activity, 4), Ui.dpi(activity, 14), 0, Ui.dpi(activity, 6));
        return tv;
    }

    private View buildPickupGroup(List<PackageItem> pickups) {
        LinearLayout box = Ui.column(activity);
        box.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        box.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 12), Ui.dpi(activity, 14), Ui.dpi(activity, 12));
        // 按驿站分组
        java.util.LinkedHashMap<String, List<PackageItem>> groups = new java.util.LinkedHashMap<>();
        List<PackageItem> noStation = new ArrayList<>();
        for (PackageItem p : pickups) {
            if (p.stationName != null && !p.stationName.isEmpty()) {
                List<PackageItem> g = groups.get(p.stationName);
                if (g == null) {
                    g = new ArrayList<>();
                    groups.put(p.stationName, g);
                }
                g.add(p);
            } else noStation.add(p);
        }
        int codeCount = 0;
        for (PackageItem p : pickups) if (!p.pickupCode.isEmpty()) codeCount++;
        TextView summary = Ui.text(activity, pickups.size() + " 件待取 · " + groups.size() + " 个驿站 · " + codeCount + " 个取件码", 12, Ui.seal(), true);
        box.addView(summary);
        for (java.util.Map.Entry<String, List<PackageItem>> e : groups.entrySet()) {
            List<PackageItem> g = e.getValue();
            String tel = "", hours = "";
            for (PackageItem p : g) {
                if (tel.isEmpty()) tel = p.stationPhone;
                if (hours.isEmpty()) hours = p.stationHours;
            }
            LinearLayout gh = Ui.row(activity);
            gh.setPadding(0, Ui.dpi(activity, 10), 0, Ui.dpi(activity, 2));
            TextView sn = Ui.text(activity, "▍" + e.getKey(), 13.5f, Ui.ink(), true);
            sn.setMaxLines(1);
            sn.setEllipsize(android.text.TextUtils.TruncateAt.END);
            gh.addView(sn, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (!tel.isEmpty()) {
                TextView call = Ui.text(activity, "☎ " + tel, 12, Ui.jade(), true);
                call.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 4), Ui.dpi(activity, 8), Ui.dpi(activity, 4));
                call.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 10)));
                final String phone = tel;
                call.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dial(phone);
                    }
                });
                gh.addView(call);
            }
            box.addView(gh);
            if (!hours.isEmpty()) {
                TextView h = Ui.text(activity, "营业时间 " + hours, 11.5f, Ui.ink3(), false);
                h.setPadding(Ui.dpi(activity, 4), 0, 0, Ui.dpi(activity, 4));
                box.addView(h);
            }
            for (PackageItem p : g) box.addView(pickupRow(p));
        }
        if (!noStation.isEmpty()) {
            for (PackageItem p : noStation) box.addView(pickupRow(p));
        }
        return box;
    }

    private View pickupRow(final PackageItem p) {
        LinearLayout row = Ui.row(activity);
        row.setPadding(Ui.dpi(activity, 6), Ui.dpi(activity, 8), Ui.dpi(activity, 6), Ui.dpi(activity, 8));
        row.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 10)));
        if (p.imageUrl != null && !p.imageUrl.isEmpty()) {
            FrameLayout tb = new FrameLayout(activity);
            int col = 0xFF0E5E4A;
            Model.Carrier cc = com.qingyi.express.core.Carriers.byCode(p.carrierCode);
            if (cc != null) col = cc.color;
            TextView ph = Ui.text(activity, firstChar(p.carrierName), 12, 0xFFFFFFFF, true);
            ph.setGravity(Gravity.CENTER);
            ph.setBackground(Ui.round(col, Ui.dp(activity, 8)));
            tb.addView(ph, new FrameLayout.LayoutParams(Ui.dpi(activity, 30), Ui.dpi(activity, 30)));
            ImageView im = new ImageView(activity);
            im.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Thumbs.round(im, 8);
            tb.addView(im, new FrameLayout.LayoutParams(Ui.dpi(activity, 30), Ui.dpi(activity, 30)));
            Thumbs.bind(im, ph, p.imageUrl);
            LinearLayout.LayoutParams tlp = Ui.lp(Ui.dpi(activity, 30), Ui.dpi(activity, 30));
            tlp.rightMargin = Ui.dpi(activity, 8);
            row.addView(tb, tlp);
        }
        TextView code = Ui.mono(activity, p.pickupCode.isEmpty() ? "无码" : p.pickupCode, 16, p.pickupCode.isEmpty() ? Ui.ink3() : Ui.seal(), true);
        code.setMinWidth(Ui.dpi(activity, 86));
        row.addView(code);
        LinearLayout mid = Ui.column(activity);
        mid.setPadding(Ui.dpi(activity, 8), 0, Ui.dpi(activity, 6), 0);
        String line1 = p.carrierName + " " + p.trackingNumber;
        TextView t1 = Ui.text(activity, line1, 12.5f, Ui.ink(), true);
        t1.setMaxLines(1);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        mid.addView(t1);
        String line2 = p.pickupCodeState != null && p.pickupCodeState.equals("needSms") ? "驿站需短信验证，在菜鸟 App 内验证一次"
                : (p.pickupCodeState != null && p.pickupCodeState.equals("openBox") ? "柜机/门禁站，到站扫码或凭身份码" : (p.title.isEmpty() ? (p.latestEvent() != null ? p.latestEvent().context : "") : p.title));
        if (!line2.isEmpty()) {
            TextView t2 = Ui.text(activity, line2, 11.5f, Ui.ink2(), false);
            t2.setMaxLines(1);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mid.addView(t2);
        }
        row.addView(mid, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openDetail(p.id);
            }
        });
        return row;
    }

    private View packageRow(final PackageItem p) {
        LinearLayout row = Ui.row(activity);
        row.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 10), Ui.dpi(activity, 10), Ui.dpi(activity, 10));
        row.setBackground(Ui.rippleRound(Ui.surface(), Ui.dp(activity, 16)));
        row.setLayoutParams(Ui.matchWrap());
        Ui.margins(row, 0, 0, 0, Ui.dpi(activity, 8));
        // 商品缩略图（有图显示图，无图/加载失败显示承运商首字标）
        int color = 0xFF0E5E4A;
        Model.Carrier c = com.qingyi.express.core.Carriers.byCode(p.carrierCode);
        if (c != null) color = c.color;
        FrameLayout thumbBox = new FrameLayout(activity);
        TextView mark = Ui.text(activity, firstChar(p.carrierName), 16, 0xFFFFFFFF, true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(Ui.round(color, Ui.dp(activity, 12)));
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(Ui.dpi(activity, 44), Ui.dpi(activity, 44));
        thumbBox.addView(mark, mlp);
        ImageView thumb = new ImageView(activity);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Thumbs.round(thumb, 12);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(Ui.dpi(activity, 44), Ui.dpi(activity, 44));
        thumbBox.addView(thumb, tlp);
        Thumbs.bind(thumb, mark, p.imageUrl);
        row.addView(thumbBox, Ui.lp(Ui.dpi(activity, 44), Ui.dpi(activity, 44)));
        LinearLayout mid = Ui.column(activity);
        mid.setPadding(Ui.dpi(activity, 12), 0, Ui.dpi(activity, 8), 0);
        LinearLayout l1 = Ui.row(activity);
        TextView carrier = Ui.text(activity, p.carrierName, 14, Ui.ink(), true);
        l1.addView(carrier);
        TextView badge = statusBadge(p.status);
        badge.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 2), Ui.dpi(activity, 8), Ui.dpi(activity, 2));
        LinearLayout.LayoutParams blp = Ui.wrapWrap();
        blp.leftMargin = Ui.dpi(activity, 6);
        l1.addView(badge, blp);
        if (p.starred) {
            TextView star = Ui.text(activity, " ★", 12, Ui.seal(), true);
            l1.addView(star);
        }
        mid.addView(l1);
        String title = p.title.isEmpty() ? "" : p.title;
        if (!title.isEmpty()) {
            TextView tt = Ui.text(activity, title, 12, Ui.ink2(), false);
            tt.setMaxLines(1);
            tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tt.setPadding(0, Ui.dpi(activity, 2), 0, 0);
            mid.addView(tt);
        }
        String ctx = p.latestEvent() != null ? p.latestEvent().context : (p.lastError.isEmpty() ? "暂无物流信息" : p.lastError);
        TextView ct = Ui.text(activity, ctx, 12, p.latestEvent() != null ? Ui.ink2() : Ui.ink3(), false);
        ct.setMaxLines(1);
        ct.setEllipsize(android.text.TextUtils.TruncateAt.END);
        ct.setPadding(0, Ui.dpi(activity, 2), 0, 0);
        mid.addView(ct);
        LinearLayout l3 = Ui.row(activity);
        l3.setPadding(0, Ui.dpi(activity, 3), 0, 0);
        TextView tn = Ui.mono(activity, p.trackingNumber, 11.5f, Ui.ink3(), false);
        l3.addView(tn, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (p.demo) {
            TextView demo = Ui.text(activity, "演示", 10.5f, Ui.seal(), true);
            demo.setBackground(Ui.round(Ui.sealSoft(), Ui.dp(activity, 6)));
            demo.setPadding(Ui.dpi(activity, 5), 1, Ui.dpi(activity, 5), 1);
            l3.addView(demo);
        } else if (p.fromCainiao) {
            String chLabel = "cainiao".equals(p.channel) || p.channel == null || p.channel.isEmpty() ? "菜鸟" : p.sourceLabel;
            TextView cn = Ui.text(activity, chLabel, 10.5f, Ui.jade(), true);
            cn.setBackground(Ui.round(Ui.jadeSoft(), Ui.dp(activity, 6)));
            cn.setPadding(Ui.dpi(activity, 5), 1, Ui.dpi(activity, 5), 1);
            l3.addView(cn);
        }
        mid.addView(l3);
        row.addView(mid, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(Icons.view(activity, R.drawable.ic_chevron_right, Ui.ink3(), 18));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openDetail(p.id);
            }
        });
        return row;
    }

    private View emptyView(boolean noPackages) {
        LinearLayout box = Ui.column(activity);
        box.setGravity(Gravity.CENTER);
        box.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 34), Ui.dpi(activity, 20), Ui.dpi(activity, 34));
        LinearLayout iconBox = new LinearLayout(activity);
        iconBox.setGravity(Gravity.CENTER);
        iconBox.setBackground(Ui.round(Ui.jadeSoft(), Ui.dp(activity, 16)));
        iconBox.addView(Icons.view(activity, R.drawable.ic_package, Ui.jade(), 26));
        box.addView(iconBox, Ui.lp(Ui.dpi(activity, 56), Ui.dpi(activity, 56)));
        TextView t = Ui.text(activity, noPackages ? "还没有包裹" : "这个分类下没有包裹", 15, Ui.ink(), true);
        t.setPadding(0, Ui.dpi(activity, 14), 0, 0);
        box.addView(t);
        TextView h = Ui.text(activity, noPackages ? "登录菜鸟/淘宝账号后会自动同步名下全部包裹；也可以开启通知使用权与短信权限，让购物 App 的物流通知自动入库。" : "切换上方分类查看其它包裹。", 12.5f, Ui.ink2(), false);
        h.setGravity(Gravity.CENTER);
        h.setPadding(0, Ui.dpi(activity, 6), 0, 0);
        box.addView(h);
        if (noPackages) {
            TextView login = Ui.text(activity, "登录菜鸟账号", 13, 0xFFFFFFFF, true);
            login.setGravity(Gravity.CENTER);
            login.setPadding(Ui.dpi(activity, 18), Ui.dpi(activity, 10), Ui.dpi(activity, 18), Ui.dpi(activity, 10));
            login.setBackground(Ui.rippleRound(Ui.jade(), Ui.dp(activity, 12)));
            login.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.showLoginSheet();
                }
            });
            LinearLayout.LayoutParams lp = Ui.wrapWrap();
            lp.topMargin = Ui.dpi(activity, 14);
            box.addView(login, lp);
        }
        return box;
    }

    private TextView statusBadge(Status s) {
        int[] sc = Ui.statusColors(s);
        TextView tv = Ui.text(activity, s.label, 10.5f, sc[0], true);
        tv.setBackground(Ui.stroke(sc[1], sc[2], 1, Ui.dp(activity, 20)));
        return tv;
    }

    private static String firstChar(String name) {
        if (name == null || name.isEmpty()) return "?";
        String n = name.replace("速运", "").replace("速递", "").replace("快递", "").replace("物流", "").replace("快运", "").replace("国际", "").replace("包裹", "");
        return n.isEmpty() ? name.substring(0, 1) : n.substring(0, 1);
    }

    private void sortPackages(List<PackageItem> list) {
        java.util.Collections.sort(list, new java.util.Comparator<PackageItem>() {
            @Override
            public int compare(PackageItem a, PackageItem b) {
                if (a.starred != b.starred) return a.starred ? -1 : 1;
                return (b.updatedAt == null ? "" : b.updatedAt).compareTo(a.updatedAt == null ? "" : a.updatedAt);
            }
        });
    }

    private String relativeShort(long ts) {
        long diff = System.currentTimeMillis() - ts;
        if (diff < 60_000) return "刚刚";
        if (diff < 3600_000) return (diff / 60_000) + " 分钟前";
        if (diff < 86400_000) return (diff / 3600_000) + " 小时前";
        return (diff / 86400_000) + " 天前";
    }

    private void dial(String phone) {
        try {
            Intent i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone));
            activity.startActivity(i);
        } catch (Throwable ignored) {
        }
    }
}
