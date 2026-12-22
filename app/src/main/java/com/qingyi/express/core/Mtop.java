package com.qingyi.express.core;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 淘宝/菜鸟 H5 mtop 网关客户端。
 * 签名算法（公开的 H5 规则）：sign = md5(token & t & appKey & data)，
 * 其中 token 取自 Cookie 的 _m_h5_tk 下划线前部分。
 */
public final class Mtop {
    private Mtop() {
    }

    public static final String APPKEY = "12574478";
    public static final String UA_IPHONE =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1";
    public static final String HOST_ACS = "acs.m.taobao.com";
    public static final String HOST_H5 = "h5api.m.taobao.com";
    public static final String REFERER_GUOGUO = "https://page.cainiao.com/guoguo/app-myexpress-taobao/";
    public static final String REFERER_H5 = "https://h5.m.taobao.com/";

    /**
     * 仅供测试使用的网关覆盖：{host, scheme, port}（例如本地模拟菜鸟网关）。
     * 生产环境保持 null，走真实 https://{host}。
     */
    public static volatile String[] gatewayOverride = null;

    /** 仅供测试：覆盖 mtop 网关（scheme、host、port），传 null 恢复真实网关 */
    public static void setGatewayOverrideForTest(String scheme, String host, int port) {
        gatewayOverride = scheme == null ? null : new String[]{scheme, host, String.valueOf(port)};
    }

    public static final class CookieJar {
        private final Map<String, String> data = new LinkedHashMap<>();

        public CookieJar() {
        }

        public CookieJar(String raw) {
            load(raw);
        }

        public synchronized void load(String raw) {
            if (raw == null) return;
            for (String kv : raw.split(";")) {
                String s = kv.trim();
                int i = s.indexOf('=');
                if (i > 0) data.put(s.substring(0, i).trim(), s.substring(i + 1).trim());
            }
        }

        public synchronized void put(String k, String v) {
            if (k != null && v != null) data.put(k, v);
        }

        public synchronized String get(String k) {
            return data.get(k);
        }

        public synchronized boolean has(String k) {
            String v = data.get(k);
            return v != null && !v.isEmpty();
        }

        public synchronized void updateFromSetCookies(java.util.List<String> setCookies) {
            if (setCookies == null) return;
            for (String sc : setCookies) {
                if (sc == null) continue;
                int semi = sc.indexOf(';');
                String kv = semi > 0 ? sc.substring(0, semi) : sc;
                int i = kv.indexOf('=');
                if (i > 0) data.put(kv.substring(0, i).trim(), kv.substring(i + 1).trim());
            }
        }

        public synchronized String toHeader() {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : data.entrySet()) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            return sb.toString();
        }
    }

    public static final class Result {
        public boolean success;
        public String ret = "";
        public Map<String, Object> json = new LinkedHashMap<>();
        public String error = "";

        public boolean sessionExpired() {
            return ret.contains("SESSION_EXPIRED") || ret.contains("SESSION_EXPIRED") || ret.contains("FAIL_SYS_SESSION");
        }

        public boolean tokenError() {
            return ret.contains("TOKEN_EMPTY") || ret.contains("TOKEN_EXPIRED") || ret.contains("TOKEN_EXOIRED") || ret.contains("FAIL_SYS_TOKEN");
        }
    }

    public static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 调用 mtop 接口；遇到 TOKEN 类错误会自动重签重试（最多 3 次），并用响应下发的新 token 更新 jar。
     */
    public static Result call(CookieJar jar, String api, Map<String, Object> payload, String host, String jsv, String referer) {
        Result last = new Result();
        for (int attempt = 0; attempt < 3; attempt++) {
            String token = "";
            String tk = jar.get("_m_h5_tk");
            if (tk != null) token = tk.split("_")[0];
            String t = String.valueOf(System.currentTimeMillis());
            String data = Json.stringify(payload);
            String sign = md5(token + "&" + t + "&" + APPKEY + "&" + data);
            StringBuilder qs = new StringBuilder();
            qs.append("jsv=").append(enc(jsv));
            qs.append("&appKey=").append(APPKEY);
            qs.append("&t=").append(t);
            qs.append("&sign=").append(sign);
            qs.append("&api=").append(enc(api));
            qs.append("&v=1.0");
            qs.append("&type=originaljson&dataType=json");
            qs.append("&data=").append(enc(data));
            String url;
            String[] gw = gatewayOverride;
            if (gw != null) {
                url = gw[0] + "://" + gw[1] + ":" + gw[2] + "/h5/" + api.toLowerCase() + "/1.0/?" + qs;
            } else {
                url = "https://" + host + "/h5/" + api.toLowerCase() + "/1.0/?" + qs;
            }

            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Referer", referer);
            headers.put("Cookie", jar.toHeader());
            headers.put("Accept", "application/json");
            headers.put("User-Agent", UA_IPHONE);

            Result r = new Result();
            try {
                Http.Response resp = Http.get(url, headers, 15000);
                jar.updateFromSetCookies(resp.setCookies);
                if (resp.code != 200) {
                    r.error = "HTTP " + resp.code;
                    r.ret = r.error;
                    return r;
                }
                r.json = Json.parseObject(resp.body);
                Object retObj = r.json.get("ret");
                r.ret = (retObj instanceof java.util.List && !((java.util.List<?>) retObj).isEmpty())
                        ? String.valueOf(((java.util.List<?>) retObj).get(0)) : "";
                r.success = r.ret.startsWith("SUCCESS");
                // 令牌类失败：用响应里下发的新 token 重试
                Object newTk = Json.map(r.json, "data").get("_m_h5_tk");
                if (newTk instanceof String && !((String) newTk).isEmpty()) jar.put("_m_h5_tk", (String) newTk);
            } catch (IOException e) {
                r.error = "网络异常：" + e.getMessage();
                r.ret = r.error;
                return r;
            }
            last = r;
            if (r.success) return r;
            if (!r.tokenError()) return r;
            try {
                Thread.sleep(120);
            } catch (InterruptedException ignored) {
            }
        }
        return last;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
