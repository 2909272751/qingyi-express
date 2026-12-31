package com.qingyi.express.core;

import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Model.TrackEvent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 拼多多客户端（纯 HTTP，使用登录后保存的 Cookie）：
 * 1) 订单列表：GET mobile.yangkeduo.com/orders.html，解析页面内嵌的 window.rawData.ordersStore.orders
 *    （orderSn、trackingNumber、shippingName、orderStatusPrompt、orderGoods[].goodsName/thumbUrl/imageUrl）；
 * 2) 驿站取件：POST api.pinduoduo.com/api/express_trackbox/station/package（AccessToken + Cookie），
 *    解析 combine_list[].combine_track_list[] 的 tracking_number / pick_code / 驿站名。
 * 字段与流程参考公开实现 bilezhou/homeassistant-guotrace。
 */
public final class PddClient {
    private PddClient() {
    }

    public static final String ORDERS_URL = "https://mobile.yangkeduo.com/orders.html";
    public static final String API_BASE = "https://api.pinduoduo.com";
    public static final String UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";
    public static final String REFERER = "https://m.pinduoduo.net/mdkd/package?tab=ID_CODE";

    public static final class FetchResult {
        public boolean ok;
        public boolean expired;
        public String error = "";
        public List<PackageItem> items = new ArrayList<>();
    }

    public static String cookieValue(String cookie, String name) {
        if (cookie == null) return "";
        for (String kv : cookie.split(";")) {
            int i = kv.indexOf('=');
            if (i > 0 && kv.substring(0, i).trim().equals(name)) return kv.substring(i + 1).trim();
        }
        return "";
    }

    public static boolean hasLogin(String cookie) {
        return !cookieValue(cookie, "PDDAccessToken").isEmpty()
                && (!cookieValue(cookie, "pdd_user_id").isEmpty() || !cookieValue(cookie, "pdduid").isEmpty());
    }

    /** 拉取订单列表（解析内嵌 JSON） */
    public static FetchResult fetchOrders(String cookie) {
        FetchResult out = new FetchResult();
        if (!hasLogin(cookie)) {
            out.expired = true;
            out.error = "拼多多未登录";
            return out;
        }
        try {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Cookie", cookie);
            h.put("User-Agent", UA);
            h.put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            h.put("Referer", "https://mobile.yangkeduo.com/");
            Http.Response resp = Http.get(ORDERS_URL, h, 15000);
            if (resp.code == 401 || resp.code == 403) {
                out.expired = true;
                out.error = "拼多多登录已失效，请重新扫码登录";
                return out;
            }
            if (resp.code != 200) {
                out.error = "拼多多订单页暂时无法读取（HTTP " + resp.code + "）";
                return out;
            }
            List<PackageItem> list = parseOrdersHtml(resp.body);
            if (list == null) {
                // 页面被重定向到登录页或没有 rawData
                if (resp.body != null && (resp.body.contains("login.html") || resp.body.contains("请先登录"))) {
                    out.expired = true;
                    out.error = "拼多多登录已失效，请重新扫码登录";
                } else {
                    out.error = "拼多多订单页没有有效列表";
                }
                return out;
            }
            out.items = list;
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接拼多多";
            return out;
        }
    }

    /** 解析订单页 HTML 中 window.rawData 的 ordersStore.orders */
    public static List<PackageItem> parseOrdersHtml(String html) {
        if (html == null) return null;
        int idx = html.indexOf("rawData");
        if (idx < 0) return null;
        int eq = html.indexOf('=', idx);
        if (eq < 0) return null;
        int brace = html.indexOf('{', eq);
        if (brace < 0) return null;
        // 用括号配平截取 JSON 对象（避免解析整页）
        String json = extractJsonObject(html, brace);
        if (json == null) return null;
        Map<String, Object> root = Json.parseObject(json);
        Map<String, Object> store = Json.map(root, "ordersStore");
        if (store.isEmpty()) return null;
        List<PackageItem> out = new ArrayList<>();
        for (Object o : Json.list(store, "orders")) {
            Map<String, Object> row = Json.obj(o);
            String tracking = Json.str(row, "trackingNumber").trim().toUpperCase();
            String orderSn = Json.str(row, "orderSn");
            if (tracking.isEmpty() || tracking.equals(orderSn) || !tracking.matches("^[A-Z0-9]{8,30}$")) continue;
            String prompt = Json.str(row, "orderStatusPrompt");
            if (prompt.contains("取消") || prompt.contains("关闭") || prompt.contains("退款") || prompt.contains("待付款") || prompt.contains("未支付")) continue;
            PackageItem p = new PackageItem();
            p.trackingNumber = tracking;
            p.carrierName = Json.str(row, "shippingName");
            if (p.carrierName.isEmpty()) p.carrierName = "拼多多快递";
            p.carrierCode = Carriers.codeByName(p.carrierName);
            if (!p.carrierCode.isEmpty()) p.carrierName = Carriers.nameOf(p.carrierCode);
            // 商品与图片
            for (Object go : Json.list(row, "orderGoods")) {
                Map<String, Object> g = Json.obj(go);
                String name = Json.str(g, "goodsName");
                if (!name.isEmpty()) {
                    p.title = name.length() > 60 ? name.substring(0, 60) + "…" : name;
                    String img = Json.str(g, "thumbUrl");
                    if (img.isEmpty()) img = Json.str(g, "imageUrl");
                    if (img.startsWith("//")) img = "https:" + img;
                    if (img.startsWith("http")) p.imageUrl = img;
                    break;
                }
            }
            // 状态
            String receive = Json.str(row, "receiveTime");
            String sent = Json.str(row, "shippingTime");
            boolean received = !receive.isEmpty() && !"0".equals(receive) && !"-1".equals(receive);
            boolean shipped = !sent.isEmpty() && !"0".equals(sent) && !"-1".equals(sent);
            Status st;
            if (prompt.matches(".*(交易成功|已评价|待评价|已收货|已签收|已完成).*") && received) st = Status.DELIVERED;
            else if (prompt.contains("派送") || prompt.contains("配送中")) st = Status.OUT_FOR_DELIVERY;
            else if (prompt.contains("待收货") || prompt.contains("已发货") || prompt.contains("运输中")) st = Status.IN_TRANSIT;
            else if (prompt.contains("待发货") || prompt.contains("等待商家发货")) st = Status.PICKED_UP;
            else st = Status.IN_TRANSIT;
            p.status = st;
            List<TrackEvent> events = new ArrayList<>();
            if (!prompt.isEmpty()) {
                String t = received ? receive : (shipped ? sent : "");
                events.add(new TrackEvent(t, prompt, null));
            }
            p.events = StatusMapper.normalizeEvents(events);
            p.source = "pdd";
            p.sourceLabel = "拼多多";
            p.fromCainiao = true;
            p.channel = "pdd";
            p.accountLabel = "拼多多";
            p.fetchedAt = Store.nowIso();
            p.updatedAt = p.fetchedAt;
            out.add(p);
        }
        return out;
    }

