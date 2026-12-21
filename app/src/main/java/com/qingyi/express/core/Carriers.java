package com.qingyi.express.core;

import com.qingyi.express.core.Model.Carrier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 承运商目录（code 与快递100 一致；kdniao 为快递鸟 ShipperCode）。 */
public final class Carriers {
    private Carriers() {
    }

    public static final List<Carrier> ALL = new ArrayList<>();
    private static final Map<String, Carrier> BY_CODE = new LinkedHashMap<>();

    private static void add(String code, String name, String shortName, String phone, String site, int color,
                            String kdniao, String[] prefixes, String[] patterns, boolean popular) {
        Carrier c = new Carrier(code, name, shortName, phone, site, color, kdniao, prefixes, patterns, popular);
        ALL.add(c);
        BY_CODE.put(code, c);
    }

    static {
        add("shunfeng", "顺丰速运", "顺丰", "95338", "https://www.sf-express.com", 0xFF1F2A37, "SF", new String[]{"SF"}, null, true);
        add("zhongtong", "中通快递", "中通", "95311", "https://www.zto.com", 0xFF1B4FD8, "ZTO", null, new String[]{"^7[3-9]\\d{12}$", "^75\\d{12}$"}, true);
        add("yuantong", "圆通速递", "圆通", "95554", "https://www.yto.net.cn", 0xFF5B2D90, "YTO", new String[]{"YT"}, new String[]{"^[DY]\\d{12,13}$"}, true);
        add("shentong", "申通快递", "申通", "95543", "https://www.sto.cn", 0xFFE8590C, "STO", null, new String[]{"^77\\d{13}$", "^773\\d{12}$", "^[468]\\d{12,13}$"}, true);
        add("yunda", "韵达速递", "韵达", "95546", "https://www.yundaex.com", 0xFFC92A2A, "YD", null, new String[]{"^4[3-9]\\d{11}$", "^[3-9]\\d{12}$"}, true);
        add("jtexpress", "极兔速递", "极兔", "956025", "https://www.jtexpress.com.cn", 0xFFD9480F, "JTSD", new String[]{"JT"}, null, true);
        add("jd", "京东物流", "京东", "950616", "https://www.jdl.com", 0xFFD62728, "JD", new String[]{"JDV", "JDX", "JD"}, null, true);
        add("ems", "EMS", "EMS", "11183", "https://www.ems.com.cn", 0xFF0B7285, "EMS", new String[]{"E", "L"}, new String[]{"^[A-Z]{2}\\d{9}CN$"}, true);
        add("youzhengguonei", "邮政快递包裹", "邮政", "11183", "https://www.chinapost.com.cn", 0xFF0B7285, "YZPY", null, new String[]{"^98\\d{11}$", "^9[5-9]\\d{11}$"}, true);
        add("debangkuaidi", "德邦快递", "德邦", "95353", "https://www.deppon.com", 0xFF1C3D8F, "DBL", new String[]{"DPK"}, null, true);
        add("debangwuliu", "德邦物流", "德邦", "95353", "https://www.deppon.com", 0xFF1C3D8F, "DBL", new String[]{"DP"}, null, false);
        add("huitongkuaidi", "百世快递", "百世", "95320", "https://www.800bestex.com", 0xFFE03131, "HTKY", null, null, false);
        add("baishiwuliu", "百世快运", "百世快运", "95320", "https://www.800best.com", 0xFFE03131, null, null, null, false);
        add("kuayue", "跨越速运", "跨越", "95324", "https://www.ky-express.com", 0xFF1864AB, "KYE", null, null, false);
        add("annengwuliu", "安能物流", "安能", "95344", "https://www.ane56.com", 0xFFF08C00, "ANE", null, null, false);
        add("zhongtongkuaiyun", "中通快运", "中通快运", "95720", "https://www.zto56.com", 0xFF1B4FD8, "ZTKY", null, null, false);
        add("shunfengkuaiyun", "顺丰快运", "顺丰快运", "95338", "https://www.sf-express.com", 0xFF1F2A37, "SF", null, null, false);
        add("yimidida", "壹米滴答", "壹米滴答", "95058", "https://www.yimidida.com", 0xFF2B8A3E, "YMDD", null, null, false);
        add("danniao", "丹鸟", "丹鸟", "9519656", "https://www.danniao.com", 0xFFE8590C, null, null, null, false);
        add("suning", "苏宁物流", "苏宁", "95315", "https://wuliu.suning.com", 0xFFF08C00, "SNWL", null, null, false);
        add("zhaijisong", "宅急送", "宅急送", "4006789000", "https://www.zjs.com.cn", 0xFF2B8A3E, "ZJS", null, null, false);
        add("suer", "速尔快递", "速尔", "95310", "https://www.suer56.com", 0xFF1864AB, null, null, null, false);
        add("youshuwuliu", "优速物流", "优速", "95324", "https://www.uc56.com", 0xFF5F3DC4, null, null, null, false);
        add("kuaijiesudi", "快捷速递", "快捷", "4008304888", "https://www.fastexpress.com.cn", 0xFF1864AB, null, null, null, false);
        add("quanfengkuaidi", "全峰快递", "全峰", "4001000001", "https://www.qfkd.com.cn", 0xFFC92A2A, null, null, null, false);
        add("tiandihuayu", "天地华宇", "天地华宇", "4008086666", "https://www.hoau.net", 0xFFE8590C, null, null, null, false);
        add("suteng", "速腾快递", "速腾", "95361", null, 0xFF1864AB, null, null, null, false);
        add("xinfengwuliu", "信丰物流", "信丰", "4008306333", "https://www.xf-express.com", 0xFF2B8A3E, null, null, null, false);
        add("zhongyouwuliu", "中邮物流", "中邮", "11183", "https://www.ems.com.cn", 0xFF0B7285, null, null, null, false);
        add("ztky", "中铁快运", "中铁", "95572", "https://www.cre.cn", 0xFF1864AB, null, null, null, false);
        add("chinapost", "中国邮政", "中国邮政", "11183", "https://www.chinapost.com.cn", 0xFF0B7285, null, null, null, false);
        add("emsguoji", "EMS国际", "EMS国际", "11183", "https://www.ems.com.cn", 0xFF0B7285, null, null, null, false);
        add("zhongtongguoji", "中通国际", "中通国际", "95311", "https://www.zto.com", 0xFF1B4FD8, null, null, null, false);
        add("yuantongguoji", "圆通国际", "圆通国际", "95554", "https://www.yto.net.cn", 0xFF5B2D90, null, null, null, false);
        add("jdkuaiyun", "京东快运", "京东快运", "950616", "https://www.jdl.com", 0xFFD62728, null, null, null, false);
        add("dhl", "DHL", "DHL", "95380", "https://www.dhl.com/cn-zh", 0xFFD4A000, "DHL", null, null, false);
        add("ups", "UPS", "UPS", "8008208388", "https://www.ups.com", 0xFF7B4B1E, "UPS", null, null, false);
        add("usps", "USPS", "USPS", "", "https://www.usps.com", 0xFF1B4FD8, "USPS", null, null, false);
        add("yamato", "雅玛多", "雅玛多", "", "https://www.yamato.com.cn", 0xFF1F2A37, "YMT", null, null, false);
        add("fanyukuaidi", "凡宇快递", "凡宇", "4008888516", null, 0xFF5F3DC4, null, null, null, false);
        add("esoway", "易速递", "易速递", "", null, 0xFF2B8A3E, null, null, null, false);
    }

