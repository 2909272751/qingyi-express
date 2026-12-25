package com.qingyi.express.core;

import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Model.TrackEvent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 快递轨迹数据源：快递100 企业版 / 快递鸟 / 快递100 公共源 / 演示数据。 */
public final class TrackProviders {
    private TrackProviders() {
    }

    public static final class TrackResult {
        public boolean ok;
        public List<TrackEvent> events = new ArrayList<>();
        public Status status = Status.UNKNOWN;
        public String carrierCode = "";
        public String carrierName = "";
        public String source = "";
        public String sourceLabel = "";
        public boolean demo;
        public String error = "";
        public boolean retryable = true;
    }

    // ---------- 快递100 公共源 ----------

    public static TrackResult trackPublic(String number, String carrierCode, String phone) {
        TrackResult out = new TrackResult();
        out.source = "kuaidi100-public";
        out.sourceLabel = "快递100 公共源";
        if (carrierCode == null || carrierCode.isEmpty()) {
            out.error = "未能识别承运商";
            return out;
        }
        try {
            StringBuilder url = new StringBuilder("https://www.kuaidi100.com/query?type=").append(enc(carrierCode))
                    .append("&postid=").append(enc(number))
                    .append("&temp=").append(String.format(java.util.Locale.US, "%.6f", Math.random()))
                    .append("&resultv2=1");
            if (phone != null && !phone.isEmpty()) url.append("&phone=").append(enc(phone));
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Referer", "https://www.kuaidi100.com/");
            Http.Response resp = Http.get(url.toString(), h, 12000);
            Map<String, Object> json = Json.parseObject(resp.body);
            String status = Json.str(json, "status");
            if (!"200".equals(status)) {
                String msg = Json.str(json, "message");
                out.error = msg.isEmpty() ? "公共数据源暂时不可用" : msg;
                out.retryable = !msg.contains("频繁");
                return out;
            }
            List<TrackEvent> raw = new ArrayList<>();
            for (Object o : Json.list(json, "data")) {
                Map<String, Object> d = Json.obj(o);
                String time = Json.str(d, "time");
                if (time.isEmpty()) time = Json.str(d, "ftime");
                String loc = Json.str(d, "location");
                raw.add(new TrackEvent(time, Json.str(d, "context"), loc.isEmpty() ? null : loc));
            }
            out.events = StatusMapper.normalizeEvents(raw);
            out.status = StatusMapper.resolveStatus(StatusMapper.mapKuaidi100State(Json.str(json, "state"), out.events), out.events);
            String com = Json.str(json, "com");
            out.carrierCode = com.isEmpty() ? carrierCode : com;
            out.carrierName = Carriers.nameOf(out.carrierCode);
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接公共数据源";
            return out;
        }
    }

    // ---------- 快递100 企业版 ----------

