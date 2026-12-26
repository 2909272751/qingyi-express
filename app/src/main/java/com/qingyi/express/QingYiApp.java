package com.qingyi.express;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.qingyi.express.core.CainiaoClient;
import com.qingyi.express.core.FengchaoClient;
import com.qingyi.express.core.PddClient;
import com.qingyi.express.core.Carriers;
import com.qingyi.express.core.Detector;
import com.qingyi.express.core.Model;
import com.qingyi.express.core.Model.AlertItem;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Store;
import com.qingyi.express.core.TextParser;
import com.qingyi.express.core.TrackAggregator;
import com.qingyi.express.core.TrackProviders;
import com.qingyi.express.notify.Notifier;
import com.qingyi.express.refresh.AlarmScheduler;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用级单例：持有 Store、后台执行器、通知通道；统一调度
 * - 菜鸟账号同步（按手机号拉取名下全部包裹 + 取件码）
 * - 单号查询/刷新
 * - 通知/短信自动捕获
 */
public final class QingYiApp extends Application {
    public static final String CHANNEL_ALERTS = "alerts";
    public static final String CHANNEL_PICKUP = "pickup";
    public static final String CHANNEL_SYNC = "sync";

    private static QingYiApp instance;
    public Store store;
    public ExecutorService io;
    public ExecutorService net;
    public Handler main;
    private ExecutorService syncPool;
    private volatile boolean syncing;
    private volatile long lastSyncAt;
    private volatile String lastSyncMessage = "";
    private volatile boolean lastSyncOk;
    private volatile boolean lastSyncExpired;
    private volatile String syncState = "idle"; // idle / syncing / done / partial
    private volatile String lastSyncError = "";
    private final List<Runnable> listeners = new ArrayList<>();

    public interface ChangeListener {
        void onDataChanged();
    }

    public static QingYiApp get() {
        return instance;
    }

