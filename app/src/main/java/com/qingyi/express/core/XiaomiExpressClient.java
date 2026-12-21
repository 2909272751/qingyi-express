package com.qingyi.express.core;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 小米快递（小米智能助理聚合）客户端：
 * 小米账号网页登录态（Cookie: userId / passToken / deviceId）→ serviceLogin 换 serviceToken
 * → AES-128-ECB 加密请求 /cpa/express/v2/getList 按手机号拉取包裹列表（含取件码、驿站）。
 * 流程参考公开实现（Mac-XK/parcel-assistant 的 XiaomiService.swift）。
 */
public final class XiaomiExpressClient {
    private XiaomiExpressClient() {
    }

    public static final String HOST = "https://verca.xpa.assistant.miui.com";
    public static final String AES_KEY = "d101b17c77ff93cs";
    public static final String SIGN_SALT = "77eb2e8a5755abd016c0d69ba74b219c";
    public static final int PA_VERSION = 25000031;
    public static final String UA_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";

    public static final class TokenResult {
        public boolean ok;
        public String serviceToken = "";
        public String cUserId = "";
        public String error = "";
    }

    public static final class MiItem {
        public String mailNo = "";
        public String cpCode = "";
        public String cpName = "";
        public int state = 0;
        public int stateNum = 0;
        public String stateDesc = "";
        public String stationName = "";
        public String address = "";
        public String pickupCode = "";
        public String productName = "";
        public String logisticsUpdateTime = "";
        public String iconUrl = "";
        public String phone = "";
        public String provider = "";
        public List<String[]> details = new ArrayList<>(); // [time, desc]
    }

    public static final class ListResult {
        public boolean ok;
        public boolean tokenExpired;
        public String error = "";
        public List<MiItem> items = new ArrayList<>();
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String cookieHeader(String userId, String passToken, String deviceId) {
        return "userId=" + enc(userId) + "; passToken=" + enc(passToken) + "; deviceId=" + enc(deviceId);
    }

    /** 用 passToken 换 serviceToken（serviceLogin → 302 的 Set-Cookie） */
    public static TokenResult mintToken(String userId, String passToken, String deviceId) {
        TokenResult out = new TokenResult();
        if (userId.isEmpty() || passToken.isEmpty()) {
            out.error = "小米登录态不完整，请重新登录";
            return out;
        }
        try {
            String cookie = cookieHeader(userId, passToken, deviceId);
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Cookie", cookie);
            Http.Response r1 = Http.get("https://account.xiaomi.com/pass/serviceLogin?sid=assistant&_json=true&_appName=com.miui.personalassistant&_locale=zh_CN", h, 15000);
            String text = r1.body == null ? "" : r1.body;
            int start = text.indexOf('{');
            if (start < 0) {
                out.error = "小米 serviceLogin 返回异常";
                return out;
            }
            Map<String, Object> obj = Json.parseObject(text.substring(start));
            long code = obj.get("code") instanceof Number ? ((Number) obj.get("code")).longValue() : -1;
            if (code != 0) {
                out.error = "小米 serviceLogin 失败：" + Json.str(obj, "desc");
                return out;
            }
            String ssecurity = Json.str(obj, "ssecurity");
            String nonce = Json.str(obj, "nonce");
            String location = Json.str(obj, "location");
            String cUserId = Json.str(obj, "cUserId");
            if (location.isEmpty() || ssecurity.isEmpty()) {
                out.error = "小米返回缺少 location";
                return out;
            }
            String clientSign = Crypto.sha1Base64("nonce=" + nonce + "&" + ssecurity);
            String sep = location.contains("?") ? "&" : "?";
            String stsUrl = location + sep + "clientSign=" + enc(clientSign) + "&_userIdNeedEncrypt=true";
            Map<String, String> h2 = new LinkedHashMap<>();
            h2.put("Cookie", cookie);
            Http.Response r2 = Http.get(stsUrl, h2, 15000);
            String token = "";
            for (String sc : r2.setCookies) {
                if (sc == null) continue;
                String kv = sc.split(";")[0];
                int i = kv.indexOf('=');
                if (i > 0 && kv.substring(0, i).trim().endsWith("serviceToken")) token = kv.substring(i + 1).trim();
            }
            if (token.isEmpty()) {
                out.error = "小米返回空令牌，可能账号风控，请重新登录";
                return out;
            }
            out.ok = true;
            out.serviceToken = token;
            out.cUserId = cUserId;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接小米";
            return out;
        }
    }

