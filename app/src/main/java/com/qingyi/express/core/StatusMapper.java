package com.qingyi.express.core;

import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Model.TrackEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** 物流状态归一化：文本推断、快递100/快递鸟状态码映射、事件去重排序。 */
public final class StatusMapper {
    private StatusMapper() {
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("查无结果|暂无轨迹|暂无信息|暂无物流|无轨迹|无记录|没有找到|未查到|单号不存在|查询无结果|数据未更新");
    // 注意：不要把"感谢使用"、"已代收"算作已签收——"驿站代收/已代收，请凭取件码领取"是到站不是签收，
    // 且几乎所有快递短信末尾都有"感谢使用"，会把待取件/在途件误判成已签收（在首页"待取件"里 1~2 秒后消失）。
    private static final Pattern P_DELIVERED = Pattern.compile("已签收|签收成功|已妥投|本人签收|已取件|代签收|已投递|已领取|已被领取|已取走|已被取走|已取出|取件成功|取件完成|已完成取件|已从[^，。；;]{0,12}取出|签收人");
    private static final Pattern P_RETURNED = Pattern.compile("退回|退件|已退签|退回寄件人|返仓");
    private static final Pattern P_EXCEPTION = Pattern.compile("拒签|拒收|异常|疑难|丢失|破损|滞留|派送失败|投递失败|无法联系|地址不详|无人接收|超时未取");
    private static final Pattern P_OUT = Pattern.compile("派送中|派件中|正在派送|派送员|安排派送|开始派送|正在为您派送|派送进行|待取件|到站|已到达驿站|待领取|请凭取件码|取件码|已代收|驿站代收|营业点】派送|由【[^】]*】派送|正在派送中|已安排投递|正在投递");
    private static final Pattern P_PICKED = Pattern.compile("已揽收|已收件|已揽件|揽收成功|已收寄|收寄|已发货");
    private static final Pattern P_TRANSIT = Pattern.compile("运输中|在途|已发出|已离开|离开|已到达|到达|转运|分拨|已装车|清关|已出库|已入库|发往|已到达目的地");

    public static boolean isPlaceholder(TrackEvent e) {
        return e == null || e.context == null || e.context.trim().isEmpty() || PLACEHOLDER.matcher(e.context).find();
    }

    public static boolean hasRealEvents(List<TrackEvent> events) {
        if (events == null) return false;
        for (TrackEvent e : events) if (!isPlaceholder(e)) return true;
        return false;
    }

    public static Status inferStatusFromText(String text) {
        if (text == null) return null;
        String t = text.trim();
        if (t.isEmpty()) return null;
        if (P_DELIVERED.matcher(t).find()) return Status.DELIVERED;
        // "已代收"分两种：驿站/快递柜代收（待取件，不算签收）与物业/邻居代收（算签收）
        boolean stationLike = t.contains("驿站") || t.contains("取件码") || t.contains("凭取") || t.contains("到站")
                || t.contains("自提") || t.contains("丰巢") || t.contains("快递柜") || t.contains("待取");
        if (!stationLike && t.contains("已代收")) return Status.DELIVERED;
        if (P_RETURNED.matcher(t).find()) return Status.RETURNED;
        if (P_EXCEPTION.matcher(t).find()) return Status.EXCEPTION;
        if (P_OUT.matcher(t).find()) return Status.OUT_FOR_DELIVERY;
        if (P_PICKED.matcher(t).find()) return Status.PICKED_UP;
        if (P_TRANSIT.matcher(t).find()) return Status.IN_TRANSIT;
        return null;
    }

    /**
     * 快递100 state 映射。
     * 注意：公共源/部分接口对"测试单号"会返回虚假的 state=3（已签收），但最新描述其实是"派送中"。
     * 因此当最新事件的文本状态与 state 明显冲突时，以最新事件的文本推断为准。
     */
    public static Status mapKuaidi100State(String state, List<TrackEvent> events) {
        if (!hasRealEvents(events)) {
            if ("1".equals(state)) return Status.PICKED_UP;
            if ("5".equals(state)) return Status.OUT_FOR_DELIVERY;
            return Status.UNKNOWN;
        }
        String s = state == null ? "" : state;
        Status mapped;
        switch (s) {
            case "0": mapped = Status.IN_TRANSIT; break;
            case "1": mapped = Status.PICKED_UP; break;
            case "2": mapped = Status.EXCEPTION; break;
            case "3": mapped = Status.DELIVERED; break;
            case "4": mapped = Status.RETURNED; break;
            case "5": mapped = Status.OUT_FOR_DELIVERY; break;
            case "6": mapped = Status.RETURNED; break;
            case "7": case "8": case "11": case "12": case "13": mapped = Status.IN_TRANSIT; break;
            case "9": case "10": mapped = Status.EXCEPTION; break;
            case "14": mapped = Status.PENDING; break;
            default:
                Status inferred = inferStatusFromText(events.get(0).context);
                return inferred != null ? inferred : Status.IN_TRANSIT;
        }
        // 文本状态与接口状态冲突时，以最新事件文本为准（更可信）
        Status textStatus = inferStatusFromText(events.get(0).context);
        if (textStatus != null && textStatus != mapped) {
            if (mapped == Status.DELIVERED && textStatus != Status.DELIVERED && textStatus != Status.RETURNED) return textStatus;
            if (mapped == Status.IN_TRANSIT && (textStatus == Status.OUT_FOR_DELIVERY || textStatus == Status.PICKUP || textStatus == Status.EXCEPTION || textStatus == Status.DELIVERED || textStatus == Status.RETURNED)) return textStatus;
            if (mapped == Status.PICKED_UP && (textStatus == Status.IN_TRANSIT || textStatus == Status.OUT_FOR_DELIVERY || textStatus == Status.DELIVERED)) return textStatus;
        }
        return mapped;
    }

    /** 快递鸟 State 映射 */
    public static Status mapKdniaoState(String state, List<TrackEvent> events) {
        if (!hasRealEvents(events)) return Status.UNKNOWN;
        String s = state == null ? "" : state;
        switch (s) {
            case "1": return Status.PICKED_UP;
            case "2": return Status.IN_TRANSIT;
            case "3": return Status.DELIVERED;
            case "4": return Status.EXCEPTION;
            case "5": case "6": return Status.IN_TRANSIT;
            default:
                Status inferred = inferStatusFromText(events.get(0).context);
                return inferred != null ? inferred : Status.IN_TRANSIT;
        }
    }

    /** 菜鸟 logisticsStatus 映射（兼容 SIGN/SIGNED/TMS_SIGN/DELIVERED 及 PICKED 系列，未知状态码由调用方再按文本兜底） */
    public static Status mapCainiaoStatus(String status) {
        if (status == null) return Status.UNKNOWN;
        switch (status.trim().toUpperCase()) {
            case "SIGN": case "SIGNED": case "TMS_SIGN": case "DELIVERED":
            case "PICKED": case "PICKEDUP": case "PICKED_UP": case "TAKEN":
                return Status.DELIVERED;
            case "SEND": case "SENDING": case "DELIVERING": return Status.OUT_FOR_DELIVERY;
            case "TRANSIT": case "TRANSPORT": case "RESEND": return Status.IN_TRANSIT;
            case "ACCEPT": case "GOT": case "CONSIGN": return Status.PICKED_UP;
            case "CREATE": return Status.PENDING;
            case "STATION": case "AGENT_SIGN": return Status.PICKUP;
            case "RETURN": case "REJECT": return Status.RETURNED;
            case "FAIL": case "FAILED": case "EXCEPTION": case "LOST": return Status.EXCEPTION;
            default: return Status.UNKNOWN;
        }
    }

    public static String cainiaoStatusText(String status) {
        if (status == null) return "未知";
        switch (status.trim().toUpperCase()) {
            case "SIGN": case "SIGNED": case "TMS_SIGN": case "DELIVERED":
            case "PICKED": case "PICKEDUP": case "PICKED_UP": case "TAKEN":
                return "已签收";
            case "SEND": case "SENDING": case "DELIVERING": return "派送中";
            case "TRANSIT": case "TRANSPORT": return "运输中";
            case "ACCEPT": case "GOT": case "CONSIGN": return "已揽收";
            case "CREATE": return "已下单";
            case "STATION": return "到站待取";
            case "AGENT_SIGN": return "待取件";
            case "RESEND": return "转投";
            case "RETURN": case "REJECT": return "退回";
            case "FAIL": case "FAILED": case "EXCEPTION": case "LOST": return "物流异常";
            default: return status;
        }
    }

    public static String normalizeTime(String time) {
        if (time == null) return "";
        String t = time.trim().replace('/', '-').replace('T', ' ');
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\d{4})-(\\d{1,2})-(\\d{1,2})(?:\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?")
                .matcher(t);
        if (!m.find()) return t;
        String h = m.group(4) == null ? "00" : pad2(m.group(4));
        String mi = m.group(5) == null ? "00" : pad2(m.group(5));
        String s = m.group(6) == null ? "00" : pad2(m.group(6));
        return String.format("%s-%s-%s %s:%s:%s", m.group(1), pad2(m.group(2)), pad2(m.group(3)), h, mi, s);
    }

    private static String pad2(String v) {
        return v.length() == 1 ? "0" + v : v;
    }

    /** 解析 "yyyy-MM-dd HH:mm:ss" 为时间戳（毫秒），失败返回 0 */
    public static long parseTime(String time) {
        if (time == null) return 0;
        String t = normalizeTime(time);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\d{4})-(\\d{2})-(\\d{2})\\s+(\\d{2}):(\\d{2}):(\\d{2})").matcher(t);
        if (!m.find()) return 0;
        try {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
            c.set(java.util.Calendar.MILLISECOND, 0);
            return c.getTimeInMillis();
        } catch (Exception e) {
            return 0;
        }
    }

