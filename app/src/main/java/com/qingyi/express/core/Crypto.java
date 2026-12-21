package com.qingyi.express.core;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * 纯 Java 加密工具（不依赖 Android API，桌面 JVM 可测）：
 * MD5 / SHA1 十六进制、AES-128-ECB、RSA PKCS1v15（SPKI 公钥）。
 */
public final class Crypto {
    private Crypto() {
    }

    public static String md5Hex(String s) {
        return digestHex("MD5", s);
    }

    public static String sha1Hex(String s) {
        return digestHex("SHA-1", s);
    }

    /** SHA1 后 Base64（小米 clientSign 用） */
    public static String sha1Base64(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            return Base64Codec.encode(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String digestHex(String alg, String s) {
        try {
            MessageDigest md = MessageDigest.getInstance(alg);
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** AES-128-ECB PKCS5 填充加密/解密（小米快递接口用） */
    public static byte[] aesEcb(byte[] data, String key, boolean decrypt) {
        try {
            SecretKeySpec ks = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES");
            Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
            c.init(decrypt ? Cipher.DECRYPT_MODE : Cipher.ENCRYPT_MODE, ks);
            return c.doFinal(data);
        } catch (Exception e) {
            return null;
        }
    }

    /** AES-128-CBC PKCS5 填充（小米快递接口请求体/响应体用，IV 固定 0102030405060708） */
    public static byte[] aesCbc(byte[] data, String key, String iv, boolean decrypt) {
        try {
            SecretKeySpec ks = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES");
            javax.crypto.spec.IvParameterSpec ivs = new javax.crypto.spec.IvParameterSpec(iv.getBytes(StandardCharsets.UTF_8));
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(decrypt ? Cipher.DECRYPT_MODE : Cipher.ENCRYPT_MODE, ks, ivs);
            return c.doFinal(data);
        } catch (Exception e) {
            return null;
        }
    }

    /** RSA PKCS1v15 加密，公钥为 Base64 的 SPKI（X.509）结构；返回 Base64 密文 */
    public static String rsaEncryptPkcs1(String plain, String spkiBase64) {
        try {
            byte[] der = Base64Codec.decode(spkiBase64);
            PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(Cipher.ENCRYPT_MODE, key);
            return Base64Codec.encode(c.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }
}