    private static String wrapBody(String plain, String userId) {
        Map<String, Object> env = new LinkedHashMap<>();
        env.put("terminal", "phone");
        env.put("assistantVersion", PA_VERSION);
        env.put("launchVersion", 0);
        env.put("androidVersion", "14");
        env.put("androidSdkVersion", 34);
        env.put("miuiType", "stable");
        env.put("phoneModel", "2210132C");
        env.put("phoneDevice", "sky");
        env.put("connectionType", "WIFI");
        env.put("miuiVersionName", "V14");
        env.put("miuiVersion", "14.0.6");
        env.put("osVersionName", "HyperOS 1.0");
        env.put("osVersion", "1.0");
        env.put("miSettingsVersionName", "");
        env.put("miSettingsVersionCode", 0);
        env.put("timeZone", "Asia/Shanghai");
        env.put("language", "zh");
        env.put("country", "CN");
        env.put("screen", 1);
        env.put("coordinate", "");
        env.put("reqId", randomHex(32));
        env.put("ip", "");
        env.put("cpuArchitecture", "arm64");
        env.put("marketVersion", 0);
        env.put("os", "");
        env.put("clientFlag", 0);
        env.put("hwVersion", "");
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> userSignal = new LinkedHashMap<>();
        userSignal.put("oaid", "");
        userSignal.put("vaid", "");
        userSignal.put("userId", userId);
        Map<String, Object> timeSignal = new LinkedHashMap<>();
        timeSignal.put("clientTs", String.valueOf(System.currentTimeMillis()));
        timeSignal.put("timeZone", "中国标准时间");
        root.put("userSignal", userSignal);
        root.put("environmentSignal", env);
        root.put("timeSignal", timeSignal);
        root.put("eventSignal", Json.parseObject(plain));
        return Json.stringify(root);
    }

    private static String randomHex(int n) {
        StringBuilder sb = new StringBuilder();
        java.util.Random r = new java.util.Random();
        for (int i = 0; i < n; i++) sb.append(Integer.toHexString(r.nextInt(16)));
        return sb.toString();
    }

    private static Map<String, Object> post(String serviceToken, String userId, String path, Map<String, Object> event) throws IOException {
        String eventText = Json.stringify(event);
        String wrapped = wrapBody(eventText, userId);
        byte[] enc = Crypto.aesEcb(wrapped.getBytes(java.nio.charset.StandardCharsets.UTF_8), AES_KEY, false);
        if (enc == null) throw new IOException("AES 加密失败");
        String body = Base64Codec.encode(enc);
        byte[] encPathBytes = Crypto.aesEcb(path.getBytes(java.nio.charset.StandardCharsets.UTF_8), AES_KEY, false);
        if (encPathBytes == null) throw new IOException("AES 加密失败");
        String encPath = Base64Codec.encode(encPathBytes);
        String sign = Crypto.sha1Hex("yellowpage_encparam" + encPath + SIGN_SALT).toUpperCase(java.util.Locale.US);
        String url = HOST + path + "?version=" + PA_VERSION + "&appkey=yellowpage&yellowpage_encparam=" + enc(encPath) + "&sign=" + sign + "&_encparam=" + enc(encPath);
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Cookie", "serviceToken=" + serviceToken + "; cUserId=" + userId);
        Http.Response resp = Http.postJson(url, h, body, 15000);
        Map<String, Object> root = Json.parseObject(resp.body);
        Object data = root.get("data");
        if (data instanceof String && !((String) data).isEmpty() && !"null".equals(data)) {
            byte[] dec = Crypto.aesEcb(Base64Codec.decode((String) data), AES_KEY, true);
            if (dec != null) {
                String plain = new String(dec, java.nio.charset.StandardCharsets.UTF_8);
                Map<String, Object> obj = Json.parseObject(plain);
                if (!obj.isEmpty()) root.put("data", obj);
            }
        }
        return root;
    }

