package com.qingyi.express.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.qingyi.express.MainActivity;
import com.qingyi.express.QingYiApp;
import com.qingyi.express.R;
import com.qingyi.express.core.Model.Config;

/** 设置页：自动识别（菜鸟账号/通知/短信）、数据源密钥、查询偏好、主题。 */
public class SettingsPage {
    public interface Host {
        void closeSettings();
        void openLogin();
        void toggleTheme();
        void exportBackup();
        void importBackup();
    }

    private final Activity activity;
    private final Host host;
    private final LinearLayout root;
    private final LinearLayout content;
    private Config cfg;

    public SettingsPage(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        root = Ui.column(activity);
        root.setBackgroundColor(Ui.bg());
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = Ui.row(activity);
        top.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 14), Ui.dpi(activity, 6));
        LinearLayout back = Ui.row(activity);
        back.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8));
        back.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        back.addView(Icons.view(activity, R.drawable.ic_back, Ui.ink(), 21));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.closeSettings();
            }
        });
        top.addView(back);
        TextView title = Ui.text(activity, "设置", 16, Ui.ink(), true);
        title.setPadding(Ui.dpi(activity, 4), 0, 0, 0);
        top.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(top);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(activity);
        content.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 4), Ui.dpi(activity, 14), Ui.dpi(activity, 30));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    }

    public View getView() {
        return root;
    }

    public void refresh() {
        rebuild();
    }

    private void rebuild() {
        content.removeAllViews();
        final QingYiApp app = QingYiApp.get();
        cfg = app.store.getConfig();

        // ===== 自动识别 =====
        content.addView(sectionLabel("自动识别（无需输入单号）"));
        LinearLayout cap = card();
        boolean loggedIn = !cfg.cainiaoCookie.isEmpty();
        boolean notif = MainActivity.isNotificationListenerEnabled(activity);
        cap.addView(settingRow("菜鸟 / 淘宝账号", loggedIn ? "已登录" + (cfg.cainiaoAccount.isEmpty() ? "" : " · " + cfg.cainiaoAccount) : "未登录 · 按手机号同步名下全部包裹", R.drawable.ic_qr, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openLogin();
            }
        }));
        cap.addView(divider());
        cap.addView(settingRow("通知使用权", notif ? "已开启 · 自动识别购物 App 物流通知" : "未开启 · 淘宝/京东/拼多多/抖音/菜鸟等通知自动入库", R.drawable.ic_bell, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MainActivity.openNotificationAccess(activity);
            }
        }));
        cap.addView(divider());
        cap.addView(switchRow("自动识别通知", "监听购物、物流、驿站类 App 的通知并提取单号/取件码", cfg.captureNotifications, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.captureNotifications = v;
                app.saveConfig(cfg);
            }
        }));
        cap.addView(divider());
        cap.addView(switchRow("自动识别短信", "从快递短信中提取单号/取件码/驿站（需授予短信权限）", cfg.captureSms, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.captureSms = v;
                app.saveConfig(cfg);
                if (v) MainActivity.requestSmsPermission(activity);
            }
        }));
        content.addView(cap);
        TextView capHint = Ui.text(activity, "原理：菜鸟没有面向个人的开放接口，轻驿通过你登录的淘宝/菜鸟账号调用菜鸟 H5 接口拉取名下包裹；购物 App 的通知与快递短信由系统权限自动捕获。所有数据只保存在本机。", 11.5f, Ui.ink3(), false);
        capHint.setPadding(Ui.dpi(activity, 6), Ui.dpi(activity, 6), Ui.dpi(activity, 6), 0);
        capHint.setLineSpacing(0, 1.25f);
        content.addView(capHint);

        // ===== 提醒 =====
        content.addView(sectionLabel("提醒"));
        LinearLayout notify = card();
        notify.addView(switchRow("状态提醒", "包裹状态变化时发送系统通知", cfg.notifyEnabled, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.notifyEnabled = v;
                app.saveConfig(cfg);
                if (v) MainActivity.requestNotificationPermission(activity);
            }
        }));
        notify.addView(divider());
        notify.addView(switchRow("到站取件提醒", "到达驿站/快递柜时高优先级提醒（含取件码）", cfg.notifyPickup, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.notifyPickup = v;
                app.saveConfig(cfg);
            }
        }));
        notify.addView(divider());
        notify.addView(switchRow("运输/派送提醒", "已揽收、派送中时提醒", cfg.notifyTransit, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.notifyTransit = v;
                app.saveConfig(cfg);
            }
        }));
        notify.addView(divider());
        notify.addView(switchRow("签收提醒", "已签收时提醒", cfg.notifyDelivered, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.notifyDelivered = v;
                app.saveConfig(cfg);
            }
        }));
        content.addView(notify);

        // ===== 后台与省电 =====
        content.addView(sectionLabel("后台与省电"));
        LinearLayout bg = card();
        boolean ignoring = false;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) activity.getSystemService(android.content.Context.POWER_SERVICE);
            ignoring = pm != null && pm.isIgnoringBatteryOptimizations(activity.getPackageName());
        } catch (Throwable ignored) {
        }
        bg.addView(settingRow("忽略电池优化", ignoring ? "已允许后台运行" : "未允许 · 系统可能在后台限制同步（点击设置）", R.drawable.ic_shield, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    i.setData(Uri.parse("package:" + activity.getPackageName()));
                    activity.startActivity(i);
                } catch (Throwable t) {
                    try {
                        activity.startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Throwable ignored2) {
                    }
                }
            }
        }));
        content.addView(bg);

        // ===== 查询与刷新 =====
        content.addView(sectionLabel("查询与刷新"));
        LinearLayout pref = card();
        pref.addView(switchRow("定时自动刷新", "后台定期同步菜鸟账号并刷新在途包裹", cfg.autoRefreshEnabled, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.autoRefreshEnabled = v;
                app.saveConfig(cfg);
            }
        }));
        pref.addView(divider());
        pref.addView(settingRow("归档已签收包裹", "把已签收/已取件的包裹收进归档，首页只留待办", R.drawable.ic_archive, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int n = 0;
                for (com.qingyi.express.core.Model.PackageItem p : QingYiApp.get().store.visiblePackages()) {
                    if (p.status == com.qingyi.express.core.Model.Status.DELIVERED && !p.archived && !p.starred) {
                        QingYiApp.get().store.updateMeta(p.id, null, true, null, null, null, null);
                        n++;
                    }
                }
                QingYiApp.get().notifyDataChanged();
                Toast.makeText(activity, "已归档 " + n + " 件已签收包裹", Toast.LENGTH_SHORT).show();
                rebuild();
            }
        }));
        pref.addView(divider());
        pref.addView(switchRow("快递100 公共源", "未配置官方密钥时用于轨迹查询与单号识别；关闭后仅用官方接口", cfg.publicEnabled, new ToggleListener() {
            @Override
            public void onToggle(boolean v) {
                cfg.publicEnabled = v;
                app.saveConfig(cfg);
            }
        }));
        pref.addView(divider());
        final String[] intervals = {"10 分钟", "15 分钟", "30 分钟", "60 分钟", "120 分钟", "240 分钟"};
        final int[] mins = {10, 15, 30, 60, 120, 240};
        int idx = 2;
        for (int i = 0; i < mins.length; i++) if (mins[i] == cfg.autoRefreshMinutes) idx = i;
        pref.addView(choiceRow("刷新间隔", "过于频繁可能触发数据源限流，建议 30 分钟以上", intervals, idx, new ChoiceListener() {
            @Override
            public void onChoice(int i) {
                cfg.autoRefreshMinutes = mins[i];
                app.saveConfig(cfg);
                rebuild();
            }
        }));
        content.addView(pref);

        // ===== 数据源 =====
        content.addView(sectionLabel("轨迹数据源（选填，配置后更稳定）"));
        LinearLayout keys = card();
        boolean k100 = !cfg.kuaidi100Key.isEmpty() && !cfg.kuaidi100Customer.isEmpty();
        boolean kdn = !cfg.kdniaoId.isEmpty() && !cfg.kdniaoKey.isEmpty();
        keys.addView(settingRow("快递100 企业版", k100 ? "已配置 · 作为第一优先数据源" : "未配置 · 点击填写授权 Key 与 Customer", R.drawable.ic_lock, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editKuaidi100();
            }
        }));
        keys.addView(divider());
        keys.addView(settingRow("快递鸟", kdn ? "已配置 · 作为第二优先数据源" : "未配置 · 点击填写 EBusinessID 与 ApiKey", R.drawable.ic_shield, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editKdniao();
            }
        }));
        keys.addView(divider());
        boolean wx = cfg.wanxiangKey != null && !cfg.wanxiangKey.isEmpty();
        keys.addView(settingRow("万象数据 API", wx ? "已配置 · 作为快递单号轨迹兜底数据源（sk-…）" : "未配置 · 点击填写万象数据 API Key（sk- 开头）", R.drawable.ic_truck, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editWanxiang();
            }
        }));
        content.addView(keys);
        TextView kHint = Ui.text(activity, "数据源顺序：快递100 企业版 → 快递鸟 → 万象数据 → 快递100 公共源。官方接口需要到对应平台注册获取密钥，适合长期/商用。", 11.5f, Ui.ink3(), false);
        kHint.setPadding(Ui.dpi(activity, 6), Ui.dpi(activity, 6), Ui.dpi(activity, 6), 0);
        kHint.setLineSpacing(0, 1.25f);
        content.addView(kHint);

        // ===== 同步诊断 =====
        content.addView(sectionLabel("同步诊断"));
        LinearLayout diag = card();
        final QingYiApp appD = QingYiApp.get();
        String timing = appD.lastSyncTiming();
        String msg = appD.lastSyncMessage();
        String diagSub = (timing.isEmpty() ? "暂无耗时记录" : timing) + (msg.isEmpty() ? "" : " · " + msg);
        diag.addView(settingRow("最近一次同步详情", diagSub, R.drawable.ic_time, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSyncDiag();
            }
        }));
        content.addView(diag);

        // ===== 外观 =====
        content.addView(sectionLabel("外观"));
        LinearLayout theme = card();
        theme.addView(settingRow("深色模式", Ui.dark ? "已开启" : "已关闭", R.drawable.ic_settings, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.toggleTheme();
            }
        }));
        content.addView(theme);

        // ===== 备份与恢复 =====
        content.addView(sectionLabel("备份与恢复"));
        LinearLayout backup = card();
        backup.addView(settingRow("导出备份", "把包裹、提醒和配置导出为 JSON 文件（换机迁移用）", R.drawable.ic_archive, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.exportBackup();
            }
        }));
        backup.addView(divider());
        backup.addView(settingRow("导入备份", "从 JSON 备份文件恢复（会覆盖当前数据）", R.drawable.ic_archive, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(activity)
                        .setTitle("导入备份")
                        .setMessage("导入会覆盖当前全部包裹、提醒与配置，确定继续？")
                        .setPositiveButton("选择文件", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int w) {
                                host.importBackup();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        }));
        content.addView(backup);

        // ===== 关于 =====
        content.addView(sectionLabel("关于"));
        LinearLayout about = card();
        String verName = "1.5.0";
        try {
            verName = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        about.addView(infoRow("版本", "轻驿 " + verName + "（Android）"));
        about.addView(divider());
        about.addView(infoRow("数据存储", "全部保存在本机 App 私有目录，不上传任何服务器"));
        about.addView(divider());
        about.addView(infoRow("支持承运商", com.qingyi.express.core.Carriers.ALL.size() + " 家"));
        content.addView(about);

        // 手动添加演示单号入口
        TextView demo = Ui.text(activity, "体验：在首页输入 DEMO20261221 可查看演示轨迹", 11.5f, Ui.ink3(), false);
        demo.setGravity(Gravity.CENTER);
        demo.setPadding(0, Ui.dpi(activity, 16), 0, 0);
        content.addView(demo);
    }

    private void showSyncDiag() {
        QingYiApp a = QingYiApp.get();
        StringBuilder sb = new StringBuilder();
        sb.append("状态：").append(a.isSyncing() ? "正在同步" : ("done".equals(a.syncState()) ? "已完成" : ("partial".equals(a.syncState()) ? "部分渠道失败" : "空闲"))).append("\n");
        sb.append("上次同步：").append(a.lastSyncAt() == 0 ? "从未" : com.qingyi.express.ui.HomePage.relativeShortStatic(a.lastSyncAt())).append("\n");
        sb.append("耗时：").append(a.lastSyncTiming().isEmpty() ? "—" : a.lastSyncTiming()).append("\n");
        sb.append("结果：").append(a.lastSyncMessage().isEmpty() ? "—" : a.lastSyncMessage()).append("\n");
        if (a.lastSyncError() != null && !a.lastSyncError().isEmpty()) sb.append("最近错误：").append(a.lastSyncError()).append("\n");
        Config c = a.store.getConfig();
        sb.append("\n已配置渠道：");
        sb.append(c.cainiaoCookie.isEmpty() ? "" : " 菜鸟");
        sb.append(c.fengchaoToken.isEmpty() ? "" : " 丰巢");
        sb.append(c.pddCookie == null || c.pddCookie.isEmpty() ? "" : " 拼多多");
        sb.append(c.jdCookie == null || c.jdCookie.isEmpty() ? "" : " 京东");
        sb.append("\n数据源：");
        if (!c.kuaidi100Key.isEmpty() && !c.kuaidi100Customer.isEmpty()) sb.append(" 快递100企业版");
        if (!c.kdniaoId.isEmpty() && !c.kdniaoKey.isEmpty()) sb.append(" 快递鸟");
        if (c.wanxiangKey != null && !c.wanxiangKey.isEmpty()) sb.append(" 万象数据");
        if (c.publicEnabled) sb.append(" 快递100公共源");
        String crash = a.lastCrashLog();
        if (crash != null && !crash.isEmpty()) {
            sb.append("\n\n最近崩溃日志：\n").append(crash.length() > 1200 ? crash.substring(0, 1200) + "…" : crash);
        }
        new android.app.AlertDialog.Builder(activity)
                .setTitle("同步诊断")
                .setMessage(sb.toString())
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------- 弹窗编辑密钥 ----------

    private void editKuaidi100() {
        LinearLayout box = Ui.column(activity);
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 8), Ui.dpi(activity, 20), 0);
        final EditText key = field("授权 Key", cfg.kuaidi100Key);
        final EditText customer = field("Customer", cfg.kuaidi100Customer);
        box.addView(Ui.text(activity, "授权 Key", 12, Ui.ink2(), false));
        box.addView(key);
        TextView l2 = Ui.text(activity, "Customer", 12, Ui.ink2(), false);
        l2.setPadding(0, Ui.dpi(activity, 10), 0, 0);
        box.addView(l2);
        box.addView(customer);
        final TextView testTip = Ui.text(activity, "", 11.5f, Ui.ink2(), false);
        testTip.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        box.addView(testTip);
        final TextView clear1 = Ui.text(activity, "清除已保存的密钥", 11.5f, Ui.seal(), false);
        clear1.setPadding(0, Ui.dpi(activity, 6), 0, 0);
        box.addView(clear1);
        final android.app.AlertDialog[] h1 = new android.app.AlertDialog[1];
        h1[0] = new android.app.AlertDialog.Builder(activity)
                .setTitle("快递100 企业版")
                .setView(box)
                .setNeutralButton("测试连接", null)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        cfg.kuaidi100Key = key.getText().toString().trim();
                        cfg.kuaidi100Customer = customer.getText().toString().trim();
                        QingYiApp.get().saveConfig(cfg);
                        Toast.makeText(activity, cfg.kuaidi100Key.isEmpty() ? "已清除" : "已保存", Toast.LENGTH_SHORT).show();
                        rebuild();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        h1[0].show();
        clear1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.kuaidi100Key = "";
                cfg.kuaidi100Customer = "";
                QingYiApp.get().saveConfig(cfg);
                h1[0].dismiss();
                rebuild();
            }
        });
        h1[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String k = key.getText().toString().trim();
                final String c = customer.getText().toString().trim();
                if (k.isEmpty() || c.isEmpty()) {
                    testTip.setText("请先填写授权 Key 和 Customer");
                    testTip.setTextColor(Ui.seal());
                    return;
                }
                testTip.setText("正在测试（查一个演示单号）…");
                testTip.setTextColor(Ui.ink2());
                final QingYiApp app = QingYiApp.get();
                app.net.execute(new Runnable() {
                    @Override
                    public void run() {
                        Config tmp = app.store.getConfig();
                        String oldK = tmp.kuaidi100Key, oldC = tmp.kuaidi100Customer;
                        tmp.kuaidi100Key = k;
                        tmp.kuaidi100Customer = c;
                        com.qingyi.express.core.TrackProviders.TrackResult r = com.qingyi.express.core.TrackProviders.trackOfficial(tmp, "73123456789012", "zhongtong", "");
                        tmp.kuaidi100Key = oldK;
                        tmp.kuaidi100Customer = oldC;
                        final String msg = r.ok ? "连接正常（返回 " + r.events.size() + " 条轨迹）" : ("失败：" + r.error);
                        final boolean ok = r.ok;
                        activity.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                testTip.setText(msg);
                                testTip.setTextColor(ok ? Ui.jade() : Ui.seal());
                            }
                        });
                    }
                });
            }
        });
    }

    private void editWanxiang() {
        LinearLayout box = Ui.column(activity);
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 8), Ui.dpi(activity, 20), 0);
        final EditText key = field("sk-...", cfg.wanxiangKey);
        box.addView(Ui.text(activity, "万象数据 API Key（sk- 开头）", 12, Ui.ink2(), false));
        box.addView(key);
        TextView tip = Ui.text(activity, "用于快递单号轨迹查询与手机尾号校验兜底（api.vsaa.cn），按次消耗万象积分。", 11, Ui.ink3(), false);
        tip.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        box.addView(tip);
        final TextView testTip = Ui.text(activity, "", 11.5f, Ui.ink2(), false);
        testTip.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        box.addView(testTip);
        final TextView clear2 = Ui.text(activity, "清除已保存的密钥", 11.5f, Ui.seal(), false);
        clear2.setPadding(0, Ui.dpi(activity, 6), 0, 0);
        box.addView(clear2);
        final android.app.AlertDialog[] h2 = new android.app.AlertDialog[1];
        h2[0] = new android.app.AlertDialog.Builder(activity)
                .setTitle("万象数据 API")
                .setView(box)
                .setNeutralButton("测试连接", null)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        cfg.wanxiangKey = key.getText().toString().trim();
                        QingYiApp.get().saveConfig(cfg);
                        Toast.makeText(activity, cfg.wanxiangKey.isEmpty() ? "已清除" : "已保存", Toast.LENGTH_SHORT).show();
                        rebuild();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        h2[0].show();
        clear2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.wanxiangKey = "";
                QingYiApp.get().saveConfig(cfg);
                h2[0].dismiss();
                rebuild();
            }
        });
        h2[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String k = key.getText().toString().trim();
                if (k.isEmpty()) {
                    testTip.setText("请先填写万象数据 API Key");
                    testTip.setTextColor(Ui.seal());
                    return;
                }
                testTip.setText("正在测试（查一个演示单号）…");
                testTip.setTextColor(Ui.ink2());
                final QingYiApp app = QingYiApp.get();
                app.net.execute(new Runnable() {
                    @Override
                    public void run() {
                        Config tmp = app.store.getConfig();
                        String oldK = tmp.wanxiangKey;
                        tmp.wanxiangKey = k;
                        com.qingyi.express.core.TrackProviders.TrackResult r = com.qingyi.express.core.TrackProviders.trackWanxiang(tmp, "73123456789012", "zhongtong", "");
                        tmp.wanxiangKey = oldK;
                        final String msg = r.ok ? "连接正常（返回 " + r.events.size() + " 条轨迹）" : ("失败：" + r.error);
                        final boolean ok = r.ok;
                        activity.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                testTip.setText(msg);
                                testTip.setTextColor(ok ? Ui.jade() : Ui.seal());
                            }
                        });
                    }
                });
            }
        });
    }

    private void editKdniao() {
        LinearLayout box = Ui.column(activity);
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 8), Ui.dpi(activity, 20), 0);
        final EditText id = field("EBusinessID", cfg.kdniaoId);
        final EditText key = field("ApiKey", cfg.kdniaoKey);
        box.addView(Ui.text(activity, "用户 ID（EBusinessID）", 12, Ui.ink2(), false));
        box.addView(id);
        TextView l2 = Ui.text(activity, "ApiKey", 12, Ui.ink2(), false);
        l2.setPadding(0, Ui.dpi(activity, 10), 0, 0);
        box.addView(l2);
        box.addView(key);
        final TextView testTip = Ui.text(activity, "", 11.5f, Ui.ink2(), false);
        testTip.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        box.addView(testTip);
        final TextView clear3 = Ui.text(activity, "清除已保存的密钥", 11.5f, Ui.seal(), false);
        clear3.setPadding(0, Ui.dpi(activity, 6), 0, 0);
        box.addView(clear3);
        final android.app.AlertDialog[] h3 = new android.app.AlertDialog[1];
        h3[0] = new android.app.AlertDialog.Builder(activity)
                .setTitle("快递鸟")
                .setView(box)
                .setNeutralButton("测试连接", null)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        cfg.kdniaoId = id.getText().toString().trim();
                        cfg.kdniaoKey = key.getText().toString().trim();
                        QingYiApp.get().saveConfig(cfg);
                        Toast.makeText(activity, cfg.kdniaoId.isEmpty() ? "已清除" : "已保存", Toast.LENGTH_SHORT).show();
                        rebuild();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        h3[0].show();
        clear3.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.kdniaoId = "";
                cfg.kdniaoKey = "";
                QingYiApp.get().saveConfig(cfg);
                h3[0].dismiss();
                rebuild();
            }
        });
        h3[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String idv = id.getText().toString().trim();
                final String kv = key.getText().toString().trim();
                if (idv.isEmpty() || kv.isEmpty()) {
                    testTip.setText("请先填写 EBusinessID 和 ApiKey");
                    testTip.setTextColor(Ui.seal());
                    return;
                }
                testTip.setText("正在测试（查一个演示单号）…");
                testTip.setTextColor(Ui.ink2());
                final QingYiApp app = QingYiApp.get();
                app.net.execute(new Runnable() {
                    @Override
                    public void run() {
                        Config tmp = app.store.getConfig();
                        String oldI = tmp.kdniaoId, oldK = tmp.kdniaoKey;
                        tmp.kdniaoId = idv;
                        tmp.kdniaoKey = kv;
                        com.qingyi.express.core.TrackProviders.TrackResult r = com.qingyi.express.core.TrackProviders.trackKdniao(tmp, "73123456789012", "zhongtong", "");
                        tmp.kdniaoId = oldI;
                        tmp.kdniaoKey = oldK;
                        final String msg = r.ok ? "连接正常（返回 " + r.events.size() + " 条轨迹）" : ("失败：" + r.error);
                        final boolean ok = r.ok;
                        activity.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                testTip.setText(msg);
                                testTip.setTextColor(ok ? Ui.jade() : Ui.seal());
                            }
                        });
                    }
                });
            }
        });
    }

    private EditText field(String hint, String value) {
        EditText e = new EditText(activity);
        e.setBackground(Ui.stroke(0xFFFFFFFF, 0xFFDDE2DA, 1, Ui.dp(activity, 10)));
        e.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        e.setTextColor(0xFF16211C);
        e.setHintTextColor(0xFF7C8A82);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setTextSize(13);
        e.setTextColor(Ui.ink());
        e.setHintTextColor(Ui.ink3());
        e.setBackground(Ui.stroke(Ui.surface2(), Ui.line(), 1, Ui.dp(activity, 10)));
        e.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 8));
        return e;
    }

    // ---------- 视图构件 ----------

    private interface ToggleListener {
        void onToggle(boolean v);
    }

    private interface ChoiceListener {
        void onChoice(int index);
    }

    private TextView sectionLabel(String s) {
        TextView tv = Ui.text(activity, s, 12.5f, Ui.ink2(), true);
        tv.setPadding(Ui.dpi(activity, 6), Ui.dpi(activity, 16), 0, Ui.dpi(activity, 6));
        return tv;
    }

    private LinearLayout card() {
        LinearLayout c = Ui.column(activity);
        c.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        c.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 2), Ui.dpi(activity, 14), Ui.dpi(activity, 2));
        return c;
    }

    private View divider() {
        View v = new View(activity);
        v.setBackgroundColor(Ui.line());
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private View settingRow(String title, String sub, int icon, View.OnClickListener l) {
        LinearLayout row = Ui.row(activity);
        row.setPadding(0, Ui.dpi(activity, 12), 0, Ui.dpi(activity, 12));
        row.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        LinearLayout iconBox = new LinearLayout(activity);
        iconBox.setGravity(Gravity.CENTER);
        iconBox.setBackground(Ui.round(Ui.jadeSoft(), Ui.dp(activity, 10)));
        iconBox.addView(Icons.view(activity, icon, Ui.jade(), 17));
        row.addView(iconBox, Ui.lp(Ui.dpi(activity, 34), Ui.dpi(activity, 34)));
        LinearLayout col = Ui.column(activity);
        col.setPadding(Ui.dpi(activity, 11), 0, Ui.dpi(activity, 6), 0);
        col.addView(Ui.text(activity, title, 13.5f, Ui.ink(), true));
        TextView s = Ui.text(activity, sub, 11.5f, Ui.ink2(), false);
        s.setPadding(0, Ui.dpi(activity, 2), 0, 0);
        col.addView(s);
        row.addView(col, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(Icons.view(activity, R.drawable.ic_chevron_right, Ui.ink3(), 18));
        row.setOnClickListener(l);
        return row;
    }

    private View infoRow(String k, String v) {
        LinearLayout row = Ui.row(activity);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, Ui.dpi(activity, 11), 0, Ui.dpi(activity, 11));
        row.addView(Ui.text(activity, k, 13, Ui.ink(), false));
        TextView vt = Ui.text(activity, v, 12, Ui.ink2(), false);
        vt.setGravity(Gravity.END);
        row.addView(vt, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private View switchRow(String title, String sub, boolean checked, final ToggleListener l) {
        LinearLayout row = Ui.row(activity);
        row.setPadding(0, Ui.dpi(activity, 12), 0, Ui.dpi(activity, 12));
        LinearLayout col = Ui.column(activity);
        col.addView(Ui.text(activity, title, 13.5f, Ui.ink(), true));
        TextView s = Ui.text(activity, sub, 11.5f, Ui.ink2(), false);
        s.setPadding(0, Ui.dpi(activity, 2), 0, 0);
        col.addView(s);
        row.addView(col, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final boolean[] state = {checked};
        final SwitchView sw = new SwitchView(activity, checked);
        row.addView(sw, Ui.lp(Ui.dpi(activity, 46), Ui.dpi(activity, 26)));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                state[0] = !state[0];
                sw.setChecked(state[0]);
                l.onToggle(state[0]);
                rebuild();
            }
        });
        return row;
    }

    /** 自绘开关：轨道 + 滑块，避免依赖系统 Switch 的主题差异 */
    private static final class SwitchView extends View {
        private boolean checked;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float density;

        SwitchView(Activity c, boolean checked) {
            super(c);
            this.checked = checked;
            this.density = c.getResources().getDisplayMetrics().density;
            setContentDescription(checked ? "已开启" : "已关闭");
        }

        void setChecked(boolean v) {
            checked = v;
            setContentDescription(v ? "已开启" : "已关闭");
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            paint.setColor(checked ? Ui.jade() : Ui.lineStrong());
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
            float knobR = r - 2.5f * density;
            float cx = checked ? w - r : r;
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, r, knobR, paint);
        }
    }

    private View choiceRow(String title, String sub, final String[] options, int selected, final ChoiceListener l) {
        LinearLayout col = Ui.column(activity);
        col.setPadding(0, Ui.dpi(activity, 12), 0, Ui.dpi(activity, 12));
        col.addView(Ui.text(activity, title, 13.5f, Ui.ink(), true));
        TextView s = Ui.text(activity, sub, 11.5f, Ui.ink2(), false);
        s.setPadding(0, Ui.dpi(activity, 2), 0, Ui.dpi(activity, 8));
        col.addView(s);
        LinearLayout opts = null;
        for (int i = 0; i < options.length; i++) {
            if (i % 3 == 0) {
                opts = Ui.row(activity);
                if (i > 0) opts.setPadding(0, Ui.dpi(activity, 6), 0, 0);
                col.addView(opts);
            }
            final int idx = i;
            TextView chip = Ui.text(activity, options[i], 12, i == selected ? 0xFFFFFFFF : Ui.ink2(), i == selected);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(Ui.dpi(activity, 4), Ui.dpi(activity, 7), Ui.dpi(activity, 4), Ui.dpi(activity, 7));
            chip.setBackground(Ui.round(i == selected ? Ui.jade() : Ui.surface2(), Ui.dp(activity, 10)));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    l.onChoice(idx);
                }
            });
            LinearLayout.LayoutParams lp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.leftMargin = Ui.dpi(activity, 3);
            lp.rightMargin = Ui.dpi(activity, 3);
            opts.addView(chip, lp);
        }
        return col;
    }
}
