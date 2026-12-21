package com.qingyi.express.core;

import java.nio.charset.StandardCharsets;

/** 纯 Java Base64 编码（避免 minSdk 23 上 java.util.Base64 不可用）。 */
public final class Base64Codec {
    private static final char[] TABLE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private Base64Codec() {
    }

    public static String encode(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        while (i < data.length) {
            int b0 = data[i++] & 0xff;
            int b1 = i < data.length ? data[i++] & 0xff : -1;
            int b2 = i < data.length ? data[i++] & 0xff : -1;
            sb.append(TABLE[b0 >> 2]);
            sb.append(TABLE[((b0 & 0x03) << 4) | (b1 < 0 ? 0 : b1 >> 4)]);
            sb.append(b1 < 0 ? '=' : TABLE[((b1 & 0x0f) << 2) | (b2 < 0 ? 0 : b2 >> 6)]);
            sb.append(b2 < 0 ? '=' : TABLE[b2 & 0x3f]);
        }
        return sb.toString();
    }

    public static String encodeUtf8(String s) {
        return encode(s.getBytes(StandardCharsets.UTF_8));
    }

    public static byte[] decode(String s) {
        if (s == null) return new byte[0];
        String in = s.replaceAll("\\s", "");
        int pad = 0;
        while (in.endsWith("=")) {
            pad++;
            in = in.substring(0, in.length() - 1);
        }
        int[] map = new int[128];
        for (int i = 0; i < 128; i++) map[i] = -1;
        for (int i = 0; i < TABLE.length; i++) map[TABLE[i]] = i;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int i = 0;
        while (i + 1 < in.length()) {
            int c0 = in.charAt(i++), c1 = in.charAt(i++);
            int v = (map[c0] << 18) | (map[c1] << 12);
            out.write((v >> 16) & 0xff);
            if (i < in.length()) {
                int c2 = in.charAt(i++);
                v |= map[c2] << 6;
                out.write((v >> 8) & 0xff);
                if (i < in.length()) {
                    int c3 = in.charAt(i++);
                    v |= map[c3];
                    out.write(v & 0xff);
                }
            }
        }
        return out.toByteArray();
    }
}
