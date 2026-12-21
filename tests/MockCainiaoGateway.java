package com.qingyi.express.tests;

import com.qingyi.express.core.Json;
import com.qingyi.express.core.Mtop;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地模拟菜鸟 mtop 网关（仅用于测试 CainiaoClient 的完整链路）：
 * - 校验 mtop 签名（sign = md5(token&t&appKey&data)），签名不对返回 FAIL_SYS_ILLEGAL_ACCESS；
 * - 首次请求（无 token）返回 FAIL_SYS_TOKEN_EMPTY 并通过 Set-Cookie 下发 _m_h5_tk，验证重签重试；
 * - Cookie 里没有 unb=cookie2 有效标记时返回 FAIL_SYS_SESSION_EXPIRED；
 * - 分页返回包裹列表（2 页共 3 件），PDS 接口返回驿站/取件码（含 needSms 降级与驿站直投的非淘包裹）。
 * 返回的数据结构按公开实现（puyiyan/cainiao-express 的字段读取方式）构造。
 */
public final class MockCainiaoGateway {
    private static final String APPKEY = Mtop.APPKEY;
    private static final String VALID_UNB = "2200000001";
    private static final String TOKEN = "mocktoken123_1700000000000";

    private final HttpServer server;
    public int listCalls = 0;
    public int pdsCalls = 0;
    public int tokenEmptyCalls = 0;
    public int signErrors = 0;

    public MockCainiaoGateway() throws IOException {
        this("127.0.0.1");
    }

