package com.qingyi.express.core;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 丰巢快递柜客户端：手机号 + 短信验证码登录 → 查询在柜待取包裹（真实取件码、柜机、格口）。
 * 流程参考公开实现（tufeikafei/fcbox-ha、parcel-assistant）：
 *  1) secureCheckMobile 取 RSA 公钥分片与签名参数
 *  2) secureSendCode 发送验证码（签名 = 86+手机号 + MD5(86手机号+type+时间戳+IP+requestCode+opCode)，RSA PKCS1 加密）
 *  3) secureLoginByPhone 登录，响应头 Authorization 即 token
 *  4) queryWaitPick 拉取在柜件
 */
public final class FengchaoClient {
    private FengchaoClient() {
    }

    public static final String BASE = "https://consumer.fcbox.com";
    public static final String OP_CODE = "30b2718363204beeae98b7d03a75c3a4";

    public static String ua() {
        return "channel=xiaomi,ip=,os=15,deviceType=2211133C,platform=Android,resolution=1080*2296,versionCode=6007000,versionName=6.7.0,timestamp=" + System.currentTimeMillis();
    }

    /** 发送验证码前的校验结果（保存起来供登录签名用） */
    public static final class Pending {
        public String pubKey = "";
        public String timestamp = "";
        public String ip = "";
        public String requestCode = "";
    }

    public static final class SendCodeResult {
        public boolean ok;
        public boolean needSlider;
        public String error = "";
        public Pending pending;
    }

    public static final class LoginResult {
        public boolean ok;
        public String token = "";
        public String flag = "";
        public String uauth = "";
        public String error = "";
    }

    public static final class Pick {
        public String expressId = "";
        public String code = "";
        public String companyName = "";
        public String cabinetCode = "";
        public String address = "";
        public String location = "";
        public String sendTm = "";
        public String clientMobile = "";
        public String postId = "";
        public String boxId = "";
        public String boxGlobalRow = "";
    }

    public static final class WaitPickResult {
        public boolean ok;
        public boolean expired;
        public boolean cabinetsPresent; // 响应里确实带了 cabinets 数组（否则不能据此判断"柜里没件了"）
        public String error = "";
        public List<Pick> picks = new ArrayList<>();
    }

    private static Map<String, String> baseHeaders() {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("User-Agent", ua());
        h.put("FC_USER_FLAG", "");
        h.put("pinpoint-spanid", "1");
        h.put("pinpoint-sampled", "true");
        h.put("pinpoint-pspanid", "-1");
        return h;
    }