    public static TrackResult trackOfficial(Config cfg, String number, String carrierCode, String phone) {
        TrackResult out = new TrackResult();
        out.source = "kuaidi100";
        out.sourceLabel = "快递100 企业版";
        if (carrierCode == null || carrierCode.isEmpty()) {
            out.error = "未能识别承运商";
            return out;
        }
        if (cfg.kuaidi100Key.isEmpty() || cfg.kuaidi100Customer.isEmpty()) {
            out.error = "未配置快递100 企业版密钥";
            return out;
        }
        try {
            Map<String, Object> param = new LinkedHashMap<>();
            param.put("com", carrierCode);
            param.put("num", number);
            param.put("phone", phone == null ? "" : phone);
            param.put("resultv2", "1");
            param.put("show", "0");
            String paramStr = Json.stringify(param);
            String sign = Mtop.md5(paramStr + cfg.kuaidi100Key + cfg.kuaidi100Customer).toUpperCase();
            String form = "customer=" + enc(cfg.kuaidi100Customer) + "&sign=" + sign + "&param=" + enc(paramStr);
            Http.Response resp = Http.postForm("https://poll.kuaidi100.com/poll/query.do", null, form, 12000);
            Map<String, Object> json = Json.parseObject(resp.body);
            String status = Json.str(json, "status");
            boolean result = Json.bool(json, "result", true);
            if (!result || (!status.isEmpty() && !"200".equals(status))) {
                String msg = Json.str(json, "message");
                out.error = msg.isEmpty() ? "快递100 企业版查询失败" : msg;
                out.retryable = !("400".equals(Json.str(json, "returnCode")) || "401".equals(Json.str(json, "returnCode")));
                return out;
            }
            List<TrackEvent> raw = new ArrayList<>();
            for (Object o : Json.list(json, "data")) {
                Map<String, Object> d = Json.obj(o);
                String time = Json.str(d, "time");
                if (time.isEmpty()) time = Json.str(d, "ftime");
                String loc = Json.str(d, "location");
                raw.add(new TrackEvent(time, Json.str(d, "context"), loc.isEmpty() ? null : loc));
            }
            out.events = StatusMapper.normalizeEvents(raw);
            out.status = StatusMapper.resolveStatus(StatusMapper.mapKuaidi100State(Json.str(json, "state"), out.events), out.events);
            String com = Json.str(json, "com");
            out.carrierCode = com.isEmpty() ? carrierCode : com;
            out.carrierName = Carriers.nameOf(out.carrierCode);
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接快递100 企业版";
            return out;
        }
    }

    // ---------- 快递鸟 ----------

    public static TrackResult trackKdniao(Config cfg, String number, String carrierCode, String phone) {
        TrackResult out = new TrackResult();
        out.source = "kdniao";
        out.sourceLabel = "快递鸟";
        Model.Carrier c = Carriers.byCode(carrierCode);
        String shipper = c == null ? null : c.kdniao;
        if (shipper == null || shipper.isEmpty()) {
            out.error = "快递鸟不支持该承运商";
            return out;
        }
        if (cfg.kdniaoId.isEmpty() || cfg.kdniaoKey.isEmpty()) {
            out.error = "未配置快递鸟密钥";
            return out;
        }
        try {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("ShipperCode", shipper);
            req.put("LogisticCode", number);
            if (phone != null && phone.length() >= 4) req.put("CustomerName", phone.substring(phone.length() - 4));
            String requestData = Json.stringify(req);
            String md5 = Mtop.md5(requestData + cfg.kdniaoKey);
            String dataSign = Base64Codec.encodeUtf8(md5);
            String form = "RequestData=" + enc(requestData) + "&EBusinessID=" + enc(cfg.kdniaoId)
                    + "&RequestType=8001&DataType=2&DataSign=" + enc(dataSign);
            Http.Response resp = Http.postForm("https://api.kdniao.com/Ebusiness/EbusinessOrderHandle.aspx", null, form, 12000);
            Map<String, Object> json = Json.parseObject(resp.body);
            if (!Json.bool(json, "Success", false)) {
                String reason = Json.str(json, "Reason");
                out.error = reason.isEmpty() ? "快递鸟查询失败" : reason;
                out.retryable = !(reason.contains("单号") || reason.contains("格式") || reason.contains("不支持"));
                return out;
            }
            List<TrackEvent> raw = new ArrayList<>();
            for (Object o : Json.list(json, "Traces")) {
                Map<String, Object> t = Json.obj(o);
                String loc = Json.str(t, "Location");
                raw.add(new TrackEvent(Json.str(t, "AcceptTime"), Json.str(t, "AcceptStation"), loc.isEmpty() ? null : loc));
            }
            out.events = StatusMapper.normalizeEvents(raw);
            out.status = StatusMapper.resolveStatus(StatusMapper.mapKdniaoState(Json.str(json, "State"), out.events), out.events);
            out.carrierCode = carrierCode;
            out.carrierName = Carriers.nameOf(carrierCode);
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接快递鸟";
            return out;
        }
    }