    /** 从 start 处的 '{' 开始做括号配平，返回完整 JSON 对象字符串 */
    static String extractJsonObject(String s, int start) {
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') inStr = true;
            else if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return s.substring(start, i + 1);
            }
        }
        return null;
    }

    /**
     * 拉取拼多多驿站取件码（可选增强，失败不影响订单列表）。
     * 失败返回 null（而不是空 map）：调用方据此区分"驿站接口不可用"与"驿站里确实没有件"，
     * 避免接口失败时把待取件误判成已取走。
     */
    public static Map<String, String[]> fetchStationCodes(String cookie) {
        Map<String, String[]> out = new LinkedHashMap<>();
        if (!hasLogin(cookie)) return null;
        try {
            String token = cookieValue(cookie, "PDDAccessToken");
            Map<String, String> h = new LinkedHashMap<>();
            h.put("AccessToken", token);
            h.put("Referer", REFERER);
            h.put("User-Agent", UA);
            h.put("Accept", "application/json");
            h.put("Cookie", cookie);
            String body = "{\"entry_source\":\"9\",\"dynamic_qrcode\":false,\"install_token\":\"\",\"dp_source\":\"\",\"redirect_app\":false}";
            Http.Response resp = Http.postJson(API_BASE + "/api/express_trackbox/station/package", h, body, 12000);
            if (resp.code != 200) return null;
            Map<String, Object> root = Json.parseObject(resp.body);
            if (!Json.bool(root, "success", false)) return null;
            Map<String, Object> result = Json.map(root, "result");
            List<Object> groups = Json.list(result, "combine_list");
            if (groups.isEmpty()) groups = Json.list(result, "combineList");
            for (Object go : groups) {
                Map<String, Object> group = Json.obj(go);
                String station = Json.str(group, "station_name");
                if (station.isEmpty()) station = Json.str(group, "company_name");
                List<Object> rows = Json.list(group, "combine_track_list");
                if (rows.isEmpty()) rows = Json.list(group, "combineTrackList");
                for (Object ro : rows) {
                    Map<String, Object> row = Json.obj(ro);
                    String tracking = Json.str(row, "tracking_number").trim().toUpperCase();
                    if (tracking.isEmpty()) tracking = Json.str(row, "mail_no").trim().toUpperCase();
                    if (tracking.isEmpty()) continue;
                    String code = firstCode(row);
                    String st = station;
                    if (st.isEmpty()) st = Json.str(row, "station_name");
                    if (!code.isEmpty() || !st.isEmpty()) out.put(tracking, new String[]{code, st});
                }
            }
        } catch (IOException e) {
            return null;
        }
        return out;
    }

    private static String firstCode(Map<String, Object> row) {
        String[] keys = {"stationOrderPickUpCode", "pickUpCode", "pickupCode", "pickup_code", "pick_code", "pickCode"};
        for (String k : keys) {
            String v = Json.str(row, k).trim();
            if (!v.isEmpty() && !"0".equals(v) && !"-1".equals(v) && !"null".equals(v) && v.length() <= 24) return v;
        }
        Map<String, Object> station = Json.map(row, "packageStation");
        if (!station.isEmpty()) {
            String v = Json.str(station, "authCode").trim();
            if (!v.isEmpty() && !"0".equals(v) && !"-1".equals(v) && v.length() <= 24) return v;
        }
        return "";
    }
}
