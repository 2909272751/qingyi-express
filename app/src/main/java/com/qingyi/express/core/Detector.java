package com.qingyi.express.core;

import com.qingyi.express.core.Model.Carrier;
import com.qingyi.express.core.Model.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 单号识别：本地前缀/号段规则 + 快递100 自动识别接口。 */
public final class Detector {
    private Detector() {
    }

    public static final class Candidate {
        public String carrierCode;
        public String carrierName;
        public double confidence;

        public Candidate(String carrierCode, String carrierName, double confidence) {
            this.carrierCode = carrierCode;
            this.carrierName = carrierName;
            this.confidence = confidence;
        }
    }

    private static final String[][] PREFIX_RULES = {
            {"JDVA", "jd", "0.99"}, {"JDV", "jd", "0.99"}, {"JDX", "jd", "0.99"}, {"JD", "jd", "0.97"},
            {"DPK", "debangkuaidi", "0.99"}, {"DP", "debangwuliu", "0.95"},
            {"SF", "shunfeng", "0.99"}, {"JT", "jtexpress", "0.99"}, {"YT", "yuantong", "0.99"},
    };

    /** 仅本地规则识别（不发网络请求），用于通知/短信快速入库 */
    public static List<Candidate> detectLocal(String rawNumber) {
        String num = StatusMapper.cleanTrackingNumber(rawNumber);
        List<Candidate> out = new ArrayList<>();
        if (num.isEmpty()) return out;
        if (num.startsWith("DEMO")) {
            out.add(new Candidate("demo", "演示快递", 1.0));
            return out;
        }
        if (num.matches("^[A-Z]{2}\\d{9}CN$")) {
            out.add(new Candidate("ems", "EMS", 0.96));
            return out;
        }
        for (String[] rule : PREFIX_RULES) {
            if (num.startsWith(rule[0]) && num.length() >= rule[0].length() + 8) {
                out.add(new Candidate(rule[1], Carriers.nameOf(rule[1]), Double.parseDouble(rule[2])));
                break;
            }
        }
        if (out.isEmpty() && num.matches("^\\d+$")) {
            for (Carrier c : Carriers.ALL) {
                for (String p : c.patterns) {
                    if (p.contains("[A-Z]") || p.contains("YT")) continue;
                    try {
                        if (java.util.regex.Pattern.compile(p).matcher(num).matches()) {
                            out.add(new Candidate(c.code, c.name, 0.55));
                            break;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return out;
    }

    /** 完整识别：本地规则优先，数字单号/未知前缀再调快递100 自动识别 */
    public static List<Candidate> detect(Config cfg, String rawNumber) {
        String num = StatusMapper.cleanTrackingNumber(rawNumber);
        List<Candidate> local = detectLocal(num);
        for (Candidate c : local) {
            if (c.confidence >= 0.97) return local;
        }
        Map<String, Candidate> merged = new LinkedHashMap<>();
        for (Candidate c : remoteDetect(cfg, num)) merged.put(c.carrierCode, c);
        for (Candidate c : local) {
            Candidate prev = merged.get(c.carrierCode);
            if (prev == null || prev.confidence < c.confidence) merged.put(c.carrierCode, c);
        }
        List<Candidate> out = new ArrayList<>(merged.values());
        java.util.Collections.sort(out, (a, b) -> Double.compare(b.confidence, a.confidence));
        return out;
    }

    private static List<Candidate> remoteDetect(Config cfg, String num) {
        List<Candidate> out = new ArrayList<>();
        try {
            String url;
            if (!cfg.kuaidi100Key.isEmpty()) {
                url = "https://www.kuaidi100.com/autonumber/auto?num=" + enc(num) + "&key=" + enc(cfg.kuaidi100Key);
            } else if (cfg.publicEnabled) {
                url = "https://www.kuaidi100.com/autonumber/autoComNum?resultv2=1&text=" + enc(num);
            } else {
                return out;
            }
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Referer", "https://www.kuaidi100.com/");
            Http.Response resp = Http.get(url, h, 8000);
            Map<String, Object> json = Json.parseObject(resp.body);
            for (Object o : Json.list(json, "auto")) {
                Map<String, Object> item = Json.obj(o);
                String code = Json.str(item, "comCode");
                if (code.isEmpty()) continue;
                Carrier c = Carriers.byCode(code);
                out.add(new Candidate(code, c != null ? c.name : Json.str(item, "name"), 0.9));
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
