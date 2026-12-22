package com.qingyi.express.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 轻量 HTTP 客户端（HttpURLConnection），返回状态码/正文/Set-Cookie。 */
public final class Http {
    private Http() {
    }

    public static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    public static final class Response {
        public final int code;
        public final String body;
        public final byte[] raw;
        public final Map<String, String> headers;
        public final List<String> setCookies;

        Response(int code, String body, byte[] raw, Map<String, String> headers, List<String> setCookies) {
            this.code = code;
            this.body = body;
            this.raw = raw;
            this.headers = headers;
            this.setCookies = setCookies;
        }
    }

    public static Response get(String url, Map<String, String> headers, int timeoutMs) throws IOException {
        return request("GET", url, headers, null, timeoutMs);
    }

    public static Response postForm(String url, Map<String, String> headers, String form, int timeoutMs) throws IOException {
        Map<String, String> h = new LinkedHashMap<>();
        if (headers != null) h.putAll(headers);
        h.put("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
        return request("POST", url, h, form, timeoutMs);
    }

    /** POST 原始 JSON 正文（Content-Type: application/json） */
    public static Response postJson(String url, Map<String, String> headers, String json, int timeoutMs) throws IOException {
        Map<String, String> h = new LinkedHashMap<>();
        if (headers != null) h.putAll(headers);
        h.put("Content-Type", "application/json;charset=UTF-8");
        return request("POST", url, h, json, timeoutMs);
    }

    private static Response request(String method, String url, Map<String, String> headers, String body, int timeoutMs) throws IOException {
        HttpURLConnection conn = null;
        boolean failed = true;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(Math.min(timeoutMs, 10000));
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", DEFAULT_UA);
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getValue() != null) conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            if (body != null) {
                conn.setDoOutput(true);
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
            }
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            byte[] raw = new byte[0];
            if (is != null) {
                try {
                    raw = readAllBytes(is);
                } finally {
                    try {
                        is.close();
                    } catch (IOException ignored) {
                    }
                }
            }
            String text = new String(raw, StandardCharsets.UTF_8);
            Map<String, String> hs = new LinkedHashMap<>();
            List<String> cookies = new java.util.ArrayList<>();
            for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                if (e.getKey() == null) continue;
                String k = e.getKey();
                if ("Set-Cookie".equalsIgnoreCase(k)) {
                    for (String c : e.getValue()) cookies.add(c);
                } else if (!e.getValue().isEmpty()) {
                    hs.put(k.toLowerCase(), e.getValue().get(0));
                }
            }
            failed = false;
            return new Response(code, text, raw, hs, cookies);
        } finally {
            // 读完响应后不主动 disconnect，让 HttpURLConnection 复用 keep-alive 连接（减少 TLS 握手耗时）
            if (conn != null && failed) conn.disconnect();
        }
    }

    private static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
