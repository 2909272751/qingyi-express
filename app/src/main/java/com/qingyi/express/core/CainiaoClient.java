package com.qingyi.express.core;

import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Model.TrackEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 菜鸟「我的快递」客户端（账号级聚合，按手机号返回名下全部包裹，无需单号）。
 * 列表：mtop.cainiao.lpc.packageservice.querytaobaopackagelist（acs 网关）
 * 取件码/驿站：mtop.cainiao.lpc.packageservice.queryPdsPackageDataList（h5api 网关，jsv 2.7.4）
 */
public final class CainiaoClient {
    private CainiaoClient() {
    }

    public static final String API_LIST = "mtop.cainiao.lpc.packageservice.querytaobaopackagelist";
    public static final String API_PDS = "mtop.cainiao.lpc.packageservice.queryPdsPackageDataList";

    public static final class StationInfo {
        public String code = "";
        public String codeState = "none";
        public String station = "";
        public String tel = "";
        public String hours = "";
        public String status = "";
        public String company = "";
        public String detail = "";
        public String time = "";
        public String title = "";
        public String imageUrl = "";
        public boolean openBox;
    }

    public static final class SyncResult {
        public boolean ok;
        public boolean expired;
        public String error = "";
        public int total;
        public List<PackageItem> packages = new ArrayList<>();
        public Map<String, StationInfo> stations = new LinkedHashMap<>();
        public List<String> seenInList = new ArrayList<>();      // 本次列表接口里出现的全部单号（含已签收）
        public List<String> stationPending = new ArrayList<>();   // 本次驿站列表里仍待取的包裹单号
        public boolean pdsOk;          // 驿站接口本次是否成功返回（失败时不能据此判断"已取走"）
        public boolean listComplete;   // 列表分页是否完整拉取
        public String accountLabel = "";
    }