    public static Carrier byCode(String code) {
        return code == null ? null : BY_CODE.get(code);
    }

    public static String nameOf(String code) {
        Carrier c = byCode(code);
        return c != null ? c.name : (code == null || code.isEmpty() ? "未知承运商" : code);
    }

    /** 按名称模糊匹配（菜鸟返回的 partnerName → 内部 code） */
    public static String codeByName(String name) {
        if (name == null || name.isEmpty()) return "";
        String n = name.replace("速运", "").replace("速递", "").replace("快递", "").replace("物流", "").replace("快运", "").replace("国际", "").replace("包裹", "").replace("集团", "").replace("有限公司", "").trim();
        if (n.isEmpty()) n = name;
        for (Carrier c : ALL) {
            String cn = c.name.replace("速运", "").replace("速递", "").replace("快递", "").replace("物流", "").replace("快运", "").replace("国际", "").replace("包裹", "").replace("集团", "").replace("有限公司", "");
            if (cn.equals(n) || c.shortName.equals(n) || c.name.equals(name)) return c.code;
        }
        if (name.contains("顺丰")) return "shunfeng";
        if (name.contains("中通")) return "zhongtong";
        if (name.contains("圆通")) return "yuantong";
        if (name.contains("申通")) return "shentong";
        if (name.contains("韵达")) return "yunda";
        if (name.contains("极兔")) return "jtexpress";
        if (name.contains("京东")) return "jd";
        if (name.contains("德邦")) return "debangkuaidi";
        if (name.contains("邮政") || name.contains("邮局")) return "youzhengguonei";
        if (name.toUpperCase().contains("EMS")) return "ems";
        if (name.contains("百世")) return "huitongkuaidi";
        if (name.contains("跨越")) return "kuayue";
        if (name.contains("安能")) return "annengwuliu";
        if (name.contains("丹鸟")) return "danniao";
        if (name.contains("苏宁")) return "suning";
        if (name.contains("宅急送")) return "zhaijisong";
        if (name.contains("壹米")) return "yimidida";
        return "";
    }
}
