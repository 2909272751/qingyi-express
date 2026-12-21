package com.qingyi.express.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 核心数据模型。全部为纯 Java，可在桌面 JVM 单测中直接使用。 */
public final class Model {
    private Model() {
    }

    // ---------- 状态 ----------

    public enum Status {
        PENDING("pending", "待揽收"),
        PICKED_UP("picked_up", "已揽收"),
        IN_TRANSIT("in_transit", "运输中"),
        OUT_FOR_DELIVERY("out_for_delivery", "派送中"),
        PICKUP("pickup", "待取件"),
        DELIVERED("delivered", "已签收"),
        EXCEPTION("exception", "异常"),
        RETURNED("returned", "退回"),
        UNKNOWN("unknown", "暂无信息");

        public final String key;
        public final String label;

        Status(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public static Status fromKey(String key) {
            if (key != null) {
                for (Status s : values()) if (s.key.equals(key)) return s;
            }
            return UNKNOWN;
        }
    }

    // ---------- 承运商 ----------

    public static final class Carrier {
        public final String code;
        public final String name;
        public final String shortName;
        public final String phone;
        public final String site;
        public final int color;
        public final String kdniao;
        public final String[] prefixes;
        public final String[] patterns;
        public final boolean popular;

        public Carrier(String code, String name, String shortName, String phone, String site, int color,
                       String kdniao, String[] prefixes, String[] patterns, boolean popular) {
            this.code = code;
            this.name = name;
            this.shortName = shortName;
            this.phone = phone;
            this.site = site;
            this.color = color;
            this.kdniao = kdniao;
            this.prefixes = prefixes == null ? new String[0] : prefixes;
            this.patterns = patterns == null ? new String[0] : patterns;
            this.popular = popular;
        }
    }

    // ---------- 轨迹事件 ----------

    public static final class TrackEvent {
        public String time;
        public String context;
        public String location;
        public Status status;

        public TrackEvent() {
        }

        public TrackEvent(String time, String context, String location) {
            this.time = time;
            this.context = context;
            this.location = location;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", time == null ? "" : time);
            m.put("context", context == null ? "" : context);
            if (location != null && !location.isEmpty()) m.put("location", location);
            if (status != null) m.put("status", status.key);
            return m;
        }

        public static TrackEvent fromMap(Map<String, Object> m) {
            TrackEvent e = new TrackEvent();
            e.time = Json.str(m, "time");
            e.context = Json.str(m, "context");
            String loc = Json.str(m, "location");
            e.location = loc.isEmpty() ? null : loc;
            String st = Json.str(m, "status");
            e.status = st.isEmpty() ? null : Status.fromKey(st);
            return e;
        }
    }

    // ---------- 包裹 ----------

    public static final class PackageItem {
        public String id = "";
        public String trackingNumber = "";
        public String carrierCode = "";
        public String carrierName = "";
        public Status status = Status.UNKNOWN;
        public List<TrackEvent> events = new ArrayList<>();
        public String source = "";
        public String sourceLabel = "";
        public String title = "";          // 商品标题
        public String imageUrl = "";       // 商品图片（来自渠道返回的缩略图/主图）
        public String stationName = "";    // 驿站名称
        public String stationPhone = "";
        public String stationHours = "";
        public String pickupCode = "";     // 取件码
        public String pickupCodeState = ""; // ok / needSms / openBox / none
        public String courierName = "";
        public String courierPhone = "";
        public String phoneTail = "";      // 手机尾号（顺丰查询用）
        public String remark = "";
        public String accountLabel = "";   // 来源账号（多账号）
        public boolean starred;
        public boolean archived;
        public boolean demo;
        public boolean fromCainiao;        // 是否来自渠道同步（菜鸟/丰巢/小米/京东/拼多多）
        public String channel = "";        // 渠道 id：cainiao / fengchao / xiaomi / jd / pdd
        public String fcBoxId = "";        // 丰巢柜机元数据（开柜用，预留）
        public boolean hidden;             // 用户删除的渠道包裹（不再自动拉回）
        public String fetchedAt = "";
        public String lastError = "";
        public String createdAt = "";
        public String updatedAt = "";
        public long stationInAt;           // 到站时间戳（毫秒），用于保管期提醒

        public TrackEvent latestEvent() {
            return events.isEmpty() ? null : events.get(0);
        }

        public boolean isTerminal() {
            return status == Status.DELIVERED || status == Status.RETURNED;
        }

