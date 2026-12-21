package com.qingyi.express.core;

import com.qingyi.express.core.Model.Status;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从短信/聊天/通知文本中提取快递信息：
 * 单号、承运商、取件码、驿站、快递员电话、商品标题等。
 */
public final class TextParser {
    private TextParser() {
    }

    private static final Pattern P_ALPHA_NUM = Pattern.compile("(?<![A-Za-z0-9])([A-Za-z]{2,4}\\d{8,16})(?![A-Za-z0-9])");
    private static final Pattern P_EMS_INTL = Pattern.compile("(?<![A-Za-z0-9])([A-Za-z]{2}\\d{9}CN)(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_DIGITS = Pattern.compile("(?<!\\d)(\\d{10,18})(?!\\d)");
    private static final Pattern P_MOBILE = Pattern.compile("(?<!\\d)(1[3-9]\\d{9})(?!\\d)");
    private static final Pattern P_PICKUP_CODE = Pattern.compile("取件码[：:\\s]*([0-9A-Za-z]+(?:-[0-9A-Za-z]+){0,3})|凭取件码\\s*([0-9A-Za-z]+(?:-[0-9A-Za-z]+){0,3})|取件号[：:\\s]*([0-9A-Za-z]+(?:-[0-9A-Za-z]+){0,3})|(\\d{1,2}-\\d{1,3}-\\d{3,5})|(\\d{1,2}-\\d{1,3}-\\d{1,4})(?=[，。,\\s]|$)");
    private static final Pattern P_STATION = Pattern.compile("([\\u4e00-\\u9fa5A-Za-z0-9（）()·]{2,24}(?:驿站|菜鸟驿站|快递驿站|服务中心|代收点|快递柜|丰巢|速递易|兔喜|妈妈驿站|自提点|服务点))");
    private static final Pattern P_STATION_FULL = Pattern.compile("(?:到|在|至|位于|存放于|请到|请至)\\s*([\\u4e00-\\u9fa5A-Za-z0-9（）()·]{2,26}?(?:菜鸟驿站|快递驿站|驿站|服务中心|代收点|快递柜|丰巢|速递易|兔喜|妈妈驿站|自提点|服务点))");
    private static final Pattern P_COURIER = Pattern.compile("(?:快递员|派件员|投递员|配送员|揽收员|联系人)[：:\\s]*([\\u4e00-\\u9fa5]{1,4}(?:师傅|先生|女士)?)[，,。\\s]*(?:电话|手机|联系电话)?[：:\\s]*(1[3-9]\\d{9}|\\d{3,4}-\\d{7,8})?");
    private static final Pattern P_TITLE = Pattern.compile("(?:商品|宝贝|物品)[：:\\s]*([^，。,.\\n]{2,40})");
    private static final Pattern P_TITLE_ORDER = Pattern.compile("订单[：:]\\s*([^，。,.\\n]{2,40})");
    private static final Pattern P_TAIL = Pattern.compile("(?:尾号|手机尾号|手机号后四位|后四位)[：:\\s]*?(\\d{4})(?!\\d)");

    private static final String[][] CARRIER_HINTS = {
            {"顺丰", "shunfeng"}, {"中通", "zhongtong"}, {"圆通", "yuantong"}, {"申通", "shentong"},
            {"韵达", "yunda"}, {"极兔", "jtexpress"}, {"京东", "jd"}, {"德邦", "debangkuaidi"},
            {"邮政", "youzhengguonei"}, {"邮局", "youzhengguonei"}, {"EMS", "ems"}, {"百世", "huitongkuaidi"},
            {"跨越", "kuayue"}, {"安能", "annengwuliu"}, {"丹鸟", "danniao"}, {"苏宁", "suning"},
            {"宅急送", "zhaijisong"}, {"壹米滴答", "yimidida"}, {"中国邮政", "chinapost"},
    };

    /** 物流/快递相关关键词：用于过滤无关通知与短信 */
    private static final String[] LOGISTICS_KEYWORDS = {
            "快递", "包裹", "快件", "运单", "物流", "派送", "派件", "揽收", "签收", "取件", "驿站", "丰巢",
            "菜鸟", "已发货", "待取", "到站", "投递", "速递", "快运", "配送", "发货", "出库", "已发出",
    };

    public static boolean looksLikeLogistics(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        for (String k : LOGISTICS_KEYWORDS) if (text.contains(k)) return true;
        return false;
    }

    public static final class Parsed {
        public String trackingNumber = "";
        public String carrierCode = "";
        public String carrierName = "";
        public String pickupCode = "";
        public String station = "";
        public String courierName = "";
        public String courierPhone = "";
        public String title = "";
        public String phoneTail = "";
        public List<String> phones = new ArrayList<>();
        public String context = "";        // 最新动态描述（取相关句子）
        public Status status = null;       // 从文本推断的状态
        public boolean isPickup;
    }

    /** 从一段文本中解析出第一个（最可信的）快递信息 */
    public static Parsed parse(String text) {
        Parsed out = new Parsed();
        if (text == null) return out;
        String t = text.replace('　', ' ').trim();
        if (t.isEmpty()) return out;

        // 单号
        String num = extractTrackingNumber(t);
        out.trackingNumber = num;
        out.carrierCode = carrierHint(t, num);
        out.carrierName = out.carrierCode.isEmpty() ? "" : Carriers.nameOf(out.carrierCode);

        // 取件码
        Matcher pc = P_PICKUP_CODE.matcher(t);
        if (pc.find()) {
            for (int g = 1; g <= pc.groupCount(); g++) {
                if (pc.group(g) != null) {
                    out.pickupCode = pc.group(g).toUpperCase();
                    break;
                }
            }
        }
        // 驿站：优先匹配"到 XX 驿站 / 在 XX 驿站 / 至 XX 驿站"的完整名称
        Matcher stFull = P_STATION_FULL.matcher(t);
        if (stFull.find()) {
            String name = stFull.group(1).trim();
            if (name.length() >= 3) out.station = name;
        }
        if (out.station.isEmpty()) {
            Matcher st = P_STATION.matcher(t);
            if (st.find()) {
                String name = st.group(1).trim();
                if (name.length() >= 3) out.station = name;
            }
        }
        // 快递员
        Matcher co = P_COURIER.matcher(t);
        if (co.find()) {
            out.courierName = co.group(1) == null ? "" : co.group(1);
            if (co.group(2) != null) out.courierPhone = co.group(2);
        }
        // 商品
        Matcher ti = P_TITLE.matcher(t);
        if (ti.find()) out.title = ti.group(1).trim();
        else {
            Matcher tio = P_TITLE_ORDER.matcher(t);
            if (tio.find()) out.title = tio.group(1).trim();
        }
        // 手机尾号
        Matcher tl = P_TAIL.matcher(t);
        if (tl.find()) out.phoneTail = tl.group(1);
        // 手机号
        Set<String> phones = new LinkedHashSet<>();
        Matcher mo = P_MOBILE.matcher(t);
        while (mo.find()) phones.add(mo.group(1));
        out.phones = new ArrayList<>(phones);

        // 取件/状态
        out.isPickup = !out.pickupCode.isEmpty() || t.contains("取件码") || t.contains("待取件") || t.contains("到站") || t.contains("驿站");
        if (out.isPickup) {
            out.status = Status.PICKUP;
        } else {
            out.status = StatusMapper.inferStatusFromText(t);
        }
        // 最新动态：包含关键词的句子
        out.context = pickContextSentence(t);
        return out;
    }

    private static String pickContextSentence(String t) {
        String[] parts = t.split("[\\n。；;]");
        String best = "";
        for (String p : parts) {
            String s = p.trim();
            if (s.length() < 4) continue;
            if (looksLikeLogistics(s)) {
                if (s.length() > best.length() || best.isEmpty()) best = s;
            }
        }
        if (best.isEmpty()) best = t.length() > 80 ? t.substring(0, 80) : t;
        return best;
    }

    private static String extractTrackingNumber(String t) {
        Matcher m = P_EMS_INTL.matcher(t);
        if (m.find()) return m.group(1).toUpperCase();
        Matcher a = P_ALPHA_NUM.matcher(t);
        while (a.find()) {
            String cand = a.group(1).toUpperCase();
            if (StatusMapper.isValidTrackingNumber(cand)) return cand;
        }
        Matcher d = P_DIGITS.matcher(t);
        while (d.find()) {
            String cand = d.group(1);
            // 排除手机号
            if (cand.length() == 11 && cand.startsWith("1") && (cand.charAt(1) >= '3' && cand.charAt(1) <= '9')) continue;
            if (StatusMapper.isValidTrackingNumber(cand)) return cand;
        }
        return "";
    }

    private static String carrierHint(String t, String num) {
        if (num != null && !num.isEmpty()) {
            List<Detector.Candidate> local = Detector.detectLocal(num);
            if (!local.isEmpty() && local.get(0).confidence >= 0.9) return local.get(0).carrierCode;
        }
        String upper = t.toUpperCase();
        for (String[] h : CARRIER_HINTS) {
            if (upper.contains(h[0].toUpperCase())) return h[1];
        }
        return "";
    }

    /** 批量从文本中提取所有单号（用于"批量识别"） */
    public static List<Parsed> parseAll(String text) {
        List<Parsed> out = new ArrayList<>();
        if (text == null) return out;
        Set<String> seen = new LinkedHashSet<>();
        // 逐行解析，保留每行的上下文
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            Parsed p = parse(l);
            if (!p.trackingNumber.isEmpty() && seen.add(p.trackingNumber)) out.add(p);
        }
        // 整段再扫一遍（跨行单号）
        if (out.isEmpty()) {
            Parsed p = parse(text);
            if (!p.trackingNumber.isEmpty() && seen.add(p.trackingNumber)) out.add(p);
        }
        return out;
    }

    /** 生成包裹的默认标题：优先商品名，否则最新动态（纯单号不当作标题） */
    public static String defaultTitle(Parsed p) {
        if (p.title != null && !p.title.isEmpty()) return p.title;
        String ctx = p.context == null ? "" : p.context.trim();
        if (ctx.isEmpty()) return "";
        // 文本只是单号本身时不要把它当标题
        if (!p.trackingNumber.isEmpty() && ctx.replaceAll("[\\s\\-_]", "").equalsIgnoreCase(p.trackingNumber)) return "";
        if (!ctx.matches(".*[\\u4e00-\\u9fa5].*")) return "";
        return ctx.length() > 24 ? ctx.substring(0, 24) + "…" : ctx;
    }

    public static Map<String, Object> toMap(Parsed p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("trackingNumber", p.trackingNumber);
        m.put("carrierCode", p.carrierCode);
        m.put("carrierName", p.carrierName);
        m.put("pickupCode", p.pickupCode);
        m.put("station", p.station);
        m.put("status", p.status == null ? "" : p.status.key);
        m.put("context", p.context);
        return m;
    }
}
