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
import com.qingyi.express.core.XiaomiExpressClient;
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
    private volatile boolean syncing;
    private volatile long lastSyncAt;
    private volatile String lastSyncMessage = "";
    private volatile boolean lastSyncOk;
    private volatile boolean lastSyncExpired;
    private final List<Runnable> listeners = new ArrayList<>();

    public interface ChangeListener {
        void onDataChanged();
    }

    public static QingYiApp get() {
        return instance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        main = new Handler(Looper.getMainLooper());
        io = Executors.newSingleThreadExecutor();
        net = Executors.newFixedThreadPool(2);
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

    public void notifyDataChanged() {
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
                    for (PackageItem p : res.packages) store.upsertFromCainiao(p);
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

    // ---------- 渠道同步：丰巢 / 小米快递 / 京东 / 拼多多 ----------

    /** 把丰巢在柜件转成 PackageItem 并入库 */
    private int applyFengchao(FengchaoClient.WaitPickResult res) {
        Config cfg = store.getConfig();
        int n = 0;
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
        return n;
    }

    public interface XiaomiLoginCallback {
        void onDone(boolean ok, String message);
    }

    /** 小米快递：用网页登录态换取 serviceToken，并按手机号拉取列表 */
    public void xiaomiFinishLogin(final String userId, final String passToken, final String deviceId, final String phones, final XiaomiLoginCallback cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                XiaomiExpressClient.TokenResult tr = XiaomiExpressClient.mintToken(userId, passToken, deviceId);
                if (!tr.ok) {
                    main.post(() -> cb.onDone(false, tr.error));
                    return;
                }
                Config cfg = store.getConfig();
                cfg.xiaomiUserId = userId;
                cfg.xiaomiPassToken = passToken;
                cfg.xiaomiDeviceId = deviceId;
                cfg.xiaomiServiceToken = tr.serviceToken;
                cfg.xiaomiPhones = phones;
                store.saveConfig(cfg);
                List<String> list = new ArrayList<>();
                for (String p : phones.split("[,，\s]+")) {
                    String d = p.replaceAll("\\D", "");
                    if (d.length() == 11) list.add(d);
                }
                XiaomiExpressClient.ListResult lr = XiaomiExpressClient.fetchList(tr.serviceToken, tr.cUserId.isEmpty() ? userId : tr.cUserId, list);
                if (!lr.ok) {
                    main.post(() -> cb.onDone(false, lr.error));
                    return;
                }
                int n = applyXiaomi(lr);
                notifyDataChanged();
                main.post(() -> cb.onDone(true, "小米快递同步成功，" + n + " 条"));
            }
        });
    }

    /** 小米快递：扫码授权成功后直接保存 serviceToken 并按手机号拉取列表 */
    public void xiaomiFinishQr(final String serviceToken, final String cUserId, final String phones, final XiaomiLoginCallback cb) {
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                cfg.xiaomiUserId = cUserId;
                cfg.xiaomiPassToken = "";
                cfg.xiaomiDeviceId = "";
                cfg.xiaomiServiceToken = serviceToken;
                cfg.xiaomiPhones = phones;
                store.saveConfig(cfg);
                List<String> list = new ArrayList<>();
                for (String p : phones.split("[,，\\s]+")) {
                    String d = p.replaceAll("\\D", "");
                    if (d.length() == 11) list.add(d);
                }
                XiaomiExpressClient.ListResult lr = XiaomiExpressClient.fetchList(serviceToken, cUserId, list);
                if (!lr.ok) {
                    main.post(() -> cb.onDone(false, lr.error));
                    return;
                }
                int n = applyXiaomi(lr);
                notifyDataChanged();
                main.post(() -> cb.onDone(true, "小米快递同步成功，" + n + " 条"));
            }
        });
    }

    private int applyXiaomi(XiaomiExpressClient.ListResult lr) {
        int n = 0;
        for (XiaomiExpressClient.MiItem m : lr.items) {
            if (m.mailNo.isEmpty()) continue;
            PackageItem p = new PackageItem();
            p.trackingNumber = m.mailNo.toUpperCase();
            p.carrierName = m.cpName.isEmpty() ? "未知承运商" : m.cpName;
            p.carrierCode = com.qingyi.express.core.Carriers.codeByName(m.cpName);
            if (!p.carrierCode.isEmpty()) p.carrierName = com.qingyi.express.core.Carriers.nameOf(p.carrierCode);
            // 轨迹：details[] 为 {time, desc}；stateNum 语义：107 完成 / 105 派送 / 106 待取 / 103 待发货 / 104 运输
            List<com.qingyi.express.core.Model.TrackEvent> events = new ArrayList<>();
            for (String[] d : m.details) {
                if (d.length >= 2 && !d[1].isEmpty()) events.add(new com.qingyi.express.core.Model.TrackEvent(d[0], d[1], null));
            }
            p.events = com.qingyi.express.core.StatusMapper.normalizeEvents(events);
            String pickup = m.pickupCode;
            if (pickup.isEmpty()) {
                // 从最新轨迹文本里提取取件码
                String text = m.details.isEmpty() ? m.stateDesc : m.details.get(0)[1];
                pickup = extractPickupCode(text);
            }
            boolean hasCode = !pickup.isEmpty();
            com.qingyi.express.core.Model.Status st;
            if (m.stateNum == 107) st = com.qingyi.express.core.Model.Status.DELIVERED;
            else if (hasCode || m.stateNum == 106) st = com.qingyi.express.core.Model.Status.PICKUP;
            else if (m.stateNum == 105) st = com.qingyi.express.core.Model.Status.OUT_FOR_DELIVERY;
            else if (m.stateNum == 103) st = com.qingyi.express.core.Model.Status.PICKED_UP;
            else {
                st = com.qingyi.express.core.StatusMapper.inferStatusFromText(m.stateDesc);
                if (st == null) st = com.qingyi.express.core.Model.Status.IN_TRANSIT;
                if (st == com.qingyi.express.core.Model.Status.DELIVERED && m.stateNum != 107) st = com.qingyi.express.core.Model.Status.IN_TRANSIT;
            }
            p.status = st;
            p.source = "xiaomi";
            p.sourceLabel = "小米快递";
            p.fromCainiao = true;
            p.channel = "xiaomi";
            p.accountLabel = "小米";
            p.pickupCode = pickup;
            p.pickupCodeState = hasCode ? "ok" : "";
            p.stationName = m.stationName;
            p.title = m.productName.isEmpty() ? m.cpName : m.productName;
            p.imageUrl = m.iconUrl;
            p.stationInAt = com.qingyi.express.core.StatusMapper.parseTime(m.logisticsUpdateTime);
            p.fetchedAt = Store.nowIso();
            p.updatedAt = p.fetchedAt;
            store.upsertFromChannel(p, "xiaomi", "小米快递");
            n++;
        }
        return n;
    }

    private static String extractPickupCode(String text) {
        if (text == null || text.isEmpty()) return "";
        java.util.regex.Matcher mm = java.util.regex.Pattern.compile("(?:取件码|取货码|提货码|自提码)[：:\\s]*([A-Za-z0-9][A-Za-z0-9-]{1,12})").matcher(text);
        if (mm.find()) return mm.group(1).toUpperCase();
        return "";
    }

    private volatile String lastXiaomiError = "";

    public String lastXiaomiError() {
        return lastXiaomiError;
    }

    /** 同步小米快递（已有登录态时；serviceToken 过期会用 passToken 自动重换） */
    public int syncXiaomiNow() {
        lastXiaomiError = "";
        Config cfg = store.getConfig();
        if (cfg.xiaomiUserId.isEmpty() || cfg.xiaomiServiceToken.isEmpty()) return -1;
        List<String> list = new ArrayList<>();
        for (String p : cfg.xiaomiPhones.split("[,，\s]+")) {
            String d = p.replaceAll("\\D", "");
            if (d.length() == 11) list.add(d);
        }
        XiaomiExpressClient.ListResult lr = XiaomiExpressClient.fetchList(cfg.xiaomiServiceToken, cfg.xiaomiUserId, list);
        if ((lr.tokenExpired || !lr.ok) && cfg.xiaomiPassToken != null && !cfg.xiaomiPassToken.isEmpty()) {
            XiaomiExpressClient.TokenResult tr = XiaomiExpressClient.mintToken(cfg.xiaomiUserId, cfg.xiaomiPassToken, cfg.xiaomiDeviceId);
            if (tr.ok) {
                cfg.xiaomiServiceToken = tr.serviceToken;
                store.saveConfig(cfg);
                lr = XiaomiExpressClient.fetchList(tr.serviceToken, tr.cUserId.isEmpty() ? cfg.xiaomiUserId : tr.cUserId, list);
            }
        }
        if (!lr.ok) {
            lastXiaomiError = lr.error == null ? "" : lr.error;
            return -1;
        }
        return applyXiaomi(lr);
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
        // 驿站取件码（可选增强）
        Map<String, String[]> codes = new LinkedHashMap<>();
        try {
            codes = PddClient.fetchStationCodes(cfg.pddCookie);
        } catch (Exception ignored) {
        }
        int n = 0;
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
        return n;
    }

    /** 拼多多扫码登录成功后：保存 Cookie 并立即同步 */
    public void pddFinishLogin(final String cookie, final XiaomiLoginCallback cb) {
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

    // ---------- 全量同步（菜鸟 + 刷新未签收） ----------

    public void syncAll(final Callback<String> cb) {
        if (syncing) {
            if (cb != null) main.post(() -> cb.onDone(null, "正在同步中"));
            return;
        }
        syncing = true;
        notifyDataChanged();
        net.execute(new Runnable() {
            @Override
            public void run() {
                Config cfg = store.getConfig();
                StringBuilder msg = new StringBuilder();
                boolean okAny = false;
                // 1) 菜鸟账号
                if (cfg.cainiaoEnabled && !cfg.cainiaoCookie.isEmpty()) {
                    String label = cfg.cainiaoAccount.isEmpty() ? "我" : cfg.cainiaoAccount;
                    CainiaoClient.SyncResult res = CainiaoClient.syncAll(cfg.cainiaoCookie, label, true);
                    if (res.ok) {
                        for (PackageItem p : res.packages) store.upsertFromCainiao(p);
                        okAny = true;
                        lastSyncExpired = false;
                        msg.append("菜鸟同步 ").append(res.packages.size()).append(" 件");
                    } else {
                        lastSyncExpired = res.expired;
                        msg.append(res.error);
                    }
                }
                // 1b) 其它渠道：丰巢 / 小米快递
                if (cfg.fengchaoToken != null && !cfg.fengchaoToken.isEmpty()) {
                    try {
                        int n = syncFengchaoNow();
                        if (n >= 0) {
                            okAny = true;
                            if (msg.length() > 0) msg.append("，");
                            msg.append("丰巢 ").append(n).append(" 件在柜");
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (cfg.xiaomiUserId != null && !cfg.xiaomiUserId.isEmpty() && cfg.xiaomiServiceToken != null && !cfg.xiaomiServiceToken.isEmpty()) {
                    try {
                        int n = syncXiaomiNow();
                        if (n >= 0) {
                            okAny = true;
                            if (msg.length() > 0) msg.append("，");
                            msg.append("小米快递 ").append(n).append(" 条");
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (cfg.pddCookie != null && !cfg.pddCookie.isEmpty()) {
                    try {
                        int n = syncPddNow();
                        if (n >= 0) {
                            okAny = true;
                            if (msg.length() > 0) msg.append("，");
                            msg.append("拼多多 ").append(n).append(" 条");
                        }
                    } catch (Exception ignored) {
                    }
                }
                // 2) 刷新在途包裹轨迹
                List<PackageItem> all = store.allPackages();
                int refreshed = 0, failed = 0;
                for (PackageItem p : all) {
                    if (p.hidden || p.demo || p.archived) continue;
                    if (p.status == Status.DELIVERED || p.status == Status.RETURNED) continue;
                    // 菜鸟已给完整状态的待取件，不必再逐个查公共源（省请求）
                    if (p.fromCainiao && p.status == Status.PICKUP) continue;
                    TrackAggregator.Aggregated r = TrackAggregator.track(cfg, p.trackingNumber, p.carrierCode.isEmpty() ? null : p.carrierCode, p.phoneTail);
                    store.upsertFromTrack(r, p.phoneTail, p.remark, p.accountLabel, p.title);
                    refreshed++;
                    if (!r.ok) failed++;
                    try {
                        Thread.sleep(250);
                    } catch (InterruptedException ignored) {
                    }
                }
                if (refreshed > 0) {
                    okAny = true;
                    if (msg.length() > 0) msg.append("，");
                    msg.append("刷新 ").append(refreshed).append(" 件");
                    if (failed > 0) msg.append("（").append(failed).append(" 件未更新）");
                }
                lastSyncOk = okAny;
                lastSyncMessage = msg.length() == 0 ? "没有可同步的账号或包裹" : msg.toString();
                markSynced();
                syncing = false;
                notifyDataChanged();
                final String out = lastSyncMessage;
                final boolean okFinal = okAny;
                if (cb != null) main.post(() -> cb.onDone(out, okFinal ? null : out));
            }
        });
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

    public void saveConfig(final Config c) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                store.saveConfig(c);
                AlarmScheduler.schedule(QingYiApp.this);
                notifyDataChanged();
            }
        });
    }

    public String carrierPhone(String code) {
        Model.Carrier c = Carriers.byCode(code);
        return c == null ? "" : c.phone;
    }
}