    // ---------- 万象数据 API（api.vsaa.cn，快递单号轨迹 + 手机尾号兜底） ----------

    /** 万象快递接口返回的承运商编码（顺丰/中通/圆通…的 com 或 shipperCode）→ 内部承运商 code */
    public static String wanxiangCarrierCode(String wxCode, String wxName) {
        String c = wxCode == null ? "" : wxCode.trim().toLowerCase(java.util.Locale.US);
        String name = wxName == null ? "" : wxName.trim();
        if (c.startsWith("sf")) return "shunfeng";
        if (c.startsWith("zto") || c.startsWith("zhongtong")) return "zhongtong";
        if (c.startsWith("yto") || c.startsWith("yuantong")) return "yuantong";
        if (c.startsWith("sto") || c.startsWith("shentong")) return "shentong";
        if (c.startsWith("yd") || c.startsWith("yunda")) return "yunda";
        if (c.startsWith("jt")) return "jtexpress";
        if (c.startsWith("jd")) return "jd";
        if (c.equals("ems") || c.startsWith("ems")) return "ems";
        if (c.startsWith("yzpy") || c.startsWith("youzheng") || c.startsWith("chinapost")) return "youzhengguonei";
        if (c.startsWith("dbl") || c.startsWith("debang")) return "debangkuaidi";
        if (c.startsWith("htky") || c.startsWith("huitong")) return "huitongkuaidi";
        if (c.startsWith("kye") || c.startsWith("kuayue")) return "kuayue";
        if (c.startsWith("ane")) return "annengwuliu";
        if (c.startsWith("ztky")) return "zhongtongkuaiyun";
        if (!name.isEmpty()) return Carriers.codeByName(name);
        return "";
    }

    /**
     * 万象数据「快递查询」：api.vsaa.cn/api/express/100/index.php?key=...&action=query&num=单号
     * 返回 code=1 + data.lastResult（快递100 同构：com/state/data[].context/time/location）。
     * 顺丰等需要手机尾号的单号可带 phone（后四位），失败时由调用方换 niao 接口重试。
     */
    public static TrackResult trackWanxiang(Config cfg, String number, String carrierCode, String phone) {
        TrackResult out = new TrackResult();
        out.source = "wanxiang";
        out.sourceLabel = "万象数据";
        String key = cfg.wanxiangKey == null ? "" : cfg.wanxiangKey.trim();
        if (key.isEmpty()) {
            out.error = "未配置万象数据 API Key";
            return out;
        }
        String tail = "";
        if (phone != null && phone.length() >= 4) tail = phone.substring(phone.length() - 4);
        try {
            String base = "https://api.vsaa.cn/api/express/100/index.php?key=" + enc(key) + "&action=query&num=" + enc(number);
            if (!tail.isEmpty()) base += "&phone=" + enc(tail) + "&code=" + enc(tail);
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Accept", "application/json");
            Http.Response resp = Http.get(base, h, 12000);
            Map<String, Object> json = Json.parseObject(resp.body);
            Map<String, Object> data = Json.map(json, "data");
            Map<String, Object> lr = Json.map(data, "lastResult");
            String status = Json.str(data, "status");
            String state = Json.str(lr, "state");
            List<Object> rows = Json.list(lr, "data");
            if (!"200".equals(status) || rows.isEmpty()) {
                // 100 接口无结果（如顺丰要校验手机尾号）：换「通用快递」niao 接口再试
                TrackResult second = trackWanxiangNiao(cfg, number, carrierCode, tail);
                if (second.ok) return second;
                String msg = Json.str(lr, "message");
                out.error = msg.isEmpty() ? ("万象数据查询无结果（状态 " + status + "）") : msg;
                out.retryable = !("408".equals(status) || "400".equals(status));
                return out;
            }
            List<TrackEvent> raw = new ArrayList<>();
            for (Object o : rows) {
                Map<String, Object> d = Json.obj(o);
                String t = Json.str(d, "time");
                if (t.isEmpty()) t = Json.str(d, "ftime");
                String loc = Json.str(d, "location");
                raw.add(new TrackEvent(t, Json.str(d, "context"), loc.isEmpty() ? null : loc));
            }
            out.events = StatusMapper.normalizeEvents(raw);
            out.status = StatusMapper.resolveStatus(StatusMapper.mapKuaidi100State(state, out.events), out.events);
            String com = Json.str(lr, "com");
            Map<String, Object> comp = Json.map(data, "company");
            if (com.isEmpty()) com = Json.str(comp, "code");
            String cname = Json.str(comp, "name");
            String mapped = wanxiangCarrierCode(com, cname);
            out.carrierCode = mapped.isEmpty() ? (carrierCode == null ? "" : carrierCode) : mapped;
            out.carrierName = mapped.isEmpty() ? (cname.isEmpty() ? Carriers.nameOf(out.carrierCode) : cname) : Carriers.nameOf(mapped);
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接万象数据";
            return out;
        }
    }