    /** 拉取包裹列表（按手机号） */
    public static ListResult fetchList(String serviceToken, String userId, List<String> phones) {
        ListResult out = new ListResult();
        if (serviceToken == null || serviceToken.isEmpty()) {
            out.tokenExpired = true;
            out.error = "小米未登录";
            return out;
        }
        if (phones == null || phones.isEmpty()) {
            out.error = "请先在设置里填写要查询的小米手机号";
            return out;
        }
        try {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("limit", 29);
            info.put("phones", phones);
            info.put("deletedMailNos", new ArrayList<>());
            info.put("modifiedMailNos", new ArrayList<>());
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("info", info);
            Map<String, Object> root = post(serviceToken, userId, "/cpa/express/v2/getList", event);
            Object code = root.get("code");
            long c = code instanceof Number ? ((Number) code).longValue() : 0;
            Map<String, Object> status = Json.map(root, "status");
            long sc = status.get("code") instanceof Number ? ((Number) status.get("code")).longValue() : 0;
            if (c != 0 || sc != 0) {
                String raw = Json.stringify(root);
                if (raw.contains("401") || raw.contains("token") || raw.contains("登录")) {
                    out.tokenExpired = true;
                }
                out.error = "小米列表失败：" + (raw.length() > 100 ? raw.substring(0, 100) : raw);
                return out;
            }
            Map<String, Object> data = Json.map(root, "data");
            List<Object> list = Json.list(data, "expressList");
            if (list.isEmpty()) list = Json.list(Json.map(data, "info"), "list");
            if (list.isEmpty()) list = Json.list(data, "list");
            for (Object o : list) {
                Map<String, Object> it = Json.obj(o);
                MiItem m = new MiItem();
                m.mailNo = first(it, "mailNo", "mail_no");
                m.cpCode = first(it, "cpCode", "cp_code");
                m.cpName = first(it, "cpName", "cp_name");
                // 小米 getList：state 是中文状态描述，stateNum 是状态码
                m.stateDesc = first(it, "state", "stateDesc", "state_desc");
                Object sn = it.get("stateNum");
                m.stateNum = sn instanceof Number ? ((Number) sn).intValue() : 0;
                m.state = m.stateNum;
                m.stationName = first(it, "stationName", "station_name");
                m.address = first(it, "address");
                m.pickupCode = first(it, "pickupCode", "pickup_code");
                m.productName = first(it, "productName", "product_name");
                m.logisticsUpdateTime = first(it, "logisticsUpdateTime", "logistics_update_time");
                m.iconUrl = first(it, "iconUrl", "icon_url");
                if (m.iconUrl.startsWith("//")) m.iconUrl = "https:" + m.iconUrl;
                m.phone = first(it, "phone");
                m.provider = first(it, "provider");
                for (Object d : Json.list(it, "details")) {
                    Map<String, Object> dm = Json.obj(d);
                    String desc = Json.str(dm, "desc");
                    String time = Json.str(dm, "time");
                    if (!desc.isEmpty() || !time.isEmpty()) m.details.add(new String[]{time, desc});
                }
                out.items.add(m);
            }
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接小米快递";
            return out;
        }
    }

    // ---------- 小米账号扫码授权（手机「小米账号/米家」App 扫码确认，不输密码、不影响手机登录） ----------