    /** 校验登录态并拉取全部包裹（含取件码） */
    public static SyncResult syncAll(String cookieRaw, String accountLabel, boolean withCodes) {
        SyncResult out = new SyncResult();
        out.accountLabel = accountLabel == null ? "" : accountLabel;
        Mtop.CookieJar jar = new Mtop.CookieJar(cookieRaw);
        if (!jar.has("unb") && !jar.has("cookie2")) {
            out.expired = true;
            out.error = "登录态不完整（缺少 unb / cookie2），请重新扫码登录";
            return out;
        }
        // 1) 包裹列表（分页）+ 2) 驿站/取件码（PDS）：两个接口互不依赖，并发拉取缩短同步耗时
        final List<Map<String, Object>> rawPackages = new ArrayList<>();
        final String[] listError = {""};
        final boolean[] listExpired = {false};
        final Map<String, StationInfo> stationsBox = new LinkedHashMap<>();
        final boolean[] stationsOk = {false};
        Thread pdsThread = null;
        if (withCodes) {
            // PDS 用独立的 Cookie 副本，避免与列表线程并发更新 _m_h5_tk 互相干扰
            final Mtop.CookieJar pdsJar = new Mtop.CookieJar(jar.toHeader());
            pdsThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Map<String, StationInfo> st = fetchStations(pdsJar);
                        if (st != null) {
                            stationsBox.putAll(st);
                            stationsOk[0] = true;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }, "cainiao-pds");
            pdsThread.start();
        }
        boolean listComplete = false;
        try {
            int page = 1;
            int totalPage = 1;
            while (page <= Math.min(totalPage, 10)) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("appName", "MYEXPRESS");
                payload.put("needTemporality", "false");
                payload.put("currentPage", String.valueOf(page));
                payload.put("pageSize", "20");
                Mtop.Result r = Mtop.call(jar, API_LIST, payload, Mtop.HOST_ACS, "2.6.1", Mtop.REFERER_GUOGUO);
                if (!r.success) {
                    listExpired[0] = r.sessionExpired();
                    listError[0] = r.sessionExpired() ? "登录已过期，请重新扫码登录淘宝/菜鸟账号" : ("菜鸟接口返回：" + r.ret);
                    break;
                }
                Map<String, Object> data = Json.map(r.json, "data");
                for (Object o : Json.list(data, "packages")) rawPackages.add(Json.obj(o));
                try {
                    totalPage = Integer.parseInt(Json.str(data, "totalPage"));
                } catch (Exception e) {
                    totalPage = 1;
                }
                if (totalPage <= 0) totalPage = 1;
                page++;
                if (page > Math.min(totalPage, 10)) listComplete = totalPage <= 10;
                if (page <= Math.min(totalPage, 10)) sleep(150);
            }
            if (page > totalPage) listComplete = totalPage <= 10;
        } finally {
            if (pdsThread != null) {
                try {
                    pdsThread.join(15000);
                } catch (InterruptedException ignored) {
                }
            }
        }
        if (!listError[0].isEmpty()) {
            out.expired = listExpired[0];
            out.error = listError[0];
            return out;
        }
        out.total = rawPackages.size();
        out.stations = stationsBox;
        out.pdsOk = stationsOk[0];
        out.listComplete = listComplete;

        // 3) 整形
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (Map<String, Object> p : rawPackages) {
            PackageItem item = toItem(p, out.stations, out.accountLabel);
            if (item != null) {
                out.packages.add(item);
                seen.add(item.trackingNumber);
                out.seenInList.add(item.trackingNumber);
            }
        }
        // 4) 驿站直投的非淘包裹：PDS 里有、淘宝列表里没有的待取件，按运单号补入（否则会漏件）
        for (Map.Entry<String, StationInfo> e : out.stations.entrySet()) {
            String mailNo = e.getKey();
            StationInfo st = e.getValue();
            if (seen.contains(mailNo)) continue;
            if (st.status == null || st.status.isEmpty()) continue;
            Status stStatus = StatusMapper.mapCainiaoStatus(st.status);
            if (stStatus == Status.DELIVERED || stStatus == Status.RETURNED) continue; // 已取走/退回的不再补入
            PackageItem it = new PackageItem();
            it.trackingNumber = mailNo;
            String company = st.company == null ? "" : st.company;
            it.carrierName = company.isEmpty() ? "未知承运商" : company;
            it.carrierCode = Carriers.codeByName(company);
            if (!it.carrierCode.isEmpty()) it.carrierName = Carriers.nameOf(it.carrierCode);
            it.status = stStatus;
            it.source = "cainiao";
            it.sourceLabel = "菜鸟账号";
            it.fromCainiao = true;
            it.channel = "cainiao";
            it.accountLabel = accountLabel;
            it.stationName = st.station;
            it.stationPhone = st.tel;
            it.stationHours = st.hours;
            it.pickupCode = st.code;
            it.pickupCodeState = st.codeState;
            it.stationInAt = StatusMapper.parseTime(st.time);
            if (it.status == Status.DELIVERED || it.status == Status.RETURNED) {
                it.pickupCode = "";
                it.pickupCodeState = "";
                it.stationInAt = 0;
            }
            if (st.title != null && !st.title.isEmpty()) it.title = st.title;
            if (st.imageUrl != null && !st.imageUrl.isEmpty()) it.imageUrl = st.imageUrl;
            String detail = st.detail == null || st.detail.isEmpty() ? StatusMapper.cainiaoStatusText(st.status) : st.detail;
            List<TrackEvent> events = new ArrayList<>();
            events.add(new TrackEvent(st.time, detail, null));
            it.events = StatusMapper.normalizeEvents(events);
            it.fetchedAt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA).format(new java.util.Date());
            it.updatedAt = it.fetchedAt;
            out.packages.add(it);
        }
        for (Map.Entry<String, StationInfo> e : out.stations.entrySet()) {
            StationInfo st = e.getValue();
            if (st.status != null && !st.status.isEmpty()) {
                Status s = StatusMapper.mapCainiaoStatus(st.status);
                if (s == Status.PICKUP || s == Status.OUT_FOR_DELIVERY) out.stationPending.add(e.getKey());
            }
        }
        out.ok = true;
        return out;
    }

    private static PackageItem toItem(Map<String, Object> p, Map<String, StationInfo> stations, String account) {
        String mailNo = Json.str(p, "mailNo").trim().toUpperCase();
        if (mailNo.isEmpty()) return null;
        PackageItem it = new PackageItem();
        it.trackingNumber = mailNo;
        String company = Json.str(p, "partnerName");
        if (company.isEmpty()) company = Json.str(p, "cpName");
        it.carrierName = company.isEmpty() ? "未知承运商" : company;
        it.carrierCode = Carriers.codeByName(company);
        if (!it.carrierCode.isEmpty() && Carriers.byCode(it.carrierCode) != null) {
            it.carrierName = Carriers.nameOf(it.carrierCode);
        }
        String rawStatus = Json.str(p, "logisticsStatus");
        it.status = StatusMapper.mapCainiaoStatus(rawStatus);
        String statusDesc0 = Json.str(p, "logisticsStatusDesc");
        if (statusDesc0.isEmpty()) statusDesc0 = Json.str(p, "statusDesc");
        if (it.status == Status.UNKNOWN && !rawStatus.isEmpty()) {
            // 未知状态码：按描述文本推断（如 "已签收" / "已取件"）
            Status inferred = StatusMapper.inferStatusFromText(statusDesc0);
            if (inferred == null) inferred = StatusMapper.inferStatusFromText(Json.str(p, "lastLogisticDetail"));
            if (inferred != null) it.status = inferred;
        }
        it.source = "cainiao";
        it.sourceLabel = "菜鸟账号";
        it.fromCainiao = true;
        it.channel = "cainiao";
        it.accountLabel = account;
        // 商品标题与图片（packageItem[].itemTitle + itemPic 等；兼容 guoguoBizPackInfoList 嵌套与 feature 推荐标题）
        applyGoods(p, it);
        String desc = Json.str(p, "logisticsStatusDesc");
        if (desc.isEmpty()) desc = Json.str(p, "statusDesc");
        String detail = Json.str(p, "lastLogisticDetail");
        String modified = Json.str(p, "logisticsGmtModified");
        if (modified.isEmpty()) modified = Json.str(p, "gmtModified");
        String consign = Json.str(p, "consignDate");
        String signed = Json.str(p, "signedDate");
        it.courierPhone = Json.str(p, "postmanMobile");

        // 驿站信息（PDS 合并）
        StationInfo st = stations.get(mailNo);
        if (st != null) {
            it.stationName = st.station;
            it.stationPhone = st.tel;
            it.stationHours = st.hours;
            it.pickupCode = st.code;
            it.pickupCodeState = st.codeState;
            if (it.status == Status.UNKNOWN && !st.status.isEmpty()) it.status = StatusMapper.mapCainiaoStatus(st.status);
            if (it.carrierCode.isEmpty() && !st.company.isEmpty()) {
                it.carrierCode = Carriers.codeByName(st.company);
                if (it.carrierName.isEmpty() || "未知承运商".equals(it.carrierName)) it.carrierName = st.company;
            }
            if (it.title.isEmpty() && st.title != null && !st.title.isEmpty()) it.title = st.title;
            if (it.imageUrl.isEmpty() && st.imageUrl != null && !st.imageUrl.isEmpty()) it.imageUrl = st.imageUrl;
            if (st.detail != null && !st.detail.isEmpty() && detail.isEmpty()) detail = st.detail;
            if (!st.time.isEmpty()) modified = st.time;
            if (it.status == Status.PICKUP || it.status == Status.OUT_FOR_DELIVERY) {
                it.stationInAt = StatusMapper.parseTime(modified);
            }
        }
        // 最新描述兜底
        if (detail.isEmpty()) detail = desc;
        if (detail.isEmpty()) detail = StatusMapper.cainiaoStatusText(rawStatus);
        // 文本兜底：状态码未知或非终态但描述/最新轨迹明确写"已签收/已取件/已取走"，判为已签收
        if (it.status != Status.DELIVERED && it.status != Status.RETURNED) {
            Status byText = StatusMapper.inferStatusFromText(detail);
            if (byText == Status.DELIVERED) it.status = Status.DELIVERED;
        }
        if (it.status == Status.DELIVERED || it.status == Status.RETURNED) {
            // 已签收/退回：清掉取件码与驿站待取状态（避免已取走的件继续挂在"待取件"）
            it.pickupCode = "";
            it.pickupCodeState = "";
            it.stationInAt = 0;
        }

        // 事件：列表接口只给最后一条描述；把关键时间节点也补成事件
        List<TrackEvent> events = new ArrayList<>();
        if (!signed.isEmpty()) events.add(new TrackEvent(signed, "快件已签收", null));
        if (!modified.isEmpty() && !detail.isEmpty()) events.add(new TrackEvent(modified, detail, null));
        else if (!consign.isEmpty()) events.add(new TrackEvent(consign, "快件已揽收", null));
        it.events = StatusMapper.normalizeEvents(events);
        if (it.events.isEmpty() && !detail.isEmpty()) {
            it.events.add(new TrackEvent(modified, detail, null));
        }
        String now = StatusMapper.normalizeTime(java.text.DateFormat.getDateTimeInstance().format(new java.util.Date()));
        // 统一用 yyyy-MM-dd HH:mm:ss
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA);
        it.fetchedAt = fmt.format(new java.util.Date());
        if (modified.isEmpty()) modified = it.fetchedAt;
        it.updatedAt = StatusMapper.normalizeTime(modified);
        return it;
    }

    /** 拉取驿站/取件码；接口失败（非空结果）返回 null，避免调用方把失败误当"没有待取件" */
    private static Map<String, StationInfo> fetchStations(Mtop.CookieJar jar) {
        Map<String, StationInfo> out = new LinkedHashMap<>();
        int page = 1;
        int pageSize = 50;
        while (page <= 10) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("pageSize", pageSize);
            payload.put("currentPage", page);
            payload.put("needTemporality", Boolean.FALSE);
            payload.put("needDynInfo", "{'needFindTemporality':true,'needAppointment':true}");
            Mtop.Result r = Mtop.call(jar, API_PDS, payload, Mtop.HOST_H5, "2.7.4", Mtop.REFERER_H5);
            if (!r.success) {
                if (page == 1) return null; // 首页就失败：视为本次驿站接口不可用
                break;
            }
            Map<String, Object> data = Json.map(r.json, "data");
            Map<String, Object> inner = data.get("data") instanceof Map ? Json.obj(data.get("data")) : data;
            List<Object> pkgs = Json.list(inner, "packages");
            if (pkgs.isEmpty()) break;
            for (Object o : pkgs) {
                Map<String, Object> p = Json.obj(o);
                String mail = Json.str(p, "mailNo").trim().toUpperCase();
                if (mail.isEmpty()) continue;
                Map<String, Object> st = Json.map(p, "packageStation");
                StationInfo info = new StationInfo();
                String rawCode = Json.str(st, "authCode").trim();
                info.code = rawCode;
                info.codeState = "ok";
                if (rawCode.isEmpty() || "needSms".equals(rawCode) || "needCode".equals(rawCode)) {
                    info.code = "";
                    if ("needSms".equals(rawCode) || "needCode".equals(rawCode)) info.codeState = "needSms";
                    else if (Json.bool(st, "canOpenBox", false) || ("false".equals(Json.str(st, "showAuthCode")) && !Json.str(st, "showAuthCode").isEmpty())) info.codeState = "openBox";
                    else info.codeState = "none";
                }
                info.station = Json.str(st, "stationName");
                info.tel = Json.str(st, "mobile");
                info.hours = Json.str(st, "officeTime");
                info.openBox = Json.bool(st, "canOpenBox", false);
                info.status = Json.str(p, "logisticsStatus");
                info.company = Json.str(p, "partnerName");
                info.detail = Json.str(p, "lastLogisticDetail");
                info.time = Json.str(p, "deliveryDate");
                if (info.time.isEmpty()) info.time = Json.str(p, "logisticsGmtModified");
                PackageItem tmp = new PackageItem();
                applyGoods(p, tmp);
                info.title = tmp.title;
                info.imageUrl = tmp.imageUrl;
                out.put(mail, info);
            }
            int total = 0;
            try {
                total = Integer.parseInt(Json.str(inner, "totalPage"));
            } catch (Exception ignored) {
            }
            if ((total > 0 && page >= total) || pkgs.size() < pageSize) break;
            page++;
            sleep(150);
        }
        return out;
    }

    /** 菜鸟商品溯源结果 */
    public static final class GoodsInfo {
        public String name = "";
        public String imageUrl = "";
        public int quantity = 0;
    }

    /**
     * 菜鸟商品溯源：mtop.taobao.logisticstracedetailservice.queryalltrace
     * 需要淘宝买家登录态（游客只有轨迹，没有 packageItems）。
     * 返回运单号对应的商品名与图片（packageItems[].goodsName / itemPic）。
     */
    public static GoodsInfo queryGoods(String cookieRaw, String mailNo) {
        if (cookieRaw == null || cookieRaw.isEmpty() || mailNo == null || mailNo.isEmpty()) return null;
        Mtop.CookieJar jar = new Mtop.CookieJar(cookieRaw);
        String api = "mtop.taobao.logisticstracedetailservice.queryalltrace";
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mailNo", mailNo);
        data.put("appName", "GUOGUO");
        data.put("actor", "RECEIVER");
        data.put("isAccoutOut", true);
        data.put("isShowConsignDetail", true);
        data.put("ignoreInvalidNode", true);
        data.put("isUnique", true);
        data.put("isStandard", true);
        data.put("isShowItem", true);
        data.put("isShowTemporalityService", true);
        data.put("isShowCommonService", true);
        data.put("isStandardActionCode", true);
        data.put("isOrderByAction", true);
        data.put("isShowExpressMan", true);
        data.put("isShowProgressbar", true);
        data.put("isShowLastOneService", true);
        data.put("isShowServiceProvider", true);
        data.put("isShowDeliveryProgress", true);
        Mtop.Result r = Mtop.call(jar, api, data, "acs.m.taobao.com", "2.3.18", "https://page.cainiao.com/");
        if (!r.success) return null;
        Map<String, Object> root = r.json;
        Map<String, Object> d = Json.map(root, "data");
        for (Object po : Json.list(d, "result")) {
            Map<String, Object> parcel = Json.obj(po);
            String pm = Json.str(parcel, "mailNo");
            if (!pm.isEmpty() && !pm.equalsIgnoreCase(mailNo)) continue;
            Map<String, Object> attr = Json.map(parcel, "extPackageAttr");
            if ("false".equalsIgnoreCase(Json.str(attr, "isBuyer"))) continue;
            for (Object io : Json.list(parcel, "packageItems")) {
                Map<String, Object> item = Json.obj(io);
                String name = firstNonEmpty(item, "goodsName", "itemTitle", "title");
                if (name.isEmpty()) continue;
                GoodsInfo g = new GoodsInfo();
                g.name = name;
                g.imageUrl = itemImage(item);
                Object q = item.get("goodsQuantity");
                g.quantity = q instanceof Number ? ((Number) q).intValue() : 0;
                return g;
            }
        }
        return null;
    }

    /** 轻量校验登录态（只拉第一页） */
    public static Mtop.Result check(String cookieRaw) {
        Mtop.CookieJar jar = new Mtop.CookieJar(cookieRaw);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("appName", "MYEXPRESS");
        payload.put("needTemporality", "false");
        payload.put("currentPage", "1");
        payload.put("pageSize", "5");
        return Mtop.call(jar, API_LIST, payload, Mtop.HOST_ACS, "2.6.1", Mtop.REFERER_GUOGUO);
    }

    /** 菜鸟商品图路径（如 i1/O1CN01xxx.jpg）补全为 alicdn 地址；已是 http(s) 地址则规范化 */
    public static String resolveItemImage(String raw) {
        if (raw == null) return "";
        String t = raw.trim().replace("\\/", "/");
        if (t.isEmpty() || "null".equalsIgnoreCase(t)) return "";
        if (t.startsWith("//")) return "https:" + t;
        if (t.startsWith("http://")) return "https://" + t.substring(7);
        if (t.startsWith("https://")) return t;
        if (t.matches("(?:i[0-9]/(?:[0-9]+/)?)?[A-Za-z0-9_!-]{1,260}\\.(?:jpg|jpeg|png|webp|gif|avif)")) {
            return "https://img.alicdn.com/bao/uploaded/" + t;
        }
        return "";
    }

    private static String itemImage(Map<String, Object> item) {
        String[] keys = {"itemPic", "item_pic", "allPicUrl", "recommendPackagePic", "recommend_package_pic", "picUrl", "pic", "imageUrl", "imgUrl", "itemPicUrl", "smallPic", "mainPic", "thumbUrl"};
        for (String k : keys) {
            String v = resolveItemImage(Json.str(item, k));
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    /** 从包裹的 packageItem / guoguoBizPackInfoList[].packageItem / feature 提取商品名与图片 */
    private static void applyGoods(Map<String, Object> p, PackageItem it) {
        List<Object> items = Json.list(p, "packageItem");
        if (items.isEmpty()) {
            for (Object biz : Json.list(p, "guoguoBizPackInfoList")) {
                List<Object> nested = Json.list(Json.obj(biz), "packageItem");
                if (!nested.isEmpty()) {
                    items = nested;
                    break;
                }
            }
        }
        for (Object o : items) {
            Map<String, Object> pi = Json.obj(o);
            if (it.title.isEmpty()) {
                String title = firstNonEmpty(pi, "itemTitle", "item_title", "goodsName", "title");
                if (!title.isEmpty()) it.title = title;
            }
            if (it.imageUrl.isEmpty()) it.imageUrl = itemImage(pi);
            if (!it.title.isEmpty() && !it.imageUrl.isEmpty()) break;
        }
        if (it.title.isEmpty()) {
            Map<String, Object> feature = Json.map(p, "feature");
            if (feature.isEmpty()) feature = Json.map(p, "featureObj");
            String t = firstNonEmpty(feature, "recommendPackageTitle", "recommend_package_title");
            if (!t.isEmpty()) it.title = t;
        }
        if (it.imageUrl.isEmpty()) {
            Map<String, Object> feature = Json.map(p, "feature");
            if (feature.isEmpty()) feature = Json.map(p, "featureObj");
            String img = itemImage(feature);
            if (!img.isEmpty()) it.imageUrl = img;
        }
    }

    private static String firstNonEmpty(Map<String, Object> m, String... keys) {
        for (String k : keys) {
            String v = Json.str(m, k).trim();
            if (!v.isEmpty() && !"null".equals(v)) {
                if (v.startsWith("//")) v = "https:" + v;
                return v;
            }
        }
        return "";
    }

    /** 仅供测试：缩短分页间隔，避免模拟网关测试耗时过长 */
    public static volatile boolean fastModeForTest = false;

    private static void sleep(long ms) {
        try {
            Thread.sleep(fastModeForTest ? Math.min(ms, 10) : ms);
        } catch (InterruptedException ignored) {
        }
    }
}