    public MockCainiaoGateway(String bindHost) throws IOException {
        server = HttpServer.create(new InetSocketAddress(bindHost, 0), 0);
        server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                try {
                    route(ex);
                } catch (Exception e) {
                    respond(ex, "{\"ret\":[\"FAIL_LOCAL::" + e.getMessage() + "\"],\"data\":{}}", null);
                }
            }
        });
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new LinkedHashMap<>();
        if (q == null) return m;
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            if (i < 0) continue;
            try {
                m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return m;
    }

    private static Map<String, String> parseCookies(String header) {
        Map<String, String> m = new LinkedHashMap<>();
        if (header == null) return m;
        for (String kv : header.split(";")) {
            int i = kv.indexOf('=');
            if (i > 0) m.put(kv.substring(0, i).trim(), kv.substring(i + 1).trim());
        }
        return m;
    }

    private void respond(HttpExchange ex, String body, String setCookie) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
        if (setCookie != null) ex.getResponseHeaders().add("Set-Cookie", setCookie);
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    private static String retJson(String ret, Map<String, Object> data) {
        return Json.stringify(Json.mapOf("api", "", "v", "1.0", "ret", java.util.Collections.singletonList(ret), "data", data));
    }

    private void route(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        Map<String, String> cookies = parseCookies(ex.getRequestHeaders().getFirst("Cookie"));
        String api = q.get("api") == null ? "" : q.get("api");
        boolean isPds = api.contains("queryPdsPackageDataList");
        boolean isList = api.contains("querytaobaopackagelist");
        if (!isList && !isPds) {
            respond(ex, retJson("FAIL_SYS_API_NOT_FOUNDED::请求API不存在", new LinkedHashMap<String, Object>()), null);
            return;
        }
        // 登录态校验
        if (!VALID_UNB.equals(cookies.get("unb")) || !"mockcookie2".equals(cookies.get("cookie2"))) {
            respond(ex, retJson("FAIL_SYS_SESSION_EXPIRED::Session过期", new LinkedHashMap<String, Object>()), null);
            return;
        }
        // token 校验：首次无 _m_h5_tk → TOKEN_EMPTY 并下发
        String tk = cookies.get("_m_h5_tk");
        if (tk == null || tk.isEmpty()) {
            tokenEmptyCalls++;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("_m_h5_tk", TOKEN);
            respond(ex, retJson("FAIL_SYS_TOKEN_EMPTY::令牌为空", data), "_m_h5_tk=" + TOKEN + "; Path=/; Domain=taobao.com");
            return;
        }
        // 签名校验
        String token = tk.split("_")[0];
        String t = q.get("t");
        String dataStr = q.get("data");
        String expect = Mtop.md5(token + "&" + t + "&" + APPKEY + "&" + dataStr);
        if (!expect.equals(q.get("sign"))) {
            signErrors++;
            respond(ex, retJson("FAIL_SYS_ILLEGAL_ACCESS::非法请求", new LinkedHashMap<String, Object>()), null);
            return;
        }
        Map<String, Object> payload = Json.parseObject(dataStr);
        if (isList) {
            listCalls++;
            int page = 1;
            try {
                page = Integer.parseInt(Json.str(payload, "currentPage"));
            } catch (Exception ignored) {
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("totalPage", 2);
            List<Object> packages = new ArrayList<>();
            if (page == 1) {
                packages.add(pkg("773123456789012", "申通快递", "AGENT_SIGN", "待取件", "快件已到达【杭州余杭文一西路菜鸟驿站】，请凭取件码领取", "2026-12-20 18:30:00", "2026-12-20 15:00:00", "", "Apple iPhone 16 Pro 手机壳", "13800001111"));
                packages.add(pkg("YT1234567890123", "圆通速递", "SENDING", "派送中", "【上海市】快递员正在为您派送", "2026-12-21 09:10:00", "2026-12-20 11:00:00", "", "蓝牙耳机", "13800001111"));
            } else {
                packages.add(pkg("SF1234567890123", "顺丰速运", "SIGN", "已签收", "您的快件已签收，签收人：本人", "2026-12-19 16:20:00", "2026-12-18 10:00:00", "2026-12-19 16:20:00", "机械键盘", "13800001111"));
            }
            data.put("packages", packages);
            respond(ex, retJson("SUCCESS::调用成功", data), null);
        } else {
            pdsCalls++;
            int page = 1;
            try {
                page = Integer.parseInt(Json.str(payload, "currentPage"));
            } catch (Exception ignored) {
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("totalPage", 1);
            List<Object> packages = new ArrayList<>();
            if (page == 1) {
                // 待取件：有数字取件码
                packages.add(pdsPkg("773123456789012", "申通快递", "AGENT_SIGN", "快件已到达【杭州余杭文一西路菜鸟驿站】，请凭取件码领取", "2026-12-20 18:30:00", "5-1-2038", "杭州余杭文一西路菜鸟驿站", "0571-88886666", "周一至周日 09:00-21:00", false));
                // 驿站直投的非淘包裹（不在淘宝列表里）：needSms 降级
                packages.add(pdsPkg("YD5566778899001", "韵达快递", "STATION", "快件已到站，请及时领取", "2026-12-19 10:00:00", "needSms", "杭州西湖文三路菜鸟驿站", "0571-88887777", "08:00-20:00", false));
                // 柜机：openBox 降级
                packages.add(pdsPkg("JT9988776655443", "极兔速递", "STATION", "快件已存入快递柜", "2026-12-21 08:00:00", "", "丰巢柜·文一西路", "", "", true));
            }
            data.put("packages", packages);
            // 真实接口有时把列表包在 data.data 里，这里模拟一次
            Map<String, Object> wrapped = new LinkedHashMap<>();
            wrapped.put("data", data);
            respond(ex, retJson("SUCCESS::调用成功", wrapped), null);
        }
    }

    private static Map<String, Object> pkg(String mailNo, String partner, String status, String desc, String detail, String modified, String consign, String signed, String title, String postman) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mailNo", mailNo);
        m.put("partnerName", partner);
        m.put("logisticsStatus", status);
        m.put("logisticsStatusDesc", desc);
        m.put("lastLogisticDetail", detail);
        m.put("logisticsGmtModified", modified);
        m.put("consignDate", consign);
        m.put("signedDate", signed);
        m.put("postmanMobile", postman);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("itemTitle", title);
        item.put("itemPic", "i1/O1CN01mock" + mailNo.substring(Math.max(0, mailNo.length() - 4)) + ".jpg");
        List<Object> items = new ArrayList<>();
        items.add(item);
        m.put("packageItem", items);
        return m;
    }

    private static Map<String, Object> pdsPkg(String mailNo, String partner, String status, String detail, String time, String authCode, String station, String mobile, String hours, boolean openBox) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mailNo", mailNo);
        m.put("partnerName", partner);
        m.put("logisticsStatus", status);
        m.put("lastLogisticDetail", detail);
        m.put("logisticsGmtModified", time);
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("authCode", authCode);
        st.put("stationName", station);
        st.put("mobile", mobile);
        st.put("officeTime", hours);
        st.put("canOpenBox", openBox);
        st.put("showAuthCode", !openBox);
        m.put("packageStation", st);
        if (mailNo.endsWith("001")) {
            Map<String, Object> nestedItem = new LinkedHashMap<>();
            nestedItem.put("itemTitle", "驿站直投商品");
            nestedItem.put("itemPic", "https://img.alicdn.com/bao/uploaded/i2/O1CN01direct.jpg");
            Map<String, Object> biz = new LinkedHashMap<>();
            biz.put("packageItem", java.util.Collections.singletonList(nestedItem));
            m.put("guoguoBizPackInfoList", java.util.Collections.singletonList(biz));
        } else if (mailNo.endsWith("443")) {
            Map<String, Object> feature = new LinkedHashMap<>();
            feature.put("recommendPackageTitle", "柜机包裹商品");
            feature.put("recommendPackagePic", "i3/O1CN01locker.png");
            m.put("feature", feature);
        }
        return m;
    }
}
