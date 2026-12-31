package com.qingyi.express.core;

import com.qingyi.express.core.Model.AlertItem;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 本地持久化：包裹列表、提醒、配置全部保存在 App 私有目录的 JSON 文件中（原子写入）。
 * 纯 Java 实现，桌面 JVM 单测可直接构造使用。
 */
public final class Store {
    private final File dir;
    private final File packagesFile;
    private final File alertsFile;
    private final File configFile;
    private final Map<String, PackageItem> packages = new LinkedHashMap<>();
    private List<AlertItem> alerts = new ArrayList<>();
    private final List<CaptureRecord> captures = new ArrayList<>();
    private final File capturesFile;
    private Config config = new Config();
    private boolean loaded;
    private int batchDepth;
    private boolean persistPending;

    /** 自动捕获记录（通知/短信/分享/手动），用于首页"自动识别"可视化 */
    public static final class CaptureRecord {
        public String time = "";
        public String source = "";
        public String summary = "";
        public String trackingNumber = "";
    }

    public interface AlertSink {
        void onAlert(AlertItem alert, PackageItem pkg);
    }

    private AlertSink alertSink;

    public Store(File dir) {
        this.dir = dir;
        this.packagesFile = new File(dir, "packages.json");
        this.alertsFile = new File(dir, "alerts.json");
        this.configFile = new File(dir, "config.json");
        this.capturesFile = new File(dir, "captures.json");
        if (!dir.exists()) dir.mkdirs();
    }

    public void setAlertSink(AlertSink sink) {
        this.alertSink = sink;
    }

    public synchronized void load() {
        packages.clear();
        alerts.clear();
        for (Object o : Json.list(Json.parseObject(read(packagesFile)), "items")) {
            PackageItem p = PackageItem.fromMap(Json.obj(o));
            if (!p.trackingNumber.isEmpty()) packages.put(key(p.trackingNumber), p);
        }
        for (Object o : Json.list(Json.parseObject(read(alertsFile)), "items")) {
            alerts.add(AlertItem.fromMap(Json.obj(o)));
        }
        captures.clear();
        for (Object o : Json.list(Json.parseObject(read(capturesFile)), "items")) {
            Map<String, Object> m = Json.obj(o);
            CaptureRecord c = new CaptureRecord();
            c.time = Json.str(m, "time");
            c.source = Json.str(m, "source");
            c.summary = Json.str(m, "summary");
            c.trackingNumber = Json.str(m, "trackingNumber");
            captures.add(c);
        }
        String cfg = read(configFile);
        if (!cfg.isEmpty()) config = Config.fromMap(Json.parseObject(cfg));
        loaded = true;
        // 启动时按最新事件文本校正一次状态（修正旧数据里"派送中"被标成"已签收"之类的错误）
        boolean changed = false;
        for (PackageItem p : packages.values()) {
            if (p.events.isEmpty()) continue;
            Model.TrackEvent latest = p.events.get(0);
            Status fromText = latest.status != null ? latest.status : StatusMapper.inferStatusFromText(latest.context);
            if (fromText != null && p.status == Status.DELIVERED && fromText != Status.DELIVERED && fromText != Status.RETURNED) {
                p.status = fromText;
                changed = true;
            }
        }
        if (changed) persistPackages();
    }

    private void ensureLoaded() {
        if (!loaded) load();
    }

    private static String key(String trackingNumber) {
        return trackingNumber == null ? "" : trackingNumber.trim().toUpperCase();
    }