    /** 万象数据「通用快递」（快递鸟通道）：api.vsaa.cn/api/express/niao/index.php?key=...&num=单号&code=手机尾号 */
    public static TrackResult trackWanxiangNiao(Config cfg, String number, String carrierCode, String tail) {
        TrackResult out = new TrackResult();
        out.source = "wanxiang";
        out.sourceLabel = "万象数据";
        String key = cfg.wanxiangKey == null ? "" : cfg.wanxiangKey.trim();
        if (key.isEmpty()) {
            out.error = "未配置万象数据 API Key";
            return out;
        }
        try {
            String url = "https://api.vsaa.cn/api/express/niao/index.php?key=" + enc(key) + "&num=" + enc(number);
            if (tail != null && !tail.isEmpty()) url += "&code=" + enc(tail);
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Accept", "application/json");
            Http.Response resp = Http.get(url, h, 12000);
            Map<String, Object> json = Json.parseObject(resp.body);
            Map<String, Object> data = Json.map(json, "data");
            List<Object> rows = Json.list(data, "traces");
            if (!Json.bool(json, "success", false) || rows.isEmpty()) {
                out.error = Json.str(json, "msg").isEmpty() ? "万象数据通用快递查询无结果" : Json.str(json, "msg");
                return out;
            }
            List<TrackEvent> raw = new ArrayList<>();
            for (Object o : rows) {
                Map<String, Object> t = Json.obj(o);
                String loc = Json.str(t, "location");
                raw.add(new TrackEvent(Json.str(t, "acceptTime"), Json.str(t, "acceptStation"), loc.isEmpty() ? null : loc));
            }
            out.events = StatusMapper.normalizeEvents(raw);
            Status st = StatusMapper.inferStatusFromText(out.events.isEmpty() ? "" : out.events.get(0).context);
            out.status = StatusMapper.resolveStatus(st == null ? Status.IN_TRANSIT : st, out.events);
            String code = wanxiangCarrierCode(Json.str(data, "shipperCode"), Json.str(data, "shipperName"));
            out.carrierCode = code.isEmpty() ? (carrierCode == null ? "" : carrierCode) : code;
            out.carrierName = Carriers.nameOf(out.carrierCode);
            out.ok = true;
            return out;
        } catch (IOException e) {
            out.error = "网络异常，无法连接万象数据";
            return out;
        }
    }

    // ---------- 演示数据 ----------

