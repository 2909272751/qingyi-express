package com.qingyi.express.core;

import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Model.TrackEvent;
import com.qingyi.express.core.TrackProviders.TrackResult;

import java.util.ArrayList;
import java.util.List;

/**
 * 轨迹查询聚合：官方授权数据源优先（快递100 企业版 → 快递鸟 → 万象数据），快递100 公共源兜底，DEMO 单号走演示数据。
 */
public final class TrackAggregator {
    private TrackAggregator() {
    }

    public static final class Aggregated {
        public boolean ok;
        public String trackingNumber = "";
        public String carrierCode = "";
        public String carrierName = "";
        public Status status = Status.UNKNOWN;
        public List<TrackEvent> events = new ArrayList<>();
        public String source = "";
        public String sourceLabel = "";
        public boolean demo;
        public String error = "";
    }

    public static Aggregated track(Config cfg, String rawNumber, String carrierCode, String phone) {
        String num = StatusMapper.cleanTrackingNumber(rawNumber);
        Aggregated fail = new Aggregated();
        fail.trackingNumber = num;
        fail.carrierCode = carrierCode == null ? "" : carrierCode;
        fail.carrierName = fail.carrierCode.isEmpty() ? "" : Carriers.nameOf(fail.carrierCode);
        if (!StatusMapper.isValidTrackingNumber(num)) {
            fail.error = "单号格式不正确，请输入 6–30 位字母或数字组成的快递单号";
            return fail;
        }
        if (num.startsWith("DEMO")) {
            return finalize(num, TrackProviders.trackDemo(num), "shunfeng");
        }

        List<Detector.Candidate> candidates;
        if (carrierCode != null && !carrierCode.isEmpty()) {
            candidates = new ArrayList<>();
            candidates.add(new Detector.Candidate(carrierCode, Carriers.nameOf(carrierCode), 1.0));
        } else {
            candidates = Detector.detect(cfg, num);
            if (candidates.isEmpty()) {
                fail.error = "未能自动识别承运商，请手动选择快递公司后重试";
                return fail;
            }
        }

        boolean official = !cfg.kuaidi100Key.isEmpty() && !cfg.kuaidi100Customer.isEmpty();
        boolean kdniao = !cfg.kdniaoId.isEmpty() && !cfg.kdniaoKey.isEmpty();
        boolean wanxiang = cfg.wanxiangKey != null && !cfg.wanxiangKey.isEmpty();
        if (!official && !kdniao && !wanxiang && !cfg.publicEnabled) {
            fail.error = "没有可用的数据源，请在设置中开启公共源或配置官方接口";
            return fail;
        }

        List<String> errors = new ArrayList<>();
        Aggregated pending = null;
        String lastCarrier = candidates.get(0).carrierCode;
        int tryCount = (carrierCode != null && !carrierCode.isEmpty()) ? 1 : Math.min(2, candidates.size());
        for (int ci = 0; ci < tryCount; ci++) {
            String code = candidates.get(ci).carrierCode;
            lastCarrier = code;
            // 按优先级顺序逐个尝试，命中轨迹即停（不再把后面所有源都请求一遍，省流量省电）
            for (int pi = 0; pi < 4; pi++) {
                TrackResult r;
                if (pi == 0) { if (!official) continue; r = TrackProviders.trackOfficial(cfg, num, code, phone); }
                else if (pi == 1) { if (!kdniao) continue; r = TrackProviders.trackKdniao(cfg, num, code, phone); }
                else if (pi == 2) { if (!wanxiang) continue; r = TrackProviders.trackWanxiang(cfg, num, code, phone); }
                else { if (!cfg.publicEnabled) continue; r = TrackProviders.trackPublic(num, code, phone); }
                if (r.ok) {
                    Aggregated agg = finalize(num, r, code);
                    if (!agg.events.isEmpty()) return agg;
                    if (pending == null) pending = agg;
                } else if (!r.error.isEmpty()) {
                    errors.add(r.sourceLabel + "：" + r.error);
                }
            }
            if (pending != null) break;
        }
        if (pending != null) return pending;
        fail.carrierCode = lastCarrier;
        fail.carrierName = Carriers.nameOf(lastCarrier);
        fail.error = errors.isEmpty() ? "查询失败，请稍后重试" : ("查询失败：" + errors.get(0));
        return fail;
    }

    private static Aggregated finalize(String num, TrackResult r, String fallbackCode) {
        Aggregated a = new Aggregated();
        List<TrackEvent> events = new ArrayList<>();
        for (TrackEvent e : r.events) if (!StatusMapper.isPlaceholder(e)) events.add(e);
        boolean real = StatusMapper.hasRealEvents(events);
        a.ok = true;
        a.trackingNumber = num;
        a.events = real ? events : new ArrayList<TrackEvent>();
        a.status = real ? (r.status == null ? Status.IN_TRANSIT : r.status) : Status.UNKNOWN;
        a.carrierCode = r.carrierCode == null || r.carrierCode.isEmpty() ? fallbackCode : r.carrierCode;
        if (r.demo && "demo".equals(a.carrierCode)) a.carrierName = "演示快递";
        else a.carrierName = r.carrierName == null || r.carrierName.isEmpty() ? Carriers.nameOf(a.carrierCode) : r.carrierName;
        a.source = r.source;
        a.sourceLabel = r.sourceLabel;
        a.demo = r.demo;
        if (!real) a.error = "暂未查询到物流信息，可能尚未揽收或单号有误";
        return a;
    }
}