    /** 去重、按时间倒序（最新在前）、并标注每条事件推断状态 */
    public static List<TrackEvent> normalizeEvents(List<TrackEvent> raw) {
        List<TrackEvent> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (TrackEvent e : raw) {
            if (e == null) continue;
            String ctx = e.context == null ? "" : e.context.replaceAll("\\s+", " ").trim();
            if (ctx.isEmpty()) continue;
            String time = normalizeTime(e.time == null ? "" : e.time);
            String key = time + "|" + ctx;
            if (!seen.add(key)) continue;
            TrackEvent n = new TrackEvent(time, ctx, e.location == null || e.location.trim().isEmpty() ? null : e.location.trim());
            n.status = inferStatusFromText(ctx);
            out.add(n);
        }
        Collections.sort(out, new Comparator<TrackEvent>() {
            @Override
            public int compare(TrackEvent a, TrackEvent b) {
                return Long.compare(parseTime(b.time), parseTime(a.time));
            }
        });
        return out;
    }

    public static Status resolveStatus(Status mapped, List<TrackEvent> events) {
        if (!hasRealEvents(events)) return Status.UNKNOWN;
        return mapped == null ? Status.UNKNOWN : mapped;
    }

    /** 校验单号格式 */
    public static boolean isValidTrackingNumber(String num) {
        if (num == null) return false;
        if (!num.matches("^[A-Z0-9]{6,30}$")) return false;
        if (num.startsWith("DEMO") && num.length() >= 5) return true;
        return num.matches(".*\\d.*");
    }

    public static String cleanTrackingNumber(String input) {
        if (input == null) return "";
        return input.replaceAll("[\\s\\-_]", "").toUpperCase();
    }
}