    private static final String[][] CITIES = {
            {"广东省深圳市", "深圳南山转运中心", "南山区科技园营业点", "陈师傅"},
            {"浙江省杭州市", "杭州萧山分拨中心", "余杭区文一西路网点", "李师傅"},
            {"江苏省南京市", "南京江宁集散中心", "江宁区百家湖营业点", "王师傅"},
            {"上海市", "上海青浦转运中心", "徐汇区漕河泾营业点", "赵师傅"},
            {"四川省成都市", "成都双流分拨中心", "武侯区桐梓林营业点", "刘师傅"},
            {"北京市", "北京顺义转运中心", "朝阳区望京营业点", "孙师傅"},
    };

    public static TrackResult trackDemo(String number) {
        TrackResult out = new TrackResult();
        out.source = "demo";
        out.sourceLabel = "演示数据";
        out.demo = true;
        String num = number.toUpperCase();
        if (!num.startsWith("DEMO")) {
            out.error = "非演示单号";
            return out;
        }
        long seed = fnv(num);
        int originIdx = (int) (Math.abs(seed) % CITIES.length);
        int destIdx = (int) (Math.abs(seed >>> 3) % CITIES.length);
        if (destIdx == originIdx) destIdx = (destIdx + 1) % CITIES.length;
        String[] origin = CITIES[originIdx];
        String[] dest = CITIES[destIdx];
        int mode = (int) (Math.abs(seed) % 4); // 0 运输中 1 派送中 2 已签收 3 异常
        long now = System.currentTimeMillis();
        long base = now - (Math.abs(seed) % 48) * 3600_000L;
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA);
        List<TrackEvent> raw = new ArrayList<>();
        long[] hoursAgo = {72, 66, 58, 50, 36, 24};
        String[] ctx = {
                "【" + origin[0] + "】快递员已揽收，揽收员：" + origin[3],
                "快件已从【" + origin[2] + "】发出，下一站【" + origin[1] + "】",
                "快件已到达【" + origin[1] + "】",
                "快件已离开【" + origin[1] + "】，发往【" + dest[1] + "】",
                "快件已到达【" + dest[1] + "】",
                "快件已离开【" + dest[1] + "】，发往【" + dest[2] + "】",
        };
        for (int i = 0; i < hoursAgo.length; i++) {
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - hoursAgo[i] * 3600_000L)), ctx[i], i < 2 ? origin[2] : (i < 4 ? origin[0] : dest[0])));
        }
        String phone = "138****" + (1000 + Math.abs(seed) % 9000);
        if (mode == 0) {
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 8 * 3600_000L)), "快件正在运输途中，预计今日送达，请保持电话畅通", dest[0]));
        } else if (mode == 1) {
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 10 * 3600_000L)), "快件已到达【" + dest[2] + "】", dest[0]));
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 2 * 3600_000L)), "【" + dest[0] + "】快递员" + dest[3] + "正在为您派送，联系电话：" + phone, dest[2]));
        } else if (mode == 2) {
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 10 * 3600_000L)), "快件已到达【" + dest[2] + "】", dest[0]));
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 5 * 3600_000L)), "【" + dest[0] + "】快递员" + dest[3] + "正在为您派送，联系电话：" + phone, dest[2]));
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 1 * 3600_000L)), "您的快件已签收，签收人：本人，感谢使用，期待再次为您服务", dest[2]));
        } else {
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 9 * 3600_000L)), "快件已到达【" + dest[2] + "】", dest[0]));
            raw.add(new TrackEvent(fmt.format(new java.util.Date(base - 4 * 3600_000L)), "派送异常：收件人电话暂时无法接通，快递员将于明日再次派送", dest[2]));
        }
        out.events = StatusMapper.normalizeEvents(raw);
        out.status = out.events.isEmpty() ? Status.IN_TRANSIT : (out.events.get(0).status != null ? out.events.get(0).status : Status.IN_TRANSIT);
        out.carrierCode = "shunfeng";
        out.carrierName = "顺丰速运";
        out.ok = true;
        return out;
    }

    private static long fnv(String s) {
        long h = 2166136261L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h = (h * 16777619L) & 0xFFFFFFFFL;
        }
        return h;
    }

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