    public static final class QrChallenge {
        public boolean ok;
        public String error = "";
        public String imageUrl = "";   // 二维码 PNG 地址
        public String pollUrl = "";    // 长轮询地址 lp
        public String loginUrl = "";   // 手机扫码后的确认地址
        public byte[] qrPng;           // 二维码图片数据
        public Mtop.CookieJar jar = new Mtop.CookieJar();
    }

    public static final class QrPoll {
        public String state = "NEW"; // NEW / SCANNED / CONFIRMED / EXPIRED / CANCELED / ERROR
        public String message = "";
        public String serviceToken = "";
        public String cUserId = "";
    }

    private static String stripPrefix(String body) {
        if (body == null) return "";
        String t = body.trim();
        if (t.startsWith("&&&START&&&")) t = t.substring("&&&START&&&".length());
        return t;
    }

    /** 第 1 步：生成小米登录二维码（account.xiaomi.com/pass/serviceLogin → longPolling/loginUrl） */
    public static QrChallenge createQrChallenge() {
        QrChallenge out = new QrChallenge();
        try {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Accept", "application/json,text/plain,*/*");
            Http.Response r1 = Http.get("https://account.xiaomi.com/pass/serviceLogin?sid=assistant&_json=true&_locale=zh_CN", h, 15000);
            out.jar.updateFromSetCookies(r1.setCookies);
            Map<String, Object> d1 = Json.parseObject(stripPrefix(r1.body));
            String location = Json.str(d1, "location");
            if (location.isEmpty()) {
                out.error = "小米登录服务返回异常";
                return out;
            }
            Map<String, String> qp = parseQuery(location);
            qp.put("_hasLogo", "false");
            qp.put("_qrsize", "240");
            qp.put("_dc", String.valueOf(System.currentTimeMillis()));
            StringBuilder qs = new StringBuilder();
            for (Map.Entry<String, String> e : qp.entrySet()) {
                if (qs.length() > 0) qs.append('&');
                qs.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
            }
            Map<String, String> h2 = new LinkedHashMap<>();
            h2.put("Accept", "application/json,text/plain,*/*");
            h2.put("Cookie", out.jar.toHeader());
            Http.Response r2 = Http.get("https://account.xiaomi.com/longPolling/loginUrl?" + qs, h2, 15000);
            out.jar.updateFromSetCookies(r2.setCookies);
            Map<String, Object> d2 = Json.parseObject(stripPrefix(r2.body));
            if (!"0".equals(Json.str(d2, "code"))) {
                out.error = "无法生成小米登录二维码：" + Json.str(d2, "desc");
                return out;
            }
            out.loginUrl = Json.str(d2, "loginUrl");
            out.pollUrl = Json.str(d2, "lp");
            out.imageUrl = Json.str(d2, "qr");
            if (out.imageUrl.isEmpty() || out.pollUrl.isEmpty()) {
                out.error = "小米扫码缺少授权参数";
                return out;
            }
            Map<String, String> h3 = new LinkedHashMap<>();
            h3.put("Accept", "image/png");
            Http.Response img = Http.get(out.imageUrl, h3, 15000);
            if (img.code != 200 || img.raw == null || img.raw.length < 100) {
                out.error = "小米没有返回可用的二维码";
                return out;
            }
            out.qrPng = img.raw;
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接小米登录服务";
            return out;
        }
    }