        public boolean isPickup() {
            return status == Status.PICKUP;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("trackingNumber", trackingNumber);
            m.put("carrierCode", carrierCode);
            m.put("carrierName", carrierName);
            m.put("status", status.key);
            List<Object> ev = new ArrayList<>();
            for (TrackEvent e : events) ev.add(e.toMap());
            m.put("events", ev);
            m.put("source", source);
            m.put("sourceLabel", sourceLabel);
            m.put("title", title);
            m.put("imageUrl", imageUrl);
            m.put("stationName", stationName);
            m.put("stationPhone", stationPhone);
            m.put("stationHours", stationHours);
            m.put("pickupCode", pickupCode);
            m.put("pickupCodeState", pickupCodeState);
            m.put("courierName", courierName);
            m.put("courierPhone", courierPhone);
            m.put("phoneTail", phoneTail);
            m.put("remark", remark);
            m.put("accountLabel", accountLabel);
            m.put("starred", starred);
            m.put("archived", archived);
            m.put("demo", demo);
            m.put("fromCainiao", fromCainiao);
            m.put("channel", channel);
            m.put("fcBoxId", fcBoxId);
            m.put("hidden", hidden);
            m.put("fetchedAt", fetchedAt);
            m.put("lastError", lastError);
            m.put("createdAt", createdAt);
            m.put("updatedAt", updatedAt);
            m.put("stationInAt", stationInAt);
            return m;
        }

        public static PackageItem fromMap(Map<String, Object> m) {
            PackageItem p = new PackageItem();
            p.id = Json.str(m, "id");
            p.trackingNumber = Json.str(m, "trackingNumber");
            p.carrierCode = Json.str(m, "carrierCode");
            p.carrierName = Json.str(m, "carrierName");
            p.status = Status.fromKey(Json.str(m, "status"));
            for (Object o : Json.list(m, "events")) p.events.add(TrackEvent.fromMap(Json.obj(o)));
            p.source = Json.str(m, "source");
            p.sourceLabel = Json.str(m, "sourceLabel");
            p.title = Json.str(m, "title");
            p.imageUrl = Json.str(m, "imageUrl");
            p.stationName = Json.str(m, "stationName");
            p.stationPhone = Json.str(m, "stationPhone");
            p.stationHours = Json.str(m, "stationHours");
            p.pickupCode = Json.str(m, "pickupCode");
            p.pickupCodeState = Json.str(m, "pickupCodeState");
            p.courierName = Json.str(m, "courierName");
            p.courierPhone = Json.str(m, "courierPhone");
            p.phoneTail = Json.str(m, "phoneTail");
            p.remark = Json.str(m, "remark");
            p.accountLabel = Json.str(m, "accountLabel");
            p.starred = Json.bool(m, "starred", false);
            p.archived = Json.bool(m, "archived", false);
            p.demo = Json.bool(m, "demo", false);
            p.fromCainiao = Json.bool(m, "fromCainiao", false);
            p.channel = Json.str(m, "channel");
            p.fcBoxId = Json.str(m, "fcBoxId");
            p.hidden = Json.bool(m, "hidden", false);
            p.fetchedAt = Json.str(m, "fetchedAt");
            p.lastError = Json.str(m, "lastError");
            p.createdAt = Json.str(m, "createdAt");
            p.updatedAt = Json.str(m, "updatedAt");
            Object st = m.get("stationInAt");
            p.stationInAt = st instanceof Number ? ((Number) st).longValue() : 0L;
            return p;
        }
    }

    // ---------- 提醒 ----------

    public static final class AlertItem {
        public String id = "";
        public String packageId = "";
        public String trackingNumber = "";
        public String carrierName = "";
        public String fromStatus = "";
        public String toStatus = "";
        public String toLabel = "";
        public String context = "";
        public String createdAt = "";
        public boolean read;

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("packageId", packageId);
            m.put("trackingNumber", trackingNumber);
            m.put("carrierName", carrierName);
            m.put("fromStatus", fromStatus);
            m.put("toStatus", toStatus);
            m.put("toLabel", toLabel);
            m.put("context", context);
            m.put("createdAt", createdAt);
            m.put("read", read);
            return m;
        }

        public static AlertItem fromMap(Map<String, Object> m) {
            AlertItem a = new AlertItem();
            a.id = Json.str(m, "id");
            a.packageId = Json.str(m, "packageId");
            a.trackingNumber = Json.str(m, "trackingNumber");
            a.carrierName = Json.str(m, "carrierName");
            a.fromStatus = Json.str(m, "fromStatus");
            a.toStatus = Json.str(m, "toStatus");
            a.toLabel = Json.str(m, "toLabel");
            a.context = Json.str(m, "context");
            a.createdAt = Json.str(m, "createdAt");
            a.read = Json.bool(m, "read", false);
            return a;
        }
    }

    // ---------- 配置 ----------