    /** 共享同步线程池（最多 4 线程，懒加载）：避免每次同步/轨迹刷新都新建线程池 */
    private synchronized ExecutorService syncPool() {
        if (syncPool == null) {
            syncPool = Executors.newFixedThreadPool(4);
        }
        return syncPool;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        main = new Handler(Looper.getMainLooper());
        io = Executors.newSingleThreadExecutor();
        net = Executors.newFixedThreadPool(6);
        store = new Store(new File(getFilesDir(), "qingyi"));
        store.load();
        store.setAlertSink(new Store.AlertSink() {
            @Override
            public void onAlert(AlertItem alert, PackageItem pkg) {
                Config cfg = store.getConfig();
                if (!cfg.notifyEnabled) return;
                boolean isPickup = "pickup".equals(alert.toStatus);
                if (isPickup && !cfg.notifyPickup) return;
                if ("delivered".equals(alert.toStatus) && !cfg.notifyDelivered) return;
                if (("out_for_delivery".equals(alert.toStatus) || "picked_up".equals(alert.toStatus) || "in_transit".equals(alert.toStatus)) && !cfg.notifyTransit) return;
                Notifier.alert(QingYiApp.this, alert, pkg);
            }
        });
        createChannels();
        AlarmScheduler.schedule(this);
        installCrashLogger();
    }

    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(sw));
                    String text = Store.nowIso() + " thread=" + t.getName() + "\n" + sw;
                    File f = new File(getFilesDir(), "last_crash.txt");
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                        out.write(text.getBytes("UTF-8"));
                    }
                } catch (Throwable ignored) {
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    /**
     * 预计送达（本地粗估）：仅在途/派送中包裹，按最新轨迹时间 + 经验时长估算，仅供参考。
     * 有明确 ETA 字段时优先由数据源提供（当前数据源多不返回，故用启发式）。
     */
    public static String estimateEta(com.qingyi.express.core.Model.PackageItem p) {
        if (p == null) return "";
        if (p.status == com.qingyi.express.core.Model.Status.DELIVERED) return "";
        if (p.status == com.qingyi.express.core.Model.Status.PENDING) return "";
        com.qingyi.express.core.Model.TrackEvent latest = p.latestEvent();
        long t = latest == null ? 0 : com.qingyi.express.core.StatusMapper.parseTime(latest.time);
        if (t <= 0) t = com.qingyi.express.core.StatusMapper.parseTime(p.fetchedAt);
        if (t <= 0) return "";
        long add;
        if (p.status == com.qingyi.express.core.Model.Status.OUT_FOR_DELIVERY) add = 6L * 3600_000L;
        else if (p.status == com.qingyi.express.core.Model.Status.PICKUP) add = 0;
        else add = 48L * 3600_000L;
        long eta = t + add;
        long nowMs = System.currentTimeMillis();
        if (eta <= nowMs) return "预计今日送达";
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(eta);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        java.util.Calendar now = java.util.Calendar.getInstance();
        now.setTimeInMillis(nowMs);
        now.set(java.util.Calendar.HOUR_OF_DAY, 0);
        now.set(java.util.Calendar.MINUTE, 0);
        now.set(java.util.Calendar.SECOND, 0);
        now.set(java.util.Calendar.MILLISECOND, 0);
        int diff = (int) Math.round((c.getTimeInMillis() - now.getTimeInMillis()) / 86400_000.0);
        if (diff <= 0) return "预计今日送达";
        if (diff == 1) return "预计明日送达";
        return "预计 " + (c.get(java.util.Calendar.MONTH) + 1) + "月" + c.get(java.util.Calendar.DAY_OF_MONTH) + "日送达";
    }

    /** 最近一次崩溃日志（如有），供设置页「同步诊断/反馈」查看 */
    public String lastCrashLog() {
        try {
            File f = new File(getFilesDir(), "last_crash.txt");
            if (!f.exists() || f.length() <= 0) return "";
            byte[] b = new byte[(int) Math.min(f.length(), 8192)];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
                return new String(b, 0, off, "UTF-8");
            }
        } catch (Throwable e) {
            return "";
        }
    }

    private void createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel alerts = new NotificationChannel(CHANNEL_ALERTS, "物流状态提醒", NotificationManager.IMPORTANCE_DEFAULT);
            alerts.setDescription("包裹被揽收、派送、签收或异常时提醒");
            NotificationChannel pickup = new NotificationChannel(CHANNEL_PICKUP, "到站取件提醒", NotificationManager.IMPORTANCE_HIGH);
            pickup.setDescription("包裹到达驿站/快递柜，含取件码");
            NotificationChannel sync = new NotificationChannel(CHANNEL_SYNC, "后台同步", NotificationManager.IMPORTANCE_LOW);
            sync.setDescription("菜鸟账号同步与定时刷新进度");
            nm.createNotificationChannel(alerts);
            nm.createNotificationChannel(pickup);
            nm.createNotificationChannel(sync);
        }
    }

    public void addListener(Runnable r) {
        synchronized (listeners) {
            if (!listeners.contains(r)) listeners.add(r);
        }
    }

    public void removeListener(Runnable r) {
        synchronized (listeners) {
            listeners.remove(r);
        }
    }

    private volatile long lastNotifyAt;
    private volatile boolean notifyPending;
    private final Runnable notifyFlush = new Runnable() {
        @Override
        public void run() {
            notifyPending = false;
            lastNotifyAt = System.currentTimeMillis();
            dispatchDataChanged();
        }
    };

    /**
     * 通知界面数据变化：250ms 内多次调用合并为一次，但保证**最后一次一定会在 250ms 内派发**
     * （旧实现丢弃尾部调用，会出现"数据已变、界面还是旧的，等下一次事件才刷新"的问题）。
     */
    public void notifyDataChanged() {
        long now = System.currentTimeMillis();
        if (now - lastNotifyAt >= 250) {
            main.removeCallbacks(notifyFlush);
            notifyPending = false;
            lastNotifyAt = now;
            dispatchDataChanged();
            return;
        }
        if (!notifyPending) {
            notifyPending = true;
            main.postDelayed(notifyFlush, 260);
        }
    }

    private void dispatchDataChanged() {
        final List<Runnable> copy;
        synchronized (listeners) {
            copy = new ArrayList<>(listeners);
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                for (Runnable r : copy) r.run();
            }
        });
    }

    // ---------- 同步状态 ----------

    public boolean isSyncing() {
        return syncing;
    }

    public String lastSyncMessage() {
        return lastSyncMessage;
    }

    public boolean lastSyncOk() {
        return lastSyncOk;
    }

    public boolean lastSyncExpired() {
        return lastSyncExpired;
    }

    /** 同步状态机：idle / syncing / done / partial（有渠道失败） */
    public String syncState() {
        return syncState;
    }

    public String lastSyncError() {
        return lastSyncError;
    }

    public long lastSyncAt() {
        if (lastSyncAt == 0) {
            try {
                lastSyncAt = getSharedPreferences("qingyi", MODE_PRIVATE).getLong("last_sync_at", 0);
            } catch (Throwable ignored) {
            }
        }
        return lastSyncAt;
    }

    private void markSynced() {
        lastSyncAt = System.currentTimeMillis();
        try {
            getSharedPreferences("qingyi", MODE_PRIVATE).edit().putLong("last_sync_at", lastSyncAt).apply();
        } catch (Throwable ignored) {
        }
    }

    // ---------- 单号查询 ----------

    public interface Callback<T> {
        void onDone(T result, String error);
    }

    public void trackNumber(final String number, final String carrierCode, final String phoneTail, final String remark, final Callback<PackageItem> cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                TrackAggregator.Aggregated r = TrackAggregator.track(cfg, number, carrierCode, phoneTail);
                if (!r.ok) {
                    // 已有记录时仍更新错误信息
                    PackageItem existing = store.byNumber(com.qingyi.express.core.StatusMapper.cleanTrackingNumber(number));
                    if (existing != null) {
                        store.upsertFromTrack(r, phoneTail, remark, "", "");
                        notifyDataChanged();
                        if (cb != null) main.post(() -> cb.onDone(existing, r.error));
                    } else if (cb != null) {
                        main.post(() -> cb.onDone(null, r.error));
                    }
                    return;
                }
                PackageItem p = store.upsertFromTrack(r, phoneTail, remark, "", "");
                notifyDataChanged();
                if (cb != null) main.post(() -> cb.onDone(p, r.error));
            }
        });
    }

    /** 刷新单个包裹 */
    public void refreshOne(final PackageItem p, final Callback<PackageItem> cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                if (p.demo) {
                    TrackAggregator.Aggregated r = TrackAggregator.track(cfg, p.trackingNumber, null, p.phoneTail);
                    PackageItem u = store.upsertFromTrack(r, p.phoneTail, p.remark, p.accountLabel, p.title);
                    notifyDataChanged();
                    if (cb != null) main.post(() -> cb.onDone(u, r.error));
                    return;
                }
                TrackAggregator.Aggregated r = TrackAggregator.track(cfg, p.trackingNumber, p.carrierCode.isEmpty() ? null : p.carrierCode, p.phoneTail);
                PackageItem u = store.upsertFromTrack(r, p.phoneTail, p.remark, p.accountLabel, p.title);
                notifyDataChanged();
                if (cb != null) main.post(() -> cb.onDone(u, r.error));
            }
        });
    }

    // ---------- 菜鸟账号同步 ----------

    /**
     * 菜鸟商品溯源回填：列表接口里 packageItem 偶尔没有 itemPic/标题时，
     * 用 queryalltrace 按运单号补查商品名与图片（只补空字段，每轮最多 10 件，避免风控）。
     */
    /** 异步补商品图（不阻塞同步完成，补完再刷新界面） */
    private void enrichCainiaoGoodsAsync(final String cookie, final List<PackageItem> packages) {
        if (cookie == null || cookie.isEmpty() || packages == null || packages.isEmpty()) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    int n = enrichCainiaoGoods(cookie, packages);
                    if (n > 0) notifyDataChanged();
                } catch (Throwable ignored) {
                }
            }
        }, "cainiao-goods");
        t.setDaemon(true);
        t.start();
    }

    private int enrichCainiaoGoods(String cookie, List<PackageItem> packages) {
        if (cookie == null || cookie.isEmpty() || packages == null) return 0;
        int done = 0;
        for (PackageItem p : packages) {
            if (done >= 10) break;
            if (p == null || p.trackingNumber == null || p.trackingNumber.isEmpty()) continue;
            if (!p.title.isEmpty() && !p.imageUrl.isEmpty()) continue;
            PackageItem saved = store.byNumber(p.trackingNumber);
            if (saved != null && !saved.title.isEmpty() && !saved.imageUrl.isEmpty()) continue;
            CainiaoClient.GoodsInfo g = CainiaoClient.queryGoods(cookie, p.trackingNumber);
            if (g != null && (!g.name.isEmpty() || !g.imageUrl.isEmpty())) {
                PackageItem target = saved != null ? saved : p;
                store.updateGoods(target.id, g.name, g.imageUrl);
                done++;
            }
            try {
                Thread.sleep(CainiaoClient.fastModeForTest ? 5 : 250);
            } catch (InterruptedException ignored) {
            }
        }
        return done;
    }

    /**
     * 菜鸟同步后处理"已取走但接口没给终态"的包裹：
     * 之前在驿站待取（PICKUP）且来自菜鸟的包裹，如果这次列表里没出现、驿站待取列表里也没有，
     * 说明已被取走 → 置为已签收并清掉取件码（列表里出现但状态为 SIGNED 的由 CainiaoClient 直接判为已签收）。
     */
    private void markCainiaoPickedUp(CainiaoClient.SyncResult res) {
        if (res == null || !res.ok) return;
        // 列表分页不完整时，未出现的包裹可能只是没拉到，不能据此判"已取走"
        if (!res.listComplete) return;
        java.util.Set<String> inList = new java.util.HashSet<>();
        for (String n : res.seenInList) inList.add(n.toUpperCase());
        java.util.Set<String> pending = new java.util.HashSet<>();
        for (String n : res.stationPending) pending.add(n.toUpperCase());
        for (PackageItem p : store.visiblePackages()) {
            if (!p.fromCainiao) continue;
            if (!"cainiao".equals(p.channel)) continue;
            if (p.status != Status.PICKUP) continue;
            String num = p.trackingNumber.toUpperCase();
            if (inList.contains(num) || pending.contains(num)) continue;
            // 驿站接口失败时无法判断"驿站里是否还在"：只处理菜鸟列表接口本身给出终态的情况，
            // 列表里没出现的驿站直投件保持原状，避免把待取件误标成已取走
            if (!res.pdsOk) continue;
            store.markPickedUp(p.trackingNumber, "包裹已取件");
        }
    }

    public void syncCainiao(final Callback<CainiaoClient.SyncResult> cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                if (cfg.cainiaoCookie.isEmpty()) {
                    CainiaoClient.SyncResult res = new CainiaoClient.SyncResult();
                    res.error = "尚未登录菜鸟/淘宝账号";
                    if (cb != null) main.post(() -> cb.onDone(res, res.error));
                    return;
                }
                String label = cfg.cainiaoAccount.isEmpty() ? "我" : cfg.cainiaoAccount;
                CainiaoClient.SyncResult res = CainiaoClient.syncAll(cfg.cainiaoCookie, label, true);
                if (res.ok) {
                    store.beginBatch();
                    try {
                        for (PackageItem p : res.packages) store.upsertFromCainiao(p);
                        markCainiaoPickedUp(res);
                    } finally {
                        store.endBatch();
                    }
                    enrichCainiaoGoodsAsync(cfg.cainiaoCookie, res.packages);
                    lastSyncExpired = false;
                    lastSyncOk = true;
                    lastSyncMessage = "同步成功：" + res.packages.size() + " 件包裹";
                } else {
                    lastSyncExpired = res.expired;
                    lastSyncOk = false;
                    lastSyncMessage = res.error;
                }
                markSynced();
                notifyDataChanged();
                if (cb != null) main.post(() -> cb.onDone(res, res.ok ? null : res.error));
            }
        });
    }

    // ---------- 渠道同步：丰巢 / 京东 / 拼多多 ----------

    /** 把丰巢在柜件转成 PackageItem 并入库 */
    private int applyFengchao(FengchaoClient.WaitPickResult res) {
        Config cfg = store.getConfig();
        int n = 0;
        store.beginBatch();
        try {
        for (FengchaoClient.Pick pick : res.picks) {
            PackageItem p = new PackageItem();
            p.trackingNumber = pick.expressId.toUpperCase();
            p.carrierName = pick.companyName.isEmpty() ? "丰巢" : pick.companyName;
            p.carrierCode = com.qingyi.express.core.Carriers.codeByName(p.carrierName);
            if (!p.carrierCode.isEmpty()) p.carrierName = com.qingyi.express.core.Carriers.nameOf(p.carrierCode);
            p.status = Status.PICKUP;
            p.source = "fengchao";
            p.sourceLabel = "丰巢";
            p.fromCainiao = true;
            p.channel = "fengchao";
            p.accountLabel = cfg.fengchaoMobile.isEmpty() ? "" : maskMobile(cfg.fengchaoMobile);
            p.pickupCode = pick.code;
            p.pickupCodeState = pick.code.isEmpty() ? "openBox" : "ok";
            p.stationName = (pick.cabinetCode.isEmpty() ? "丰巢快递柜" : pick.cabinetCode) + (pick.location.isEmpty() ? "" : " · " + pick.location);
            p.stationPhone = "";
            p.stationHours = "";
            p.fcBoxId = pick.boxId;
            p.title = pick.companyName.isEmpty() ? "丰巢在柜包裹" : "";
            p.stationInAt = com.qingyi.express.core.StatusMapper.parseTime(pick.sendTm);
            List<com.qingyi.express.core.Model.TrackEvent> events = new ArrayList<>();
            String desc = "快件已存入丰巢快递柜" + (pick.cabinetCode.isEmpty() ? "" : "【" + pick.cabinetCode + "】") + (pick.location.isEmpty() ? "" : " " + pick.location) + (pick.code.isEmpty() ? "" : "，取件码 " + pick.code);
            events.add(new com.qingyi.express.core.Model.TrackEvent(pick.sendTm, desc, null));
            p.events = com.qingyi.express.core.StatusMapper.normalizeEvents(events);
            p.fetchedAt = Store.nowIso();
            p.updatedAt = p.fetchedAt;
            store.upsertFromChannel(p, "fengchao", "丰巢");
            n++;
        }
        } finally {
            store.endBatch();
        }
        return n;
    }

    private static String maskMobile(String m) {
        if (m == null || m.length() < 7) return m == null ? "" : m;
        return m.substring(0, 3) + "****" + m.substring(m.length() - 4);
    }

    public interface FengchaoLoginCallback {
        void onDone(boolean ok, String message);
    }

    /** 丰巢第 1 步：发送短信验证码 */
    public void fengchaoSendCode(final String mobile, final FengchaoLoginCallback cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                FengchaoClient.SendCodeResult r = FengchaoClient.sendCode(mobile, null);
                if (r.ok && r.pending != null) {
                    Config cfg = store.getConfig();
                    cfg.fengchaoMobile = mobile;
                    // 暂存待签名参数到内存（不落盘）
                    pendingFc = r.pending;
                    store.saveConfig(cfg);
                    main.post(() -> cb.onDone(true, "验证码已发送"));
                } else {
                    main.post(() -> cb.onDone(false, r.error));
                }
            }
        });
    }

    private volatile FengchaoClient.Pending pendingFc;

    /** 丰巢第 2 步：验证码登录并同步在柜件 */
    public void fengchaoLogin(final String code, final FengchaoLoginCallback cb) {
        final FengchaoClient.Pending pend = pendingFc;
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                if (pend == null || pend.pubKey.isEmpty()) {
                    main.post(() -> cb.onDone(false, "请先获取验证码"));
                    return;
                }
                FengchaoClient.LoginResult lr = FengchaoClient.login(cfg.fengchaoMobile, code, pend);
                if (!lr.ok) {
                    main.post(() -> cb.onDone(false, lr.error));
                    return;
                }
                cfg.fengchaoToken = lr.token;
                cfg.fengchaoFlag = lr.flag;
                cfg.fengchaoUauth = lr.uauth;
                store.saveConfig(cfg);
                FengchaoClient.WaitPickResult wr = FengchaoClient.queryWaitPick(lr.token, lr.flag, lr.uauth);
                if (!wr.ok) {
                    main.post(() -> cb.onDone(false, wr.error));
                    return;
                }
                int n = applyFengchao(wr);
                notifyDataChanged();
                main.post(() -> cb.onDone(true, "丰巢登录成功，在柜 " + n + " 件"));
            }
        });
    }

    /** 同步丰巢在柜件（已登录时） */
    public int syncFengchaoNow() {
        Config cfg = store.getConfig();
        if (cfg.fengchaoToken.isEmpty()) return -1;
        FengchaoClient.WaitPickResult wr = FengchaoClient.queryWaitPick(cfg.fengchaoToken, cfg.fengchaoFlag, cfg.fengchaoUauth);
        if (wr.expired) {
            cfg.fengchaoToken = "";
            store.saveConfig(cfg);
            lastSyncExpired = true;
            return -2;
        }
        if (!wr.ok) return -1;
        int n = applyFengchao(wr);
        // 在柜列表里消失的丰巢待取件 → 已被取走：置为已签收并清掉取件码
        java.util.Set<String> nowIn = new java.util.HashSet<>();
        for (FengchaoClient.Pick pick : wr.picks) nowIn.add(pick.expressId.toUpperCase());
        for (PackageItem p : store.visiblePackages()) {
            if (!"fengchao".equals(p.channel)) continue;
            if (p.status != Status.PICKUP) continue;
            if (nowIn.contains(p.trackingNumber.toUpperCase())) continue;
            store.markPickedUp(p.trackingNumber, "已从丰巢取出");
        }
        return n;
    }

    public interface ChannelLoginCallback {
        void onDone(boolean ok, String message);
    }

    /** 京东 / 拼多多：从订单页收割到的运单/取件码文本入库 */
    public int applyHarvestedOrders(String channelId, String channelLabel, List<PackageItem> items) {
        int n = 0;
        for (PackageItem p : items) {
            if (p.trackingNumber.isEmpty() && p.pickupCode.isEmpty()) continue;
            p.source = channelId;
            p.sourceLabel = channelLabel;
            p.fromCainiao = true;
            p.channel = channelId;
            if (p.fetchedAt.isEmpty()) p.fetchedAt = Store.nowIso();
            if (p.updatedAt.isEmpty()) p.updatedAt = p.fetchedAt;
            if (p.trackingNumber.isEmpty()) {
                // 只有取件码没有单号：用取件码作为临时键
                p.trackingNumber = ("CODE-" + p.pickupCode).toUpperCase();
            }
            store.upsertFromChannel(p, channelId, channelLabel);
            n++;
        }
        notifyDataChanged();
        return n;
    }

    /** 同步拼多多：订单列表（内嵌 rawData）+ 驿站取件码 */
    public int syncPddNow() {
        Config cfg = store.getConfig();
        if (cfg.pddCookie == null || cfg.pddCookie.isEmpty()) return -1;
        PddClient.FetchResult fr = PddClient.fetchOrders(cfg.pddCookie);
        if (!fr.ok) {
            if (fr.expired) {
                cfg.pddCookie = "";
                store.saveConfig(cfg);
                lastSyncExpired = true;
            }
            return fr.expired ? -2 : -1;
        }
        // 驿站取件码（可选增强）：接口失败时不能据此判断"驿站里已没有该件"
        Map<String, String[]> codes = new LinkedHashMap<>();
        boolean stationOk = false;
        try {
            codes = PddClient.fetchStationCodes(cfg.pddCookie);
            stationOk = true;
        } catch (Exception ignored) {
        }
        int n = 0;
        store.beginBatch();
        try {
        for (PackageItem p : fr.items) {
            String[] sc = codes.get(p.trackingNumber);
            if (sc != null) {
                if (!sc[0].isEmpty()) {
                    p.pickupCode = sc[0];
                    p.pickupCodeState = "ok";
                    p.status = Status.PICKUP;
                }
                if (!sc[1].isEmpty()) p.stationName = sc[1];
            }
            store.upsertFromChannel(p, "pdd", "拼多多");
            n++;
        }
        // 驿站里存在但订单列表没有的包裹（补入）
        for (Map.Entry<String, String[]> e : codes.entrySet()) {
            String tracking = e.getKey();
            if (store.byNumber(tracking) != null) continue;
            PackageItem p = new PackageItem();
            p.trackingNumber = tracking;
            p.carrierName = "拼多多快递";
            p.status = e.getValue()[0].isEmpty() ? Status.IN_TRANSIT : Status.PICKUP;
            p.pickupCode = e.getValue()[0];
            p.pickupCodeState = p.pickupCode.isEmpty() ? "" : "ok";
            p.stationName = e.getValue()[1];
            p.title = "拼多多驿站包裹";
            p.source = "pdd";
            p.sourceLabel = "拼多多";
            p.fromCainiao = true;
            p.channel = "pdd";
            p.accountLabel = "拼多多";
            p.fetchedAt = Store.nowIso();
            p.updatedAt = p.fetchedAt;
            store.upsertFromChannel(p, "pdd", "拼多多");
            n++;
        }
        // 已取件检测：之前在驿站待取、这次既不在订单列表也不在驿站待取列表里的拼多多包裹 → 已取走
        // 仅在订单列表完整（fr.ok）且驿站接口成功时判断，避免接口抖动导致误标
        if (stationOk) {
            java.util.Set<String> stillThere = new java.util.HashSet<>();
            for (PackageItem p : fr.items) stillThere.add(p.trackingNumber.toUpperCase());
            for (String k : codes.keySet()) stillThere.add(k.toUpperCase());
            for (PackageItem p : store.visiblePackages()) {
                if (!"pdd".equals(p.channel)) continue;
                if (p.status != Status.PICKUP) continue;
                if (stillThere.contains(p.trackingNumber.toUpperCase())) continue;
                store.markPickedUp(p.trackingNumber, "包裹已取件");
            }
        }
        } finally {
            store.endBatch();
        }
        return n;
    }

    /**
     * 京东同步：京东订单列表接口带 h5st 动态签名，纯 HTTP 无法自算，
     * 需要 WebView 打开 order.jd.com 提取（渠道页「立即同步京东」按钮触发）。
     * 这里仅做登录态检查，返回 -2 表示需在渠道页 WebView 同步。
     */
    public int syncJdNow() {
        Config cfg = store.getConfig();
        if (cfg.jdCookie == null || cfg.jdCookie.isEmpty()) return -1;
        lastSyncError = "京东订单需在渠道页通过内置浏览器提取（带动态签名）";
        return -2;
    }

    /** 拼多多扫码登录成功后：保存 Cookie 并立即同步 */
    public void pddFinishLogin(final String cookie, final ChannelLoginCallback cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                cfg.pddCookie = cookie;
                cfg.pddAccount = "拼多多";
                store.saveConfig(cfg);
                final int n = syncPddNow();
                notifyDataChanged();
                if (n < 0) {
                    final String err = lastSyncMessage.isEmpty() ? "拼多多同步失败，请重试" : lastSyncMessage;
                    main.post(() -> cb.onDone(false, err));
                } else {
                    main.post(() -> cb.onDone(true, "拼多多同步成功，" + n + " 条"));
                }
            }
        });
    }

    // ---------- 全量同步（多源并发：菜鸟 / 丰巢 / 拼多多 / 京东 + 在途轨迹刷新） ----------

    /** 单个渠道的同步结果 */
    private static final class ChannelOutcome {
        boolean ok;
        boolean expired;
        String name = "";
        String message = "";
        long ms;
    }

    /** 最近一次同步各环节耗时（毫秒），用于界面显示与排查慢在哪 */
    private volatile String lastSyncTiming = "";

    public String lastSyncTiming() {
        return lastSyncTiming;
    }

    public void syncAll(final Callback<String> cb) {
        if (syncing) {
            if (cb != null) main.post(() -> cb.onDone(null, "正在同步中"));
            return;
        }
        syncing = true;
        syncState = "syncing";
        lastSyncError = "";
        notifyDataChanged();
        net.execute(new Runnable() {
            @Override
            public void run() {
                final Config cfg = store.getConfig();
                final boolean hasCainiao = cfg.cainiaoEnabled && !cfg.cainiaoCookie.isEmpty();
                final boolean hasFengchao = cfg.fengchaoToken != null && !cfg.fengchaoToken.isEmpty();
                final boolean hasPdd = cfg.pddCookie != null && !cfg.pddCookie.isEmpty();
                // 后台/定时同步时显示渠道级进度通知（前台静默，避免打扰）
                final boolean showProgress = !isAppForeground() && cfg.notifyEnabled;
                final StringBuilder progress = new StringBuilder();
                if (showProgress) Notifier.syncProgress(QingYiApp.this, "正在同步…", true);

                // 多源并发：每个渠道一个线程，同时开跑（复用共享线程池，避免每次同步新建/销毁线程耗电）
                ExecutorService pool = syncPool();
                List<java.util.concurrent.Future<ChannelOutcome>> futures = new ArrayList<>();
                if (hasCainiao) {
                    futures.add(pool.submit(() -> {
                        ChannelOutcome o = new ChannelOutcome();
                        o.name = "菜鸟";
                        long t0 = System.currentTimeMillis();
                        try {
                            String label = cfg.cainiaoAccount.isEmpty() ? "我" : cfg.cainiaoAccount;
                            CainiaoClient.SyncResult res = CainiaoClient.syncAll(cfg.cainiaoCookie, label, true);
                            if (res.ok) {
                                store.beginBatch();
                                try {
                                    for (PackageItem p : res.packages) store.upsertFromCainiao(p);
                                    markCainiaoPickedUp(res);
                                } finally {
                                    store.endBatch();
                                }
                                notifyDataChanged();
                                enrichCainiaoGoodsAsync(cfg.cainiaoCookie, res.packages);
                                o.ok = true;
                                o.message = "菜鸟 " + res.packages.size() + " 件";
                                if (showProgress) Notifier.syncProgress(QingYiApp.this, progressText(progress, "菜鸟 ✓ " + res.packages.size() + " 件"), true);
                            } else {
                                o.expired = res.expired;
                                o.message = res.error;
                            }
                        } catch (Exception e) {
                            o.message = "菜鸟同步异常";
                        }
                        o.ms = System.currentTimeMillis() - t0;
                        return o;
                    }));
                }
                if (hasFengchao) {
                    futures.add(pool.submit(() -> {
                        ChannelOutcome o = new ChannelOutcome();
                        o.name = "丰巢";
                        long t0 = System.currentTimeMillis();
                        try {
                            int n = syncFengchaoNow();
                            if (n >= 0) {
                                notifyDataChanged();
                                o.ok = true;
                                o.message = "丰巢 " + n + " 件在柜";
                                if (showProgress) Notifier.syncProgress(QingYiApp.this, progressText(progress, "丰巢 ✓ " + n + " 件"), true);
                            }
                        } catch (Exception ignored) {
                        }
                        o.ms = System.currentTimeMillis() - t0;
                        return o;
                    }));
                }
                if (hasPdd) {
                    futures.add(pool.submit(() -> {
                        ChannelOutcome o = new ChannelOutcome();
                        o.name = "拼多多";
                        long t0 = System.currentTimeMillis();
                        try {
                            int n = syncPddNow();
                            if (n >= 0) {
                                notifyDataChanged();
                                o.ok = true;
                                o.message = "拼多多 " + n + " 条";
                                if (showProgress) Notifier.syncProgress(QingYiApp.this, progressText(progress, "拼多多 ✓ " + n + " 条"), true);
                            }
                        } catch (Exception ignored) {
                        }
                        o.ms = System.currentTimeMillis() - t0;
                        return o;
                    }));
                }

                // 先收集渠道结果（不阻塞 UI），同时刷新在途轨迹（也并发）
                StringBuilder msg = new StringBuilder();
                StringBuilder timing = new StringBuilder();
                boolean okAny = false;
                boolean expiredAny = false;
                List<String> errors = new ArrayList<>();
                for (java.util.concurrent.Future<ChannelOutcome> f : futures) {
                    try {
                        ChannelOutcome o = f.get();
                        String name = o.name;
                        if (o.ok) {
                            okAny = true;
                            if (msg.length() > 0) msg.append("，");
                            msg.append(o.message);
                        } else if (o.expired) {
                            expiredAny = true;
                            if (!o.message.isEmpty()) errors.add(o.message);
                        } else if (!o.message.isEmpty()) {
                            errors.add(o.message);
                        }
                        if (!name.isEmpty()) {
                            if (timing.length() > 0) timing.append(" · ");
                            timing.append(name).append(' ').append(o.ms).append("ms");
                        }
                    } catch (Exception ignored) {
                    }
                }

                if (msg.length() == 0 && !errors.isEmpty()) msg.append(errors.get(0));
                lastSyncExpired = expiredAny;
                lastSyncOk = okAny;
                lastSyncError = errors.isEmpty() ? "" : errors.get(0);
                lastSyncMessage = msg.length() == 0 ? "没有可同步的账号或包裹" : msg.toString();
                lastSyncTiming = timing.length() == 0 ? "" : timing.toString();
                syncState = !errors.isEmpty() ? (okAny ? "partial" : "done") : "done";
                if (!errors.isEmpty() && !okAny) syncState = "partial";
                markSynced();
                syncing = false;
                if (showProgress) Notifier.cancelSync(QingYiApp.this);
                notifyDataChanged();
                final String out = lastSyncMessage;
                final boolean okFinal = okAny;
                if (cb != null) main.post(() -> cb.onDone(out, okFinal ? null : out));

                // 3) 在途轨迹刷新放到后台，不阻塞"同步完成"（多路并发，完成后追加耗时并刷新界面）
                final Config cfgFinal = cfg;
                Thread trackThread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            refreshTransitTracks(cfgFinal);
                        } catch (Throwable ignored) {
                        }
                    }
                }, "track-refresh");
                trackThread.setDaemon(true);
                trackThread.start();
            }
        });
    }

    private static String progressText(StringBuilder sb, String line) {
        if (sb.length() > 0) sb.append(" · ");
        sb.append(line);
        return sb.toString();
    }

    /** App 是否在前台（Activity 可见） */
    private boolean isAppForeground() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return true;
            java.util.List<android.app.ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return true;
            for (android.app.ActivityManager.RunningAppProcessInfo pi : procs) {
                if (pi.processName.equals(getPackageName())) {
                    return pi.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
                }
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** 并发刷新在途包裹轨迹（最多 6 路），完成后把耗时追加到 lastSyncTiming 并刷新界面 */
    private void refreshTransitTracks(final Config cfg) {
        List<PackageItem> all = store.allPackages();
        final List<PackageItem> toRefresh = new ArrayList<>();
        long nowMs = System.currentTimeMillis();
        for (PackageItem p : all) {
            if (p.hidden || p.demo || p.archived) continue;
            if (p.status == Status.DELIVERED || p.status == Status.RETURNED) continue;
            // 菜鸟已给完整状态的待取件，不必再逐个查公共源（省请求）
            if (p.fromCainiao && p.status == Status.PICKUP) continue;
            // 增量刷新：10 分钟内刚查过的在途包裹不重复查（省请求、避免风控）
            long fetched = com.qingyi.express.core.StatusMapper.parseTime(p.fetchedAt);
            if (fetched > 0 && nowMs - fetched < 10L * 60_000L && !p.events.isEmpty()) continue;
            toRefresh.add(p);
        }
        if (toRefresh.isEmpty()) return;
        // 省电：每轮最多刷新 12 件，超出留到下一轮（避免一次同步几十个公共源请求）
        if (toRefresh.size() > 12) {
            java.util.Collections.sort(toRefresh, new java.util.Comparator<PackageItem>() {
                @Override
                public int compare(PackageItem a, PackageItem b) {
                    return (a.fetchedAt == null ? "" : a.fetchedAt).compareTo(b.fetchedAt == null ? "" : b.fetchedAt);
                }
            });
            toRefresh.subList(12, toRefresh.size()).clear();
        }
        long t0 = System.currentTimeMillis();
        int refreshed = 0, failed = 0;
        ExecutorService trackPool = syncPool();
        List<java.util.concurrent.Future<Boolean>> tf = new ArrayList<>();
        for (final PackageItem p : toRefresh) {
            tf.add(trackPool.submit(() -> {
                try {
                    TrackAggregator.Aggregated r = TrackAggregator.track(cfg, p.trackingNumber, p.carrierCode.isEmpty() ? null : p.carrierCode, p.phoneTail);
                    store.upsertFromTrack(r, p.phoneTail, p.remark, p.accountLabel, p.title);
                    return r.ok;
                } catch (Exception e) {
                    return false;
                }
            }));
        }
        for (java.util.concurrent.Future<Boolean> f : tf) {
            try {
                if (f.get()) refreshed++;
                else failed++;
            } catch (Exception ignored) {
                failed++;
            }
        }
        long ms = System.currentTimeMillis() - t0;
        String t = lastSyncTiming;
        if (t.length() > 0) t += " · ";
        t += "轨迹 " + ms + "ms(" + toRefresh.size() + "件)";
        lastSyncTiming = t;
        if (refreshed > 0) {
            lastSyncOk = true;
            if (failed > 0) lastSyncMessage = lastSyncMessage + "，刷新 " + refreshed + " 件（" + failed + " 件未更新）";
            else lastSyncMessage = lastSyncMessage + "，刷新 " + refreshed + " 件";
        }
        notifyDataChanged();
    }

    // ---------- 通知/短信自动捕获 ----------

    /**
     * 从通知/短信/分享文本中自动识别并入库。
     * @return 处理结果描述（用于日志/调试）
     */
    public String captureFromText(final String rawText, final String sourceLabel, final String accountLabel) {
        if (rawText == null || rawText.trim().isEmpty()) return "";
        Config cfg = store.getConfig();
        if (!TextParser.looksLikeLogistics(rawText)) return "";
        TextParser.Parsed parsed = TextParser.parse(rawText);
        boolean hasNumber = !parsed.trackingNumber.isEmpty();
        boolean hasCode = !parsed.pickupCode.isEmpty();
        if (!hasNumber && !hasCode) return "";
        // 无单号但有取件码：仅当能匹配到已有包裹时才入库
        if (!hasNumber && hasCode && store.findByPickupCode(parsed.pickupCode) == null) return "";
        String title = TextParser.defaultTitle(parsed);
        PackageItem p = store.upsertFromCapture(parsed, rawText, sourceLabel, accountLabel, title);
        if (p == null) return "";
        store.addCapture(sourceLabel, rawText, p.trackingNumber);
        notifyDataChanged();
        // 有新单号且尚未有轨迹时，后台补查一次轨迹
        if (hasNumber && (p.events.isEmpty() || p.status == Status.PENDING)) {
            net.execute(new Runnable() {
                @Override
                public void run() {
                    if (p.demo) return;
                    Config c = store.getConfig();
                    TrackAggregator.Aggregated r = TrackAggregator.track(c, p.trackingNumber, p.carrierCode.isEmpty() ? null : p.carrierCode, p.phoneTail);
                    if (r.ok && !r.events.isEmpty()) {
                        store.upsertFromTrack(r, p.phoneTail, p.remark, p.accountLabel, p.title);
                        notifyDataChanged();
                    }
                }
            });
        }
        return p.trackingNumber + "|" + p.status.key;
    }

    /** 自动捕获记录条数（首页展示"自动识别已捕获 N 条"） */
    public int captureCount() {
        try {
            return store.captureLog().size();
        } catch (Throwable e) {
            return 0;
        }
    }

    public void captureFromTextAsync(final String rawText, final String sourceLabel, final String accountLabel) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    captureFromText(rawText, sourceLabel, accountLabel);
                } catch (Exception ignored) {
                }
            }
        });
    }

    /** 手动识别并添加（单号或整段文本） */
    public void addFromText(final String text, final String remark, final Callback<List<PackageItem>> cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                List<TextParser.Parsed> items = TextParser.parseAll(text);
                if (items.isEmpty()) {
                    // 尝试当作纯单号处理
                    String num = com.qingyi.express.core.StatusMapper.cleanTrackingNumber(text);
                    if (com.qingyi.express.core.StatusMapper.isValidTrackingNumber(num)) {
                        TextParser.Parsed p = new TextParser.Parsed();
                        p.trackingNumber = num;
                        items.add(p);
                    }
                }
                if (items.isEmpty()) {
                    if (cb != null) main.post(() -> cb.onDone(null, "没有识别到有效的快递单号"));
                    return;
                }
                List<PackageItem> added = new ArrayList<>();
                List<String> errors = new ArrayList<>();
                for (TextParser.Parsed it : items) {
                    String code = it.carrierCode;
                    if (code.isEmpty()) {
                        List<Detector.Candidate> cands = Detector.detect(cfg, it.trackingNumber);
                        if (!cands.isEmpty() && cands.get(0).confidence >= 0.6) code = cands.get(0).carrierCode;
                    }
                    TrackAggregator.Aggregated r = TrackAggregator.track(cfg, it.trackingNumber, code.isEmpty() ? null : code, it.phoneTail);
                    if (!r.ok) {
                        errors.add(r.error);
                        continue;
                    }
                    PackageItem p = store.upsertFromTrack(r, it.phoneTail, remark, "", TextParser.defaultTitle(it));
                    // 文本里带取件码/驿站/状态时合并
                    if (!it.pickupCode.isEmpty() || it.isPickup) {
                        store.upsertFromCapture(it, text, "手动识别", "", TextParser.defaultTitle(it));
                        p = store.byNumber(it.trackingNumber);
                    }
                    if (p != null) added.add(p);
                }
                notifyDataChanged();
                final List<PackageItem> out = added;
                final String err = errors.isEmpty() ? null : errors.get(0);
                if (cb != null) main.post(() -> cb.onDone(out, out.isEmpty() ? (err == null ? "查询失败" : err) : null));
            }
        });
    }

    // ---------- 提醒 ----------

    public void markAlertsRead(final List<String> ids) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                store.markAlertsRead(ids);
                notifyDataChanged();
            }
        });
    }

    private volatile String lastSchedKey = "";

    public void saveConfig(final Config c) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                store.saveConfig(c);
                // 只有刷新开关/间隔变了才重排定时任务，其他配置保存不重置计时（省电、避免频繁唤醒）
                String key = c.autoRefreshEnabled + "|" + c.autoRefreshMinutes;
                if (!key.equals(lastSchedKey)) {
                    lastSchedKey = key;
                    AlarmScheduler.reschedule(QingYiApp.this);
                }
                notifyDataChanged();
            }
        });
    }

    public String carrierPhone(String code) {
        Model.Carrier c = Carriers.byCode(code);
        return c == null ? "" : c.phone;
    }
}