    /**
     * 第 2 步：轮询扫码状态。
     * lp 是长轮询地址：未确认时请求会挂起，直到扫码确认或 5 分钟超时（服务端超时返回 70031/过期）。
     * 关键点：
     *  - 客户端每次请求只等 25 秒，读超时只代表"还没人确认"，继续下一次长轮询即可，不能判为过期；
     *  - 只有服务端明确返回过期（code 70031 / 描述含 expired/过期/失效）或取消（70032）才结束；
     *  - 确认成功时返回 code=0 + location（回调 api.assistant.miui.com/sts）+ nonce/ssecurity/cUserId。
     */
    public static QrPoll pollQr(QrChallenge ch) {
        QrPoll out = new QrPoll();
        if (ch == null || !ch.ok) {
            out.state = "ERROR";
            out.message = "二维码未生成";
            return out;
        }
        try {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Accept", "application/json,text/plain,*/*");
            h.put("Cookie", ch.jar.toHeader());
            Http.Response r = Http.get(ch.pollUrl, h, 25000);
            if (r.code == 429) {
                out.state = "NEW";
                return out;
            }
            Map<String, Object> d = Json.parseObject(stripPrefix(r.body));
            String code = Json.str(d, "code");
            if ("70031".equals(code)) {
                out.state = "EXPIRED";
                out.message = "二维码已过期";
                return out;
            }
            if ("70032".equals(code)) {
                out.state = "CANCELED";
                out.message = "已在手机上取消";
                return out;
            }
            String callback = Json.str(d, "location");
            if ("0".equals(code) || (!callback.isEmpty() && callback.contains("/sts"))) {
                if (!callback.startsWith("https://")) {
                    out.state = "NEW";
                    return out;
                }
                String nonce = Json.str(d, "nonce");
                String ssecurity = Json.str(d, "ssecurity");
                if (!nonce.isEmpty() && !ssecurity.isEmpty()) {
                    String sig = Crypto.sha1Base64("nonce=" + nonce + "&" + ssecurity);
                    callback += (callback.contains("?") ? "&" : "?") + "clientSign=" + enc(sig) + "&_userIdNeedEncrypt=true";
                }
                Map<String, String> h2 = new LinkedHashMap<>();
                h2.put("Accept", "application/json,text/plain,*/*");
                Http.Response cb = Http.get(callback, h2, 15000);
                Mtop.CookieJar cj = new Mtop.CookieJar();
                cj.updateFromSetCookies(cb.setCookies);
                String token = cj.get("assistant_serviceToken");
                if (token == null || token.isEmpty()) token = cj.get("serviceToken");
                if (token == null || token.isEmpty()) token = cj.get("miconnect_serviceToken");
                String user = Json.str(d, "cUserId");
                if (user.isEmpty()) user = cj.get("cUserId");
                if (token == null || token.isEmpty() || user == null || user.isEmpty()) {
                    out.state = "ERROR";
                    out.message = "小米未签发快递服务会话";
                    return out;
                }
                out.state = "CONFIRMED";
                out.serviceToken = token;
                out.cUserId = user;
                return out;
            }
            String desc = Json.str(d, "desc");
            if (desc.isEmpty()) desc = Json.str(d, "description");
            String reason = desc.toLowerCase();
            if (reason.contains("expired") || reason.contains("过期") || reason.contains("失效")) {
                out.state = "EXPIRED";
                out.message = "二维码已过期";
                return out;
            }
            if (reason.contains("cancel") || reason.contains("取消")) {
                out.state = "CANCELED";
                out.message = "已在手机上取消";
                return out;
            }
            out.state = "NEW";
            return out;
        } catch (IOException e) {
            // 读超时：长轮询还在挂起，说明还没人扫码确认
            out.state = "NEW";
            return out;
        }
    }

    private static Map<String, String> parseQuery(String url) {
        Map<String, String> m = new LinkedHashMap<>();
        int q = url.indexOf('?');
        if (q < 0) return m;
        String s = url.substring(q + 1);
        int hash = s.indexOf('#');
        if (hash >= 0) s = s.substring(0, hash);
        for (String kv : s.split("&")) {
            int i = kv.indexOf('=');
            if (i <= 0) continue;
            try {
                m.put(java.net.URLDecoder.decode(kv.substring(0, i), "UTF-8"), java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return m;
    }

    private static String first(Map<String, Object> m, String... keys) {
        for (String k : keys) {
            String v = Json.str(m, k);
            if (!v.isEmpty() && !"null".equals(v)) return v;
        }
        return "";
    }
}