    public static final class Config {
        public String kuaidi100Key = "";
        public String kuaidi100Customer = "";
        public String kdniaoId = "";
        public String kdniaoKey = "";
        public boolean publicEnabled = true;
        public boolean autoRefreshEnabled = true;
        public int autoRefreshMinutes = 30;
        public String cainiaoCookie = "";   // 淘宝/菜鸟登录态 Cookie 字符串
        public String cainiaoAccount = "";  // 账号显示名
        public boolean cainiaoEnabled = true;
        public boolean notifyEnabled = true;
        public boolean notifyPickup = true;
        public boolean notifyTransit = true;
        public boolean notifyDelivered = true;
        public boolean captureNotifications = true; // 通知监听自动入库
        public boolean captureSms = true;           // 短信自动入库
        // 丰巢（手机号 + 短信验证码登录）
        public String fengchaoMobile = "";
        public String fengchaoToken = "";
        public String fengchaoFlag = "";
        public String fengchaoUauth = "";
        // 小米快递（小米账号登录 → 按手机号查）
        public String xiaomiUserId = "";
        public String xiaomiPassToken = "";
        public String xiaomiDeviceId = "";
        public String xiaomiServiceToken = "";
        public String xiaomiPhones = "";   // 逗号分隔的手机号
        // 京东 / 拼多多（应用内 WebView 登录后从订单页提取）
        public boolean jdEnabled = true;
        public boolean pddEnabled = true;
        public String pddCookie = "";      // 拼多多登录 Cookie（PDDAccessToken + pdd_user_id）
        public String pddAccount = "";

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kuaidi100Key", kuaidi100Key);
            m.put("kuaidi100Customer", kuaidi100Customer);
            m.put("kdniaoId", kdniaoId);
            m.put("kdniaoKey", kdniaoKey);
            m.put("publicEnabled", publicEnabled);
            m.put("autoRefreshEnabled", autoRefreshEnabled);
            m.put("autoRefreshMinutes", autoRefreshMinutes);
            m.put("cainiaoCookie", cainiaoCookie);
            m.put("cainiaoAccount", cainiaoAccount);
            m.put("cainiaoEnabled", cainiaoEnabled);
            m.put("notifyEnabled", notifyEnabled);
            m.put("notifyPickup", notifyPickup);
            m.put("notifyTransit", notifyTransit);
            m.put("notifyDelivered", notifyDelivered);
            m.put("captureNotifications", captureNotifications);
            m.put("captureSms", captureSms);
            m.put("fengchaoMobile", fengchaoMobile);
            m.put("fengchaoToken", fengchaoToken);
            m.put("fengchaoFlag", fengchaoFlag);
            m.put("fengchaoUauth", fengchaoUauth);
            m.put("xiaomiUserId", xiaomiUserId);
            m.put("xiaomiPassToken", xiaomiPassToken);
            m.put("xiaomiDeviceId", xiaomiDeviceId);
            m.put("xiaomiServiceToken", xiaomiServiceToken);
            m.put("xiaomiPhones", xiaomiPhones);
            m.put("jdEnabled", jdEnabled);
            m.put("pddEnabled", pddEnabled);
            m.put("pddCookie", pddCookie);
            m.put("pddAccount", pddAccount);
            return m;
        }

        public static Config fromMap(Map<String, Object> m) {
            Config c = new Config();
            c.kuaidi100Key = Json.str(m, "kuaidi100Key");
            c.kuaidi100Customer = Json.str(m, "kuaidi100Customer");
            c.kdniaoId = Json.str(m, "kdniaoId");
            c.kdniaoKey = Json.str(m, "kdniaoKey");
            c.publicEnabled = Json.bool(m, "publicEnabled", true);
            c.autoRefreshEnabled = Json.bool(m, "autoRefreshEnabled", true);
            Object mins = m.get("autoRefreshMinutes");
            if (mins instanceof Number) c.autoRefreshMinutes = Math.max(10, Math.min(1440, ((Number) mins).intValue()));
            c.cainiaoCookie = Json.str(m, "cainiaoCookie");
            c.cainiaoAccount = Json.str(m, "cainiaoAccount");
            c.cainiaoEnabled = Json.bool(m, "cainiaoEnabled", true);
            c.notifyEnabled = Json.bool(m, "notifyEnabled", true);
            c.notifyPickup = Json.bool(m, "notifyPickup", true);
            c.notifyTransit = Json.bool(m, "notifyTransit", true);
            c.notifyDelivered = Json.bool(m, "notifyDelivered", true);
            c.captureNotifications = Json.bool(m, "captureNotifications", true);
            c.captureSms = Json.bool(m, "captureSms", true);
            c.fengchaoMobile = Json.str(m, "fengchaoMobile");
            c.fengchaoToken = Json.str(m, "fengchaoToken");
            c.fengchaoFlag = Json.str(m, "fengchaoFlag");
            c.fengchaoUauth = Json.str(m, "fengchaoUauth");
            c.xiaomiUserId = Json.str(m, "xiaomiUserId");
            c.xiaomiPassToken = Json.str(m, "xiaomiPassToken");
            c.xiaomiDeviceId = Json.str(m, "xiaomiDeviceId");
            c.xiaomiServiceToken = Json.str(m, "xiaomiServiceToken");
            c.xiaomiPhones = Json.str(m, "xiaomiPhones");
            c.jdEnabled = Json.bool(m, "jdEnabled", true);
            c.pddEnabled = Json.bool(m, "pddEnabled", true);
            c.pddCookie = Json.str(m, "pddCookie");
            c.pddAccount = Json.str(m, "pddAccount");
            return c;
        }
    }
}