    private static String read(File f) {
        if (!f.exists()) return "";
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0, n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) off += n;
            return new String(buf, 0, off, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private void write(File f, String content) {
        File tmp = new File(dir, f.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        if (tmp.renameTo(f)) return;
        // 部分 Windows 环境下目标存在时 renameTo 会失败：删除后重试，再退化为直接覆盖
        if (f.exists() && f.delete() && tmp.renameTo(f)) return;
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
        tmp.delete();
    }

    // ---------- 配置 ----------

    public synchronized Config getConfig() {
        ensureLoaded();
        return config;
    }

    public synchronized void saveConfig(Config c) {
        ensureLoaded();
        this.config = c;
        write(configFile, Json.stringify(c.toMap()));
    }

    // ---------- 包裹 ----------

    public synchronized List<PackageItem> allPackages() {
        ensureLoaded();
        return new ArrayList<>(packages.values());
    }

    /** 未隐藏的包裹（界面展示用） */
    public synchronized List<PackageItem> visiblePackages() {
        ensureLoaded();
        List<PackageItem> out = new ArrayList<>();
        for (PackageItem p : packages.values()) if (!p.hidden) out.add(p);
        return out;
    }

    public synchronized PackageItem byNumber(String trackingNumber) {
        ensureLoaded();
        return packages.get(key(trackingNumber));
    }

    public synchronized PackageItem byId(String id) {
        ensureLoaded();
        for (PackageItem p : packages.values()) if (p.id.equals(id)) return p;
        return null;
    }

    public synchronized PackageItem findByPickupCode(String code) {
        if (code == null || code.isEmpty()) return null;
        ensureLoaded();
        for (PackageItem p : packages.values()) {
            if (!p.pickupCode.isEmpty() && p.pickupCode.equalsIgnoreCase(code)) return p;
        }
        return null;
    }

    /**
     * 以查询结果更新/新增包裹；状态发生关键变化时生成提醒并回调。
     */
    public synchronized PackageItem upsertFromTrack(TrackAggregator.Aggregated r, String phoneTail, String remark, String accountLabel, String title) {
        ensureLoaded();
        String now = nowIso();
        PackageItem existing = packages.get(key(r.trackingNumber));
        if (existing == null) {
            PackageItem p = new PackageItem();
            p.id = UUID.randomUUID().toString();
            p.trackingNumber = key(r.trackingNumber);
            p.carrierCode = r.carrierCode;
            p.carrierName = r.carrierName.isEmpty() ? Carriers.nameOf(r.carrierCode) : r.carrierName;
            p.status = r.ok ? r.status : Status.UNKNOWN;
            p.events = new ArrayList<>(r.events);
            p.source = r.source;
            p.sourceLabel = r.sourceLabel;
            p.demo = r.demo;
            p.phoneTail = phoneTail == null ? "" : phoneTail;
            p.remark = remark == null ? "" : remark;
            p.accountLabel = accountLabel == null ? "" : accountLabel;
            p.title = title == null ? "" : title;
            p.createdAt = now;
            p.updatedAt = now;
            p.fetchedAt = r.ok ? now : "";
            p.lastError = r.ok ? r.error : (r.error.isEmpty() ? "查询失败" : r.error);
            packages.put(p.trackingNumber, p);
            maybeAlert(p, Status.UNKNOWN, p.status, true);
            persistPackages();
            return p;
        }
        Status prev = existing.status;
        if (r.ok) {
            if (!r.events.isEmpty() || existing.events.isEmpty()) {
                existing.events = new ArrayList<>(r.events);
                existing.status = r.status;
                existing.source = r.source;
                existing.sourceLabel = r.sourceLabel;
                existing.demo = r.demo;
                existing.fetchedAt = now;
                if (existing.title.isEmpty() && title != null && !title.isEmpty()) existing.title = title;
            }
            if (r.events.isEmpty() && !existing.events.isEmpty()) {
                existing.status = prev; // 保留旧轨迹与状态
            }
            if (!existing.events.isEmpty()) {
                // 轨迹未变时也按最新事件文本重算一次状态（修正旧版本遗留的错误状态，如"派送中"被标成"已签收"）
                Status fromText = existing.events.get(0).status != null ? existing.events.get(0).status : StatusMapper.inferStatusFromText(existing.events.get(0).context);
                if (fromText != null && existing.status == Status.DELIVERED && fromText != Status.DELIVERED && fromText != Status.RETURNED) {
                    existing.status = fromText;
                }
            }
            if (!r.carrierCode.isEmpty()) {
                existing.carrierCode = r.carrierCode;
                if (!r.carrierName.isEmpty()) existing.carrierName = r.carrierName;
            }
            existing.lastError = r.error;
        } else {
            existing.lastError = r.error.isEmpty() ? "查询失败" : r.error;
        }
        if (phoneTail != null && !phoneTail.isEmpty() && existing.phoneTail.isEmpty()) existing.phoneTail = phoneTail;
        if (remark != null && !remark.isEmpty() && existing.remark.isEmpty()) existing.remark = remark;
        if (accountLabel != null && !accountLabel.isEmpty() && existing.accountLabel.isEmpty()) existing.accountLabel = accountLabel;
        existing.updatedAt = now;
        // 注意：不要在这里把 hidden 清掉——用户删除过的包裹（hidden=true）被轨迹刷新重新拉回来会"复活"
        maybeAlert(existing, prev, existing.status, false);
        persistPackages();
        return existing;
    }

    /** 合并菜鸟账号同步到的包裹 */
    public synchronized PackageItem upsertFromCainiao(PackageItem incoming) {
        return upsertFromChannel(incoming, "cainiao", "菜鸟账号");
    }

    /**
     * 合并任意渠道同步到的包裹（菜鸟 / 丰巢 / 京东 / 拼多多）：
     * 保留已有更详细的轨迹；取件码/驿站/电话/标题/到站时间以渠道为准；渠道终态覆盖旧状态；
     * 用户删除过的渠道包裹只刷新数据并保持隐藏。
     */
    public synchronized PackageItem upsertFromChannel(PackageItem incoming, String channelId, String channelLabel) {
        ensureLoaded();
        String now = nowIso();
        PackageItem existing = packages.get(key(incoming.trackingNumber));
        if (existing == null) {
            incoming.id = UUID.randomUUID().toString();
            if (incoming.createdAt.isEmpty()) incoming.createdAt = now;
            if (incoming.updatedAt.isEmpty()) incoming.updatedAt = now;
            // 新包裹也要写入渠道标记，否则后续"已取走"自动检测会跳过它（channel 为空）
            if (channelId != null && !channelId.isEmpty()) incoming.channel = channelId;
            incoming.fromCainiao = true;
            if (incoming.sourceLabel.isEmpty()) incoming.sourceLabel = channelLabel == null ? "" : channelLabel;
            packages.put(key(incoming.trackingNumber), incoming);
            maybeAlert(incoming, Status.UNKNOWN, incoming.status, true);
            persistPackages();
            return incoming;
        }
        if (existing.hidden) {
            // 用户删除过的渠道包裹，仅刷新数据但不重新显示
            existing.hidden = true;
        }
        Status prev = existing.status;
        existing.fromCainiao = true;
        if (channelId != null && !channelId.isEmpty()) existing.channel = channelId;
        if (!incoming.accountLabel.isEmpty()) existing.accountLabel = incoming.accountLabel;
        if (!incoming.title.isEmpty()) existing.title = incoming.title;
        if (!incoming.imageUrl.isEmpty()) existing.imageUrl = incoming.imageUrl;
        if (!incoming.stationName.isEmpty()) existing.stationName = incoming.stationName;
        if (!incoming.stationPhone.isEmpty()) existing.stationPhone = incoming.stationPhone;
        if (!incoming.stationHours.isEmpty()) existing.stationHours = incoming.stationHours;
        if (!incoming.pickupCode.isEmpty()) existing.pickupCode = incoming.pickupCode;
        if (!incoming.pickupCodeState.isEmpty()) existing.pickupCodeState = incoming.pickupCodeState;
        if (!incoming.courierPhone.isEmpty()) existing.courierPhone = incoming.courierPhone;
        if (incoming.stationInAt > 0) existing.stationInAt = incoming.stationInAt;
        if (!incoming.carrierCode.isEmpty()) existing.carrierCode = incoming.carrierCode;
        if (!incoming.carrierName.isEmpty()) existing.carrierName = incoming.carrierName;
        // 菜鸟状态与已有详细轨迹状态合并：已有轨迹时保留轨迹状态（更细），但菜鸟状态更"终态"时采纳
        if (incoming.events.size() > existing.events.size() || existing.events.isEmpty()) {
            if (!incoming.events.isEmpty()) existing.events = new ArrayList<>(incoming.events);
        }
        // 终态保护：已签收/已退回的包裹，不能被旧渠道残留的"待取件/未知"状态拉回待取件
        if (existing.status == Status.DELIVERED && incoming.status != Status.RETURNED) {
            // 保持已签收
        } else if (incoming.status != Status.UNKNOWN
                && (existing.events.isEmpty() || incoming.status == Status.PICKUP || incoming.status == Status.DELIVERED
                || incoming.status == Status.EXCEPTION || incoming.status == Status.RETURNED)) {
            existing.status = incoming.status;
        }
        // 已取件/已签收：清掉过期的取件码与驿站待取状态，避免详情页继续显示"待取件"
        if (existing.status == Status.DELIVERED || existing.status == Status.RETURNED) {
            existing.pickupCode = "";
            existing.pickupCodeState = "";
        }
        if (!incoming.sourceLabel.isEmpty() && existing.sourceLabel.isEmpty()) existing.sourceLabel = incoming.sourceLabel;
        existing.source = existing.source.isEmpty() ? channelId : existing.source;
        if (existing.sourceLabel.isEmpty()) existing.sourceLabel = channelLabel;
        if (incoming.fcBoxId != null && !incoming.fcBoxId.isEmpty()) existing.fcBoxId = incoming.fcBoxId;
        if (existing.fetchedAt.isEmpty()) existing.fetchedAt = incoming.fetchedAt;
        if (!incoming.lastError.isEmpty()) existing.lastError = incoming.lastError;
        existing.updatedAt = now;
        maybeAlert(existing, prev, existing.status, false);
        persistPackages();
        return existing;
    }

    /** 从通知/短信文本自动入库（无单号但有取件码时按取件码匹配） */
    public synchronized PackageItem upsertFromCapture(TextParser.Parsed parsed, String rawText, String sourceLabel, String accountLabel, String title) {
        ensureLoaded();
        String now = nowIso();
        PackageItem p = null;
        if (!parsed.trackingNumber.isEmpty()) p = packages.get(key(parsed.trackingNumber));
        if (p == null && !parsed.pickupCode.isEmpty()) p = findByPickupCode(parsed.pickupCode);
        if (p == null && parsed.trackingNumber.isEmpty()) return null;

        Status newStatus = parsed.isPickup ? Status.PICKUP : (parsed.status != null ? parsed.status : null);
        if (p == null) {
            p = new PackageItem();
            p.id = UUID.randomUUID().toString();
            p.trackingNumber = key(parsed.trackingNumber);
            p.carrierCode = parsed.carrierCode;
            p.carrierName = parsed.carrierName.isEmpty() ? (parsed.carrierCode.isEmpty() ? "未知承运商" : Carriers.nameOf(parsed.carrierCode)) : parsed.carrierName;
            p.status = newStatus == null ? Status.PENDING : newStatus;
            p.source = "capture";
            p.sourceLabel = sourceLabel;
            p.accountLabel = accountLabel == null ? "" : accountLabel;
            p.title = title == null ? "" : title;
            p.phoneTail = parsed.phoneTail;
            p.createdAt = now;
            p.updatedAt = now;
            p.fetchedAt = now;
            applyParsed(p, parsed, rawText, now);
            packages.put(p.trackingNumber, p);
            maybeAlert(p, Status.UNKNOWN, p.status, true);
            persistPackages();
            return p;
        }
        Status prev = p.status;
        if (!parsed.carrierCode.isEmpty() && p.carrierCode.isEmpty()) {
            p.carrierCode = parsed.carrierCode;
            p.carrierName = Carriers.nameOf(parsed.carrierCode);
        }
        if (!parsed.phoneTail.isEmpty() && p.phoneTail.isEmpty()) p.phoneTail = parsed.phoneTail;
        if ((p.title == null || p.title.isEmpty()) && title != null && !title.isEmpty()) p.title = title;
        if (newStatus != null && newStatus != Status.UNKNOWN) p.status = newStatus;
        applyParsed(p, parsed, rawText, now);
        p.updatedAt = now;
        maybeAlert(p, prev, p.status, false);
        persistPackages();
        return p;
    }

    private void applyParsed(PackageItem p, TextParser.Parsed parsed, String rawText, String now) {
        if (!parsed.station.isEmpty()) p.stationName = parsed.station;
        if (!parsed.pickupCode.isEmpty()) p.pickupCode = parsed.pickupCode;
        if (!parsed.courierName.isEmpty()) p.courierName = parsed.courierName;
        if (!parsed.courierPhone.isEmpty()) p.courierPhone = parsed.courierPhone;
        if (!parsed.context.isEmpty()) {
            // 事件去重追加
            boolean dup = false;
            for (Model.TrackEvent e : p.events) {
                if (e.context.equals(parsed.context)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                Model.TrackEvent e = new Model.TrackEvent(now, parsed.context, null);
                e.status = parsed.isPickup ? Status.PICKUP : parsed.status;
                p.events.add(0, e);
                p.events = StatusMapper.normalizeEvents(p.events);
            }
        }
        if (p.fetchedAt.isEmpty()) p.fetchedAt = now;
        if (p.status == Status.PICKUP) p.pickupCodeState = p.pickupCode.isEmpty() ? (parsed.isPickup ? "needSms" : "") : "ok";
    }

    private void maybeAlert(PackageItem p, Status prev, Status next, boolean isNew) {
        if (p != null && p.hidden) return; // 用户删除过的包裹不再提醒
        if (prev == next || next == null) return;
        boolean interesting = next == Status.PICKED_UP || next == Status.OUT_FOR_DELIVERY || next == Status.PICKUP
                || next == Status.DELIVERED || next == Status.EXCEPTION || next == Status.RETURNED;
        if (!interesting) return;
        // 通知去重：同一包裹 24 小时内相同状态（取件码也相同）不重复提醒
        long nowMs = System.currentTimeMillis();
        for (AlertItem old : alerts) {
            if (!p.id.equals(old.packageId)) continue;
            if (!next.key.equals(old.toStatus)) continue;
            if (next == Status.PICKUP && old.context != null && !old.context.equals(p.latestEvent() != null ? p.latestEvent().context : old.context)) continue;
            long t = StatusMapper.parseTime(old.createdAt);
            if (t > 0 && nowMs - t < 24L * 3600_000L) return;
        }
        AlertItem a = new AlertItem();
        a.id = UUID.randomUUID().toString();
        a.packageId = p.id;
        a.trackingNumber = p.trackingNumber;
        a.carrierName = p.carrierName;
        a.fromStatus = prev.key;
        a.toStatus = next.key;
        a.toLabel = next.label;
        Model.TrackEvent latest = p.latestEvent();
        a.context = latest != null ? latest.context : (p.title.isEmpty() ? next.label : p.title);
        a.createdAt = nowIso();
        a.read = false;
        alerts.add(0, a);
        if (alerts.size() > 200) alerts = new ArrayList<>(alerts.subList(0, 200));
        persistAlerts();
        if (alertSink != null) {
            try {
                alertSink.onAlert(a, p);
            } catch (Exception ignored) {
            }
        }
    }

    public synchronized void updateMeta(String id, Boolean starred, Boolean archived, String remark, String phoneTail, String title, String carrierCode) {
        ensureLoaded();
        PackageItem p = byId(id);
        if (p == null) return;
        if (starred != null) p.starred = starred;
        if (archived != null) p.archived = archived;
        if (remark != null) p.remark = remark;
        if (phoneTail != null) p.phoneTail = phoneTail;
        if (title != null) p.title = title;
        if (carrierCode != null && !carrierCode.isEmpty()) {
            p.carrierCode = carrierCode;
            p.carrierName = Carriers.nameOf(carrierCode);
        }
        p.updatedAt = nowIso();
        persistPackages();
    }

    /** 回填商品名与图片（商品溯源结果），只补空字段，不覆盖已有值 */
    public synchronized void updateGoods(String id, String title, String imageUrl) {
        ensureLoaded();
        PackageItem p = byId(id);
        if (p == null) return;
        boolean changed = false;
        if (title != null && !title.isEmpty() && p.title.isEmpty()) {
            p.title = title;
            changed = true;
        }
        if (imageUrl != null && !imageUrl.isEmpty() && p.imageUrl.isEmpty()) {
            p.imageUrl = imageUrl;
            changed = true;
        }
        if (changed) {
            // 注意：不要改 updatedAt —— 首页按 updatedAt 倒序排序，异步补商品图/标题会触发 1~2 秒后列表重排跳动
            persistPackages();
        }
    }

    /**
     * 渠道确认包裹已被取走/签收（例如丰巢在柜列表里消失、菜鸟驿站列表里消失）：
     * 把待取件置为已签收、清掉取件码，并记一条轨迹。
     */
    public synchronized PackageItem markPickedUp(String trackingNumber, String reason) {
        ensureLoaded();
        PackageItem p = packages.get(key(trackingNumber));
        if (p == null) return null;
        if (p.status == Status.DELIVERED) return p;
        Status prev = p.status;
        p.status = Status.DELIVERED;
        p.pickupCode = "";
        p.pickupCodeState = "";
        String now = nowIso();
        List<Model.TrackEvent> ev = new ArrayList<>();
        ev.add(new Model.TrackEvent(now, reason == null || reason.isEmpty() ? "包裹已取件" : reason, null));
        ev.addAll(p.events);
        p.events = StatusMapper.normalizeEvents(ev);
        p.updatedAt = now;
        p.fetchedAt = now;
        maybeAlert(p, prev, p.status, false);
        persistPackages();
        return p;
    }

    /** 删除包裹：菜鸟来源的仅标记隐藏（避免下次同步又拉回来），其余直接移除 */
    public synchronized void delete(String id) {
        ensureLoaded();
        PackageItem p = byId(id);
        if (p == null) return;
        if (p.fromCainiao) {
            p.hidden = true;
            p.archived = false;
        } else {
            packages.remove(p.trackingNumber);
        }
        java.util.Iterator<AlertItem> it = alerts.iterator();
        while (it.hasNext()) {
            AlertItem a = it.next();
            if (a.packageId != null && a.packageId.equals(id)) it.remove();
        }
        persistPackages();
        persistAlerts();
    }

    // ---------- 提醒 ----------

    public synchronized List<AlertItem> alerts() {
        ensureLoaded();
        return new ArrayList<>(alerts);
    }

    public synchronized int unreadAlerts() {
        ensureLoaded();
        int n = 0;
        for (AlertItem a : alerts) if (!a.read) n++;
        return n;
    }

    public synchronized void markAlertsRead(List<String> ids) {
        ensureLoaded();
        if (ids == null || ids.isEmpty()) {
            for (AlertItem a : alerts) a.read = true;
        } else {
            for (AlertItem a : alerts) if (ids.contains(a.id)) a.read = true;
        }
        persistAlerts();
    }

    // ---------- 备份与恢复 ----------

    /** 导出全部数据为 JSON 字符串（包裹、提醒、配置） */
    public synchronized String exportJson() {
        ensureLoaded();
        List<Object> pk = new ArrayList<>();
        for (PackageItem p : packages.values()) pk.add(p.toMap());
        List<Object> al = new ArrayList<>();
        for (AlertItem a : alerts) al.add(a.toMap());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", 1);
        root.put("exportedAt", nowIso());
        root.put("packages", pk);
        root.put("alerts", al);
        root.put("config", config.toMap());
        return Json.stringify(root);
    }

    /** 从备份 JSON 恢复（覆盖当前包裹、提醒、配置）；返回恢复的包裹数，-1 表示格式错误 */
    public synchronized int importJson(String text) {
        ensureLoaded();
        if (text == null || text.trim().isEmpty()) return -1;
        Map<String, Object> root = Json.parseObject(text);
        if (root.isEmpty() || (!root.containsKey("packages") && !root.containsKey("config"))) return -1;
        packages.clear();
        for (Object o : Json.list(root, "packages")) {
            PackageItem p = PackageItem.fromMap(Json.obj(o));
            if (!p.trackingNumber.isEmpty()) packages.put(key(p.trackingNumber), p);
        }
        List<AlertItem> newAlerts = new ArrayList<>();
        for (Object o : Json.list(root, "alerts")) newAlerts.add(AlertItem.fromMap(Json.obj(o)));
        alerts = newAlerts;
        Map<String, Object> cm = Json.map(root, "config");
        if (!cm.isEmpty()) config = Config.fromMap(cm);
        persistPackages();
        persistAlerts();
        write(configFile, Json.stringify(config.toMap()));
        return packages.size();
    }

    // ---------- 捕获记录 ----------

    public synchronized void addCapture(String source, String summary, String trackingNumber) {
        ensureLoaded();
        CaptureRecord c = new CaptureRecord();
        c.time = nowIso();
        c.source = source == null ? "" : source;
        c.summary = summary == null ? "" : (summary.length() > 80 ? summary.substring(0, 80) + "…" : summary);
        c.trackingNumber = trackingNumber == null ? "" : trackingNumber;
        captures.add(0, c);
        while (captures.size() > 100) captures.remove(captures.size() - 1);
        persistCaptures();
    }

    public synchronized List<CaptureRecord> captureLog() {
        ensureLoaded();
        return new ArrayList<>(captures);
    }

    private void persistCaptures() {
        List<Object> list = new ArrayList<>();
        for (CaptureRecord c : captures) {
            list.add(Json.mapOf("time", c.time, "source", c.source, "summary", c.summary, "trackingNumber", c.trackingNumber));
        }
        write(capturesFile, Json.stringify(Json.mapOf("items", list)));
    }

    // ---------- 持久化 ----------

    /** 批量写入：beginBatch 期间所有 upsert 只改内存，endBatch 时统一写盘一次 */
    public synchronized void beginBatch() {
        batchDepth++;
    }

    public synchronized void endBatch() {
        if (batchDepth > 0) batchDepth--;
        if (batchDepth == 0 && persistPending) {
            persistPending = false;
            persistPackages();
        }
    }

    private void persistPackages() {
        if (batchDepth > 0) {
            persistPending = true;
            return;
        }
        List<Object> list = new ArrayList<>();
        for (PackageItem p : packages.values()) list.add(p.toMap());
        write(packagesFile, Json.stringify(Json.mapOf("items", list)));
    }

    private void persistAlerts() {
        List<Object> list = new ArrayList<>();
        for (AlertItem a : alerts) list.add(a.toMap());
        write(alertsFile, Json.stringify(Json.mapOf("items", list)));
    }

    public static String nowIso() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA).format(new java.util.Date());
    }
}