    private static boolean isOk(Map<String, Object> j) {
        Object code = j.get("code");
        long c = code instanceof Number ? ((Number) code).longValue() : -1;
        return c == 0 || c == 150100000L || Json.bool(j, "success", false);
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String msgOf(Map<String, Object> j) {
        String m = Json.str(j, "msg");
        if (m.isEmpty()) m = Json.str(j, "message");
        return m;
    }

    /** 第 1 步：检查手机号，拿到 RSA 公钥分片与签名参数 */
    public static SendCodeResult checkMobile(String mobile) {
        SendCodeResult out = new SendCodeResult();
        try {
            String url = BASE + "/v1/account/secureCheckMobile?mobile=" + enc(mobile) + "&type=11&opCode=" + OP_CODE + "&nationCode=86";
            Http.Response resp = Http.get(url, baseHeaders(), 15000);
            Map<String, Object> j = Json.parseObject(resp.body);
            Map<String, Object> d = Json.map(j, "data");
            if (d.isEmpty()) {
                out.error = "丰巢接口无响应（HTTP " + resp.code + "）";
                return out;
            }
            out.needSlider = Json.bool(d, "needSliderCode", false);
            String order = Json.str(d, "keyOrder");
            StringBuilder pub = new StringBuilder();
            if (!order.isEmpty()) {
                for (String k : order.split(",")) {
                    String key = k.trim();
                    if (!key.isEmpty()) pub.append(Json.str(d, "key" + key));
                }
            }
            if (pub.length() < 100) {
                out.error = "丰巢签名公钥获取失败";
                return out;
            }
            Pending p = new Pending();
            p.pubKey = pub.toString();
            p.timestamp = Json.str(d, "timestamp");
            p.ip = Json.str(d, "clientIp");
            p.requestCode = Json.str(d, "requestCode");
            out.pending = p;
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接丰巢";
            return out;
        }
    }

    /** 第 2 步：发送短信验证码 */
    public static SendCodeResult sendCode(String mobile, Pending p) {
        SendCodeResult chk = checkMobile(mobile);
        if (!chk.ok) return chk;
        if (chk.needSlider) {
            chk.ok = false;
            chk.error = "丰巢要求滑块验证，请先在丰巢 App 登录一次后再试";
            return chk;
        }
        Pending pend = chk.pending;
        SendCodeResult out = new SendCodeResult();
        try {
            String md5text = "86" + mobile + "11" + pend.timestamp + pend.ip + pend.requestCode + OP_CODE;
            String sign = "86" + mobile + Crypto.md5Hex(md5text);
            String encSign = Crypto.rsaEncryptPkcs1(sign, pend.pubKey);
            if (encSign == null) {
                out.error = "丰巢 RSA 签名失败";
                return out;
            }
            String url = BASE + "/v1/account/secureSendCode?mobile=" + enc(mobile) + "&type=11&opCode=" + OP_CODE + "&nationCode=86&sliderTicket=&sliderRandstr=&sign=" + enc(encSign);
            Http.Response resp = Http.postForm(url, baseHeaders(), "", 15000);
            Map<String, Object> j = Json.parseObject(resp.body);
            if (!isOk(j)) {
                String m = msgOf(j);
                out.error = "发送验证码失败：" + (m.isEmpty() ? "HTTP " + resp.code : m);
                return out;
            }
            out.ok = true;
            out.pending = pend;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接丰巢";
            return out;
        }
    }

    /** 第 3 步：用验证码登录，拿 Authorization token */
    public static LoginResult login(String mobile, String code, Pending pend) {
        LoginResult out = new LoginResult();
        if (pend == null || pend.pubKey.isEmpty()) {
            out.error = "请先获取验证码";
            return out;
        }
        try {
            String md5text = "86" + mobile + code + "01" + pend.timestamp + pend.ip + pend.requestCode + OP_CODE;
            String sign = "86" + mobile + Crypto.md5Hex(md5text);
            String encSign = Crypto.rsaEncryptPkcs1(sign, pend.pubKey);
            if (encSign == null) {
                out.error = "丰巢 RSA 签名失败";
                return out;
            }
            String url = BASE + "/v1/account/secureLoginByPhone?mobile=" + enc(mobile) + "&verifyCode=" + enc(code) + "&channel=0&type=1&weiXinUser=&nationCode=86&opCode=" + OP_CODE + "&sign=" + enc(encSign);
            Http.Response resp = Http.postForm(url, baseHeaders(), "", 15000);
            Map<String, Object> j = Json.parseObject(resp.body);
            String auth = resp.headers.get("authorization");
            if (auth == null || auth.isEmpty()) {
                String m = msgOf(j);
                out.error = "登录失败：" + (m.isEmpty() ? "HTTP " + resp.code : m);
                return out;
            }
            out.ok = true;
            out.token = auth;
            String flag = resp.headers.get("fc_user_flag");
            String uauth = resp.headers.get("fc_user_auth");
            out.flag = flag == null ? "" : flag;
            out.uauth = uauth == null ? "" : uauth;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接丰巢";
            return out;
        }
    }

    /** 第 4 步：查询在柜待取 */
    public static WaitPickResult queryWaitPick(String token, String flag, String uauth) {
        WaitPickResult out = new WaitPickResult();
        if (token == null || token.isEmpty()) {
            out.expired = true;
            out.error = "丰巢未授权";
            return out;
        }
        try {
            Map<String, String> h = baseHeaders();
            h.put("Authorization", token);
            if (flag != null && !flag.isEmpty()) {
                h.put("FLAG", flag);
                h.put("FC_USER_FLAG", flag);
            }
            if (uauth != null && !uauth.isEmpty()) h.put("FC_USER_AUTH", uauth);
            Http.Response resp = Http.get(BASE + "/post/mobilePick/queryWaitPick?channelCode=ANDROID_FC_APP", h, 15000);
            Map<String, Object> j = Json.parseObject(resp.body);
            Object code = j.get("code");
            long c = code instanceof Number ? ((Number) code).longValue() : -1;
            if (resp.code == 401 || c == 401) {
                out.expired = true;
                out.error = "丰巢登录已失效，请重新登录";
                return out;
            }
            if (!isOk(j)) {
                String m = msgOf(j);
                out.error = "丰巢查件失败：" + (m.isEmpty() ? "HTTP " + resp.code : m);
                return out;
            }
            Map<String, Object> data = Json.map(j, "data");
            out.cabinetsPresent = data.get("cabinets") instanceof List;
            for (Object co : Json.list(data, "cabinets")) {
                Map<String, Object> cab = Json.obj(co);
                String cabinetCode = Json.str(cab, "cabinetCode");
                String address = Json.str(cab, "address");
                for (Object bo : Json.list(cab, "boxes")) {
                    Map<String, Object> box = Json.obj(bo);
                    String boxId = Json.str(box, "boxId");
                    String location = Json.str(box, "location");
                    for (Object po : Json.list(box, "packages")) {
                        Map<String, Object> pkg = Json.obj(po);
                        Pick p = new Pick();
                        p.expressId = Json.str(pkg, "expressId");
                        p.code = Json.str(pkg, "code");
                        p.companyName = Json.str(pkg, "companyName");
                        p.cabinetCode = cabinetCode;
                        p.address = address;
                        p.location = location;
                        p.sendTm = Json.str(pkg, "sendTm");
                        p.clientMobile = Json.str(pkg, "clientMobile");
                        p.postId = Json.str(pkg, "postId");
                        p.boxId = boxId;
                        p.boxGlobalRow = Json.str(pkg, "boxGlobalRow");
                        out.picks.add(p);
                    }
                }
            }
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接丰巢";
            return out;
        }
    }
}
