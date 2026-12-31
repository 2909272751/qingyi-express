package com.qingyi.express.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.animation.LinearInterpolator;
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
    }

    private final Activity activity;
    private final Host host;
    private final FrameLayout root;
    private final ScrollView scroll;
    private final LinearLayout content;
    private int filter = 3; // 0 在途 1 待取件 2 已签收 3 全部（默认）
    private final EditText search;
    private TextView subView;
    private android.widget.ImageView syncIconView;
    private ObjectAnimator syncAnim;
    private float pullDownY = -1f;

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
        subView = Ui.text(activity, "快递聚合 · 自动识别", 11.5f, Ui.ink3(), false);
        brandCol.addView(brand);
        brandCol.addView(subView);
        top.addView(brandCol, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        // 刷新按钮：同步中转圈，平时点击立即同步
        FrameLayout refreshBox = new FrameLayout(activity);
        refreshBox.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8));
        refreshBox.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        syncIconView = new android.widget.ImageView(activity);
        syncIconView.setImageResource(R.drawable.ic_refresh);
        refreshBox.addView(syncIconView, new FrameLayout.LayoutParams(Ui.dpi(activity, 21), Ui.dpi(activity, 21)));
        refreshBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerSync();
            }
        });
        refreshBox.setContentDescription("刷新同步");
        top.addView(refreshBox);
        top.addView(iconButton(R.drawable.ic_truck, "渠道", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openChannels();
            }
        }));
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
        // 下拉刷新：在顶部继续下拉超过阈值即触发一次同步
        scroll.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    pullDownY = ev.getY();
                } else if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                    if (pullDownY >= 0 && scroll.getScrollY() == 0) {
                        float dy = ev.getY() - pullDownY;
                        if (dy > Ui.dpi(activity, 90)) {
                            pullDownY = -1f;
                            if (!QingYiApp.get().isSyncing()) {
                                Toast.makeText(activity, "正在同步…", Toast.LENGTH_SHORT).show();
                                triggerSync();
                            }
                        }
                    }
                } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                    pullDownY = -1f;
                }
                return false;
            }
        });
        content = Ui.column(activity);
        content.setPadding(Ui.dpi(activity, 14), 0, Ui.dpi(activity, 14), Ui.dpi(activity, 24));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(scroll, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // 底部快捷输入条
        LinearLayout bottom = Ui.row(activity);
        bottom.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 8), Ui.dpi(activity, 14), Ui.dpi(activity, 12));
        bottom.setBackgroundColor(Ui.surface());
        search = new EditText(activity);
        search.setHint("搜索单号 / 商品 / 驿站，或粘贴文本查询");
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
                String t = search.getText().toString().trim();
                // 有内容且看起来像单号/短信文本 → 查询添加；否则仅做列表筛选
                if (t.length() >= 6 && (com.qingyi.express.core.StatusMapper.isValidTrackingNumber(com.qingyi.express.core.StatusMapper.cleanTrackingNumber(t)) || com.qingyi.express.core.TextParser.looksLikeLogistics(t))) {
                    submitManual();
                } else {
                    query = t;
                    rebuild();
                }
                return true;
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String t = s == null ? "" : s.toString().trim();
                if (!t.equals(query)) {
                    query = t;
                    rebuild();
                }
            }
        });
        bottom.addView(search, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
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
        // 悬浮 "+" 按钮：打开补录面板（粘贴单号 / 粘贴短信文本 / 从剪贴板识别）
        FrameLayout addBox = new FrameLayout(activity);
        addBox.setBackground(Ui.rippleRound(Ui.jade(), Ui.dp(activity, 28)));
        addBox.setElevation(Ui.dp(activity, 4));
        addBox.addView(Icons.view(activity, R.drawable.ic_plus, 0xFFFFFFFF, 24), new FrameLayout.LayoutParams(Ui.dpi(activity, 24), Ui.dpi(activity, 24), Gravity.CENTER));
        FrameLayout.LayoutParams addLp = new FrameLayout.LayoutParams(Ui.dpi(activity, 52), Ui.dpi(activity, 52));
        addLp.gravity = Gravity.BOTTOM | Gravity.END;
        addLp.rightMargin = Ui.dpi(activity, 18);
        addLp.bottomMargin = Ui.dpi(activity, 72);
        addBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddPanel();
            }
        });
        addBox.setContentDescription("添加包裹");
        root.addView(addBox, addLp);
        rebuild();
    }

    /** 自动识别捕获记录：看看通知/短信里都抓到了什么 */
    private void showCaptureLog() {
        java.util.List<com.qingyi.express.core.Store.CaptureRecord> log = QingYiApp.get().store.captureLog();
        if (log.isEmpty()) {
            Toast.makeText(activity, "还没有捕获记录", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        int n = Math.min(log.size(), 20);
        for (int i = 0; i < n; i++) {
            com.qingyi.express.core.Store.CaptureRecord c = log.get(i);
            sb.append(c.time).append("  [").append(c.source).append("]\n").append(c.summary).append("\n\n");
        }
        new AlertDialog.Builder(activity)
                .setTitle("自动识别记录（最近 " + n + " 条）")
                .setMessage(sb.toString().trim())
                .setPositiveButton("知道了", null)
                .show();
    }

    /** 触发同步：菜鸟未登录或已过期时引导登录，否则后台并发同步 */
    private void triggerSync() {
        QingYiApp app = QingYiApp.get();
        if (app.isSyncing()) return;
        Config cfg = app.store.getConfig();
        if (app.lastSyncExpired() || (cfg.cainiaoCookie.isEmpty() && cfg.fengchaoToken.isEmpty() && (cfg.pddCookie == null || cfg.pddCookie.isEmpty()))) {
            host.showLoginSheet();
            return;
        }
        app.syncAll(null);
    }

    /** 补录面板：粘贴单号 / 粘贴短信文本 / 从剪贴板识别 */
    private void showAddPanel() {
        LinearLayout box = Ui.column(activity);
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 10), Ui.dpi(activity, 20), 0);
        final EditText input = new EditText(activity);
        input.setHint("粘贴快递单号或整段短信文本");
        input.setHintTextColor(0xFF7C8A82);
        input.setTextColor(0xFF16211C);
        input.setTextSize(13.5f);
        input.setMinLines(2);
        input.setBackground(Ui.stroke(0xFFFFFFFF, 0xFFDDE2DA, 1, Ui.dp(activity, 10)));
        input.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        box.addView(input, Ui.matchWrap());
        final TextView tip = Ui.text(activity, "支持单个单号，也支持整段物流短信（自动提取单号/取件码/驿站）", 11.5f, Ui.ink3(), false);
        tip.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        box.addView(tip);
        final AlertDialog[] holder = new AlertDialog[1];
        holder[0] = new AlertDialog.Builder(activity)
                .setTitle("添加包裹")
                .setView(box)
                .setPositiveButton("识别并添加", null)
                .setNeutralButton("从剪贴板粘贴", null)
                .setNegativeButton("取消", null)
                .create();
        holder[0].show();
        holder[0].getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    CharSequence t = cm == null ? null : cm.getText();
                    if (t != null && t.length() > 0) {
                        input.setText(t.toString());
                        input.setSelection(input.getText().length());
                    } else {
                        tip.setText("剪贴板是空的，请先复制快递单号或短信");
                        tip.setTextColor(Ui.seal());
                    }
                } catch (Throwable e) {
                    tip.setText("无法读取剪贴板，请手动输入");
                    tip.setTextColor(Ui.seal());
                }
            }
        });
        holder[0].getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = input.getText().toString().trim();
                if (text.isEmpty()) {
                    tip.setText("请输入或粘贴内容");
                    tip.setTextColor(Ui.seal());
                    return;
                }
                holder[0].dismiss();
                submitText(text);
            }
        });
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
        search.setText("");
        submitText(text);
    }

    private void submitText(String text) {
        final QingYiApp app = QingYiApp.get();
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

    private String query = ""; // 搜索框输入的筛选关键字（空 = 不筛选）

    private void rebuild() {
        QingYiApp app = QingYiApp.get();
        Config cfg = app.store.getConfig();
        List<PackageItem> all = app.store.visiblePackages();
        final int keepY = scroll.getScrollY();
        content.removeAllViews();
        final boolean syncing = app.isSyncing();

        // ---- 顶部副标题：同步状态一目了然 ----
        if (syncing) {
            subView.setText("正在同步…");
        } else if (app.lastSyncAt() > 0) {
            String s = "更新于 " + relativeShort(app.lastSyncAt());
            if (!app.lastSyncOk() && !app.lastSyncMessage().isEmpty()) s = "同步失败 · 点右上角重试";
            subView.setText(s);
        } else {
            subView.setText("快递聚合 · 自动识别");
        }
        subView.setTextColor(syncing ? Ui.jade() : (!app.lastSyncOk() && app.lastSyncAt() > 0 ? Ui.seal() : Ui.ink3()));
        startSyncAnim(syncing);

        // ---- 配置引导：只在有未完成项时显示一行，全部完成后自动收起 ----
        View setup = buildCaptureCard(app, cfg);
        if (setup != null) content.addView(setup);

        // 搜索筛选：按单号 / 商品名 / 驿站 / 快递公司过滤（输入框有内容时生效）
        final int totalBeforeFilter = all.size();
        String q = query == null ? "" : query.trim().toLowerCase();
        if (!q.isEmpty()) {
            List<PackageItem> filtered = new ArrayList<>();
            for (PackageItem p : all) {
                if ((p.trackingNumber != null && p.trackingNumber.toLowerCase().contains(q))
                        || (p.title != null && p.title.toLowerCase().contains(q))
                        || (p.stationName != null && p.stationName.toLowerCase().contains(q))
                        || (p.carrierName != null && p.carrierName.toLowerCase().contains(q))
                        || (p.remark != null && p.remark.toLowerCase().contains(q))
                        || (p.pickupCode != null && p.pickupCode.toLowerCase().contains(q))) {
                    filtered.add(p);
                }
            }
            all = filtered;
        }

        // ---- 打开软件触发的首次同步：先显示占位，避免先展示旧缓存再突然变化 ----
        if (app.isOpeningSync()) {
            LinearLayout loading = Ui.column(activity);
            loading.setGravity(Gravity.CENTER);
            loading.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
            loading.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 36), Ui.dpi(activity, 20), Ui.dpi(activity, 36));
            Ui.margins(loading, 0, Ui.dpi(activity, 10), 0, 0);
            loading.addView(Icons.view(activity, R.drawable.ic_refresh, Ui.jade(), 26));
            TextView lt = Ui.text(activity, "正在同步最新物流…", 13.5f, Ui.ink(), true);
            lt.setPadding(0, Ui.dpi(activity, 10), 0, 0);
            loading.addView(lt);
            TextView ls = Ui.text(activity, "菜鸟 · 丰巢 · 拼多多 同时刷新，通常 1~2 秒", 11.5f, Ui.ink3(), false);
            ls.setPadding(0, Ui.dpi(activity, 4), 0, 0);
            loading.addView(ls);
            content.addView(loading);
            return;
        }

        // ---- 统计筛选（紧凑 chip 行，不再占 4 个大卡片） ----
        int pickup = 0, transit = 0, delivered = 0, exception = 0;
        for (PackageItem p : all) {
            if (p.archived) continue;
            if (p.status == Status.PICKUP) pickup++;
            else if (p.status == Status.DELIVERED) delivered++;
            else if (p.status == Status.EXCEPTION || p.status == Status.RETURNED) exception++;
            else if (p.status != Status.UNKNOWN) transit++;
        }
        LinearLayout chips = Ui.row(activity);
        chips.setPadding(0, Ui.dpi(activity, 8), 0, Ui.dpi(activity, 2));
        chips.addView(filterChip("待取件 " + pickup, 1, pickup > 0 ? Ui.seal() : Ui.ink2()), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        chips.addView(filterChip("在途 " + transit, 0, Ui.ink2()), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        chips.addView(filterChip("已签收 " + delivered, 2, Ui.ink2()), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (exception > 0) chips.addView(filterChip("异常 " + exception, 4, Ui.seal()), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(chips);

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
            if (filter == 4 && p.status != Status.EXCEPTION && p.status != Status.RETURNED) continue;
            list.add(p);
        }
        sortPackages(list);
        String title;
        if (filter == 0) title = "在途与派送 " + list.size() + " 件";
        else if (filter == 1) title = showPickupGroup ? "" : "待取件 " + list.size() + " 件";
        else if (filter == 2) title = "已签收 " + list.size() + " 件";
        else if (filter == 4) title = "异常 / 退回 " + list.size() + " 件";
        else title = list.isEmpty() ? "" : "其它包裹 " + list.size() + " 件";
        if (!title.isEmpty()) content.addView(sectionTitle(title));

        if (list.isEmpty() && !showPickupGroup) {
            if (!q.isEmpty() && totalBeforeFilter > 0) content.addView(emptyView(false, "没有匹配「" + q + "」的包裹"));
            else content.addView(emptyView(totalBeforeFilter == 0));
        } else {
            for (PackageItem p : list) content.addView(packageRow(p));
        }
        // 捕获记录入口（有自动捕获时显示一行小字）
        if (app.captureCount() > 0) {
            TextView cap = Ui.text(activity, "自动识别：通知/短信已捕获 " + app.captureCount() + " 条 · 点击查看", 11.5f, Ui.ink3(), false);
            cap.setGravity(Gravity.CENTER);
            cap.setPadding(0, Ui.dpi(activity, 14), 0, 0);
            cap.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showCaptureLog();
                }
            });
            content.addView(cap);
        }
        if (keepY > 0) {
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    scroll.scrollTo(0, keepY);
                }
            });
        }
    }

    private void startSyncAnim(boolean syncing) {
        if (syncIconView == null) return;
        if (syncing) {
            syncIconView.setColorFilter(Ui.jade());
            if (syncAnim == null) {
                syncAnim = ObjectAnimator.ofFloat(syncIconView, "rotation", 0f, 360f);
                syncAnim.setDuration(900);
                syncAnim.setRepeatCount(ValueAnimator.INFINITE);
                syncAnim.setInterpolator(new LinearInterpolator());
            }
            if (!syncAnim.isStarted()) syncAnim.start();
        } else {
            if (syncAnim != null) {
                syncAnim.cancel();
                syncAnim = null;
            }
            syncIconView.setRotation(0f);
            syncIconView.setColorFilter(Ui.ink2());
        }
    }

    private View filterChip(String label, final int f, int color) {
        boolean active = filter == f;
        TextView tv = Ui.text(activity, label, 12f, active ? Ui.jade() : color, active);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Ui.dpi(activity, 4), Ui.dpi(activity, 7), Ui.dpi(activity, 4), Ui.dpi(activity, 7));
        tv.setBackground(Ui.rippleRound(active ? Ui.jadeSoft() : Ui.surface(), Ui.dp(activity, 10)));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setFilter(filter == f ? 3 : f);
            }
        });
        return tv;
    }

    /** 配置引导卡：三项全部完成时返回 null（自动收起），否则只显示缺的那一项 */
    private View buildCaptureCard(QingYiApp app, Config cfg) {
        boolean notifOn = MainActivity.isNotificationListenerEnabled(activity);
        boolean loggedIn = !cfg.cainiaoCookie.isEmpty();
        boolean smsPerm = MainActivity.hasSmsPermission(activity);
        if (loggedIn && notifOn && smsPerm) return null;

        String text;
        String action;
        View.OnClickListener click;
        if (!loggedIn) {
            text = "用手机号 + 短信登录菜鸟账号，自动同步名下全部包裹";
            action = "去登录";
            click = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.showLoginSheet();
                }
            };
        } else if (!notifOn) {
            text = "开启通知使用权，自动识别购物 App 的物流通知";
            action = "去开启";
            click = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    MainActivity.openNotificationAccess(activity);
                }
            };
        } else {
            text = "授予短信权限，自动识别快递短信里的单号与取件码";
            action = "去开启";
            click = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    MainActivity.requestSmsPermission(activity);
                }
            };
        }
        LinearLayout card = Ui.row(activity);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.round(Ui.jadeSoft(), Ui.dp(activity, 14)));
        card.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Ui.dpi(activity, 6);
        card.setLayoutParams(clp);
        card.addView(Icons.view(activity, R.drawable.ic_qr, Ui.jade(), 16));
        TextView t = Ui.text(activity, text, 12, Ui.ink2(), false);
        t.setPadding(Ui.dpi(activity, 8), 0, Ui.dpi(activity, 6), 0);
        t.setLineSpacing(0, 1.15f);
        card.addView(t, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView act = Ui.text(activity, action, 12, Ui.jade(), true);
        act.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 5), Ui.dpi(activity, 10), Ui.dpi(activity, 5));
        act.setBackground(Ui.rippleRound(Ui.surface(), Ui.dp(activity, 10)));
        act.setOnClickListener(click);
        card.addView(act);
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
        String etaRow = QingYiApp.estimateEta(p);
        if (!etaRow.isEmpty() && (p.status == Status.IN_TRANSIT || p.status == Status.OUT_FOR_DELIVERY)) {
            TextView etv = Ui.text(activity, " · " + etaRow, 11f, Ui.ink3(), false);
            l1.addView(etv);
        }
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
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showRowActions(p);
                return true;
            }
        });
        return row;
    }

    /** 长按列表项：快捷操作（已取件 / 星标 / 归档 / 删除） */
    private void showRowActions(final PackageItem p) {
        final java.util.List<String> labels = new ArrayList<>();
        final java.util.List<Integer> actions = new ArrayList<>();
        if (p.status != Status.DELIVERED && p.status != Status.RETURNED) {
            labels.add("标记为已取件 / 已签收");
            actions.add(1);
        }
        labels.add(p.starred ? "取消星标" : "星标");
        actions.add(2);
        labels.add(p.archived ? "取消归档" : "归档");
        actions.add(3);
        labels.add("删除");
        actions.add(4);
        new AlertDialog.Builder(activity)
                .setTitle(p.carrierName + " · " + p.trackingNumber)
                .setItems(labels.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        int a = actions.get(which);
                        if (a == 1) {
                            QingYiApp.get().store.markPickedUp(p.trackingNumber, "已手动确认取件");
                            Toast.makeText(activity, "已标记为已签收", Toast.LENGTH_SHORT).show();
                        } else if (a == 2) {
                            QingYiApp.get().store.updateMeta(p.id, !p.starred, null, null, null, null, null);
                        } else if (a == 3) {
                            QingYiApp.get().store.updateMeta(p.id, null, !p.archived, null, null, null, null);
                        } else if (a == 4) {
                            QingYiApp.get().store.delete(p.id);
                            Toast.makeText(activity, "已删除", Toast.LENGTH_SHORT).show();
                        }
                        QingYiApp.get().notifyDataChanged();
                        rebuild();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private View emptyView(boolean noPackages) {
        return emptyView(noPackages, null);
    }

    private View emptyView(boolean noPackages, String customHint) {
        LinearLayout box = Ui.column(activity);
        box.setGravity(Gravity.CENTER);
        box.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 34), Ui.dpi(activity, 20), Ui.dpi(activity, 34));
        LinearLayout iconBox = new LinearLayout(activity);
        iconBox.setGravity(Gravity.CENTER);
        iconBox.setBackground(Ui.round(Ui.jadeSoft(), Ui.dp(activity, 16)));
        iconBox.addView(Icons.view(activity, R.drawable.ic_package, Ui.jade(), 26));
        box.addView(iconBox, Ui.lp(Ui.dpi(activity, 56), Ui.dpi(activity, 56)));
        TextView t = Ui.text(activity, customHint != null ? customHint : (noPackages ? "还没有包裹" : "这个分类下没有包裹"), 15, Ui.ink(), true);
        t.setPadding(0, Ui.dpi(activity, 14), 0, 0);
        box.addView(t);
        TextView h = Ui.text(activity, customHint != null ? "换个关键字试试" : (noPackages ? "登录后自动同步名下包裹，或让通知/短信自动识别入库" : "切换上方分类查看其它包裹。"), 12.5f, Ui.ink2(), false);
        h.setGravity(Gravity.CENTER);
        h.setPadding(0, Ui.dpi(activity, 6), 0, 0);
        box.addView(h);
        if (noPackages) {
            TextView login = Ui.text(activity, "登录菜鸟 / 淘宝（手机号 + 短信）", 13, 0xFFFFFFFF, true);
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
        return relativeShortStatic(ts);
    }

    public static String relativeShortStatic(long ts) {
        long diff = System.currentTimeMillis() - ts;
        if (diff < 0) diff = 0;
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
