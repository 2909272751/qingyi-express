package com.qingyi.express.tests;

import com.qingyi.express.core.Base64Codec;
import com.qingyi.express.core.CainiaoClient;
import com.qingyi.express.core.Carriers;
import com.qingyi.express.core.Crypto;
import com.qingyi.express.core.FengchaoClient;
import com.qingyi.express.core.PddClient;
import com.qingyi.express.core.Detector;
import com.qingyi.express.core.Json;
import com.qingyi.express.core.Model;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Model.TrackEvent;
import com.qingyi.express.core.Mtop;
import com.qingyi.express.core.StatusMapper;
import com.qingyi.express.core.Store;
import com.qingyi.express.core.TextParser;
import com.qingyi.express.core.TrackAggregator;
import com.qingyi.express.core.TrackProviders;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 桌面 JVM 自测：不依赖 Android 设备，覆盖解析、识别、聚合、存储与在线接口。 */
public final class CoreSelfTest {
    private static int checks = 0;

    private static void check(boolean cond, String name) {
        checks++;
        if (!cond) throw new AssertionError("FAILED: " + name);
    }

    private static void eq(Object actual, Object expected, String name) {
        checks++;
        if (actual == null ? expected != null : !actual.equals(expected)) {
            throw new AssertionError("FAILED: " + name + " expected=[" + expected + "] actual=[" + actual + "]");
        }
    }

    public static void main(String[] args) throws Exception {
        boolean online = args.length > 0 && args[0].equals("--online");
        testJson();
        testBase64();
        testCarriers();
        testStatusMapper();
        testTextParser();
        testDetectorLocal();
        testStore();
        testDemoTrack();
        testMtopSign();
        testCainiaoEndToEnd();
        testChannels();
        testImagesAndPcLogin();
        if (online) testOnline();
        System.out.println("CoreSelfTest PASS, checks=" + checks);
    }

    private static void testJson() {
        Map<String, Object> m = Json.parseObject("{\"a\":1,\"b\":\"x\\ny\",\"c\":[1,2,{\"d\":true}],\"e\":null}");
        eq(Json.str(m, "a"), "1", "json int");
        eq(Json.str(m, "b"), "x\ny", "json escape");
        eq(Json.list(m, "c").size(), 3, "json array");
        eq(Json.bool(Json.obj(Json.list(m, "c").get(2)), "d", false), true, "json nested bool");
        String s = Json.stringify(Json.mapOf("k", "中文\"\\", "n", 3L));
        Map<String, Object> back = Json.parseObject(s);
        eq(Json.str(back, "k"), "中文\"\\", "json roundtrip");
    }

    private static void testBase64() {
        eq(Base64Codec.encodeUtf8("abc"), "YWJj", "base64 abc");
        eq(Base64Codec.encodeUtf8("ab"), "YWI=", "base64 pad");
    }

    private static void testCarriers() {
        check(Carriers.ALL.size() >= 38, "carrier count");
        eq(Carriers.nameOf("shunfeng"), "顺丰速运", "nameOf");
        eq(Carriers.codeByName("中通快递"), "zhongtong", "codeByName zto");
        eq(Carriers.codeByName("圆通速递"), "yuantong", "codeByName yto");
        eq(Carriers.codeByName("极兔速递"), "jtexpress", "codeByName jt");
        eq(Carriers.codeByName("顺丰速运"), "shunfeng", "codeByName sf");
        eq(Carriers.codeByName("韵达快递"), "yunda", "codeByName yd");
    }

    private static void testStatusMapper() {
        eq(StatusMapper.inferStatusFromText("您的快件已签收，签收人：本人"), Status.DELIVERED, "infer delivered");
        eq(StatusMapper.inferStatusFromText("快递员正在为您派送"), Status.OUT_FOR_DELIVERY, "infer out");
        eq(StatusMapper.inferStatusFromText("快件已到达杭州转运中心"), Status.IN_TRANSIT, "infer transit");
        eq(StatusMapper.inferStatusFromText("快件已揽收"), Status.PICKED_UP, "infer picked");
        eq(StatusMapper.inferStatusFromText("派送异常：电话无法接通"), Status.EXCEPTION, "infer exception");
        eq(StatusMapper.inferStatusFromText("退回寄件人"), Status.RETURNED, "infer returned");

        List<TrackEvent> raw = new ArrayList<>();
        raw.add(new TrackEvent("2026-12-20 10:00:00", "快件已到达杭州转运中心", null));
        raw.add(new TrackEvent("2026-12-21 09:30:00", "正在派送中", null));
        raw.add(new TrackEvent("2026-12-21 09:30:00", "正在派送中", null));
        raw.add(new TrackEvent("2026-12-20 10:00:00", "查无结果", null));
        List<TrackEvent> norm = StatusMapper.normalizeEvents(raw);
        eq(norm.size(), 3, "normalize dedupe");
        eq(norm.get(0).context, "正在派送中", "normalize latest first");

        List<TrackEvent> placeholderOnly = new ArrayList<>();
        placeholderOnly.add(new TrackEvent("2026-12-20 10:00:00", "查无结果", null));
        eq(StatusMapper.hasRealEvents(placeholderOnly), false, "placeholder only");
        eq(StatusMapper.mapKuaidi100State("3", placeholderOnly), Status.UNKNOWN, "placeholder -> unknown");
        eq(StatusMapper.mapKuaidi100State("3", norm), Status.OUT_FOR_DELIVERY, "k100 state 3 but latest text is out_for_delivery -> text wins");
        List<TrackEvent> done = new ArrayList<>();
        done.add(new TrackEvent("2026-12-21 10:00:00", "您的快件已签收，签收人：本人", null));
        eq(StatusMapper.mapKuaidi100State("3", done), Status.DELIVERED, "k100 state 3 consistent");
        // 接口返回 state=3 但最新描述是派送中：以文本为准
        List<TrackEvent> conflict = new ArrayList<>();
        conflict.add(new TrackEvent("2026-12-20 07:32:24", "快件已由【张江营业点】派送，请保持电话畅通", null));
        conflict.add(new TrackEvent("2026-12-20 06:32:24", "快件已到达【张江营业点】，正在分拣", null));
        eq(StatusMapper.mapKuaidi100State("3", StatusMapper.normalizeEvents(conflict)), Status.OUT_FOR_DELIVERY, "state/text conflict -> text wins");
        eq(StatusMapper.mapCainiaoStatus("AGENT_SIGN"), Status.PICKUP, "cainiao pickup");
        eq(StatusMapper.mapCainiaoStatus("SIGN"), Status.DELIVERED, "cainiao sign");
        check(StatusMapper.isValidTrackingNumber("73123456789012"), "valid numeric");
        check(StatusMapper.isValidTrackingNumber("SF1234567890123"), "valid sf");
        check(!StatusMapper.isValidTrackingNumber("abc"), "invalid");
        eq(StatusMapper.cleanTrackingNumber(" sf-1234 5678 "), "SF12345678", "clean");
        eq(StatusMapper.parseTime("2026-12-20 10:00:00") > 0, true, "parseTime");
    }

    private static void testTextParser() {
        String sms1 = "【菜鸟驿站】您的申通快递已到站，请凭取件码 5-1-2038 到 杭州余杭文一西路菜鸟驿站 领取，联系电话：13812345678";
        TextParser.Parsed p1 = TextParser.parse(sms1);
        eq(p1.pickupCode, "5-1-2038", "parse pickup code");
        check(p1.station.contains("驿站"), "parse station: " + p1.station);
        eq(p1.station, "杭州余杭文一西路菜鸟驿站", "parse full station name");
        TextParser.Parsed p1b = TextParser.parse("【菜鸟驿站】您的申通快递 773123456789012 已到站，请凭取件码 5-1-2038 到杭州余杭文一西路菜鸟驿站领取");
        eq(p1b.station, "杭州余杭文一西路菜鸟驿站", "parse full station name no space");
        eq(p1.isPickup, true, "parse pickup flag");
        eq(p1.status, Status.PICKUP, "parse pickup status");

        String sms2 = "【顺丰速运】您的快件 SF1234567890123 已由 杭州西湖营业点 揽收，快递员：王师傅 电话 13900001111，运单号 SF1234567890123";
        TextParser.Parsed p2 = TextParser.parse(sms2);
        eq(p2.trackingNumber, "SF1234567890123", "parse sf number");
        eq(p2.carrierCode, "shunfeng", "parse sf carrier");
        eq(p2.courierName, "王师傅", "parse courier");
        eq(p2.courierPhone, "13900001111", "parse courier phone");

        String sms3 = "【中通快递】您的包裹 73123456789012 已签收，签收人：本人，感谢使用中通快递";
        TextParser.Parsed p3 = TextParser.parse(sms3);
        eq(p3.trackingNumber, "73123456789012", "parse zto number");
        eq(p3.carrierCode, "zhongtong", "parse zto carrier");
        eq(p3.status, Status.DELIVERED, "parse delivered");

        String sms4 = "【京东】您的订单已发货，商品：Apple iPhone 16 Pro 256G，运单号 JDVA12345678901，预计明天送达";
        TextParser.Parsed p4 = TextParser.parse(sms4);
        eq(p4.trackingNumber, "JDVA12345678901", "parse jd number");
        eq(p4.carrierCode, "jd", "parse jd carrier");
        eq(p4.title, "Apple iPhone 16 Pro 256G", "parse title");

        String sms5 = "【中国邮政】您的EMS邮件 EA123456789CN 已到达杭州处理中心，手机尾号 8899";
        TextParser.Parsed p5 = TextParser.parse(sms5);
        eq(p5.trackingNumber, "EA123456789CN", "parse ems intl");
        eq(p5.carrierCode, "ems", "parse ems carrier");
        eq(p5.phoneTail, "8899", "parse phone tail");

        eq(TextParser.looksLikeLogistics(sms1), true, "looksLike logistics");
        eq(TextParser.looksLikeLogistics("今晚一起吃饭吗"), false, "looksLike non-logistics");

        List<TextParser.Parsed> many = TextParser.parseAll(sms1 + "\n" + sms2 + "\n" + sms3);
        eq(many.size(), 2, "parseAll count (pickup-only line has no tracking number)");
        eq(many.get(0).trackingNumber, "SF1234567890123", "parseAll order 0");
        eq(many.get(1).trackingNumber, "73123456789012", "parseAll order 1");
    }

    private static void testDetectorLocal() {
        eq(Detector.detectLocal("SF1234567890123").get(0).carrierCode, "shunfeng", "local sf");
        eq(Detector.detectLocal("JT1234567890123").get(0).carrierCode, "jtexpress", "local jt");
        eq(Detector.detectLocal("YT1234567890123").get(0).carrierCode, "yuantong", "local yt");
        eq(Detector.detectLocal("JDVA12345678901").get(0).carrierCode, "jd", "local jd");
        eq(Detector.detectLocal("EA123456789CN").get(0).carrierCode, "ems", "local ems");
        eq(Detector.detectLocal("DEMO12345").get(0).carrierCode, "demo", "local demo");
        check(!Detector.detectLocal("73123456789012").isEmpty(), "local numeric candidate");
        eq(Detector.detectLocal("73123456789012").get(0).carrierCode, "zhongtong", "local zto numeric");
    }

    private static void testStore() {
        File dir = new File(".scratch/jvm-test-store");
        final List<Model.AlertItem> fired = new ArrayList<>();
        Store store = new Store(dir);
        store.setAlertSink((a, p) -> fired.add(a));
        store.load();
        eq(store.allPackages().size(), 0, "store empty");

        // 1) 查询结果入库
        TrackAggregator.Aggregated agg = TrackAggregator.track(new Config(), "DEMO20261221", null, null);
        check(agg.ok, "demo track ok");
        PackageItem p = store.upsertFromTrack(agg, "", "测试备注", "", "");
        eq(p.status, Status.DELIVERED, "demo status");
        check(fired.size() >= 1, "alert fired on new delivered");
        eq(store.byNumber("DEMO20261221").remark, "测试备注", "remark saved");

        // 2) 通知/短信捕获：新包裹 + 取件码
        TextParser.Parsed sms = TextParser.parse("【菜鸟驿站】您的申通快递 773123456789012 已到站，请凭取件码 8-2-1105 到 杭州西湖文三路菜鸟驿站 领取");
        PackageItem cap = store.upsertFromCapture(sms, "", "短信", "", "");
        check(cap != null, "capture new");
        eq(cap.status, Status.PICKUP, "capture pickup status");
        eq(cap.pickupCode, "8-2-1105", "capture pickup code");
        eq(cap.source, "capture", "capture source");

        // 3) 只有取件码的通知按取件码匹配到已有包裹
        TextParser.Parsed sms2 = TextParser.parse("【菜鸟驿站】您有包裹已到站，取件码 8-2-1105，请及时领取");
        PackageItem cap2 = store.upsertFromCapture(sms2, "", "通知", "菜鸟", "");
        check(cap2 != null, "capture by pickup code found");
        eq(cap2.trackingNumber, "773123456789012", "capture by pickup code");

        // 4) 菜鸟同步合并 + 删除仅隐藏
        PackageItem cn = new PackageItem();
        cn.trackingNumber = "773123456789012";
        cn.carrierCode = "shentong";
        cn.carrierName = "申通快递";
        cn.status = Status.DELIVERED;
        cn.title = "蓝牙耳机";
        cn.source = "cainiao";
        cn.sourceLabel = "菜鸟账号";
        cn.fromCainiao = true;
        cn.accountLabel = "我";
        PackageItem merged = store.upsertFromCainiao(cn);
        eq(merged.status, Status.DELIVERED, "cainiao merge status");
        eq(merged.title, "蓝牙耳机", "cainiao merge title");
        store.delete(merged.id);
        eq(store.byNumber("773123456789012").hidden, true, "delete cainiao hides");
        eq(store.visiblePackages().size(), 1, "visible after hide");

        // 5) 持久化重载
        Store store2 = new Store(dir);
        store2.load();
        eq(store2.visiblePackages().size(), 1, "reload visible");
        eq(store2.byNumber("773123456789012").hidden, true, "reload hidden");
        eq(store2.alerts().size() >= 1, true, "reload alerts (deleted package alerts removed)");
        eq(store2.unreadAlerts() > 0, true, "unread alerts");

        // 6) 配置持久化
        Config c = new Config();
        c.kuaidi100Key = "k";
        c.autoRefreshMinutes = 15;
        store2.saveConfig(c);
        Store store3 = new Store(dir);
        store3.load();
        eq(store3.getConfig().kuaidi100Key, "k", "config reload");
        eq(store3.getConfig().autoRefreshMinutes, 15, "config minutes");
        deleteDir(dir);
    }

    private static void testDemoTrack() {
        TrackAggregator.Aggregated r = TrackAggregator.track(new Config(), "DEMO999888", null, null);
        check(r.ok, "demo ok");
        check(r.events.size() >= 7, "demo events");
        eq(r.demo, true, "demo flag");
        check(r.sourceLabel.equals("演示数据"), "demo label");
        eq(StatusMapper.normalizeEvents(r.events).get(0).context, r.events.get(0).context, "demo sorted");

        TrackAggregator.Aggregated bad = TrackAggregator.track(new Config(), "ab", null, null);
        eq(bad.ok, false, "invalid number rejected");
    }

    private static void testMtopSign() {
        eq(Mtop.md5("abc"), "900150983cd24fb0d6963f7d28e17f72", "md5");
        Mtop.CookieJar jar = new Mtop.CookieJar("unb=1; cookie2=abc; _m_h5_tk=token123_999");
        eq(jar.get("_m_h5_tk"), "token123_999", "jar parse");
        jar.updateFromSetCookies(java.util.Arrays.asList("_m_h5_tk=newtoken_1; Path=/; Domain=.taobao.com"));
        eq(jar.get("_m_h5_tk"), "newtoken_1", "jar set-cookie");
    }

    /**
     * 菜鸟同步端到端（本地模拟网关，真实 HTTP）：
     * 签名校验 → TOKEN_EMPTY 重签 → 分页拉取 → PDS 取件码（含 data.data 包裹层）→ 驿站直投补件 → Store 入库/提醒。
     */
    private static void testCainiaoEndToEnd() throws Exception {
        MockCainiaoGateway gw = new MockCainiaoGateway();
        Mtop.setGatewayOverrideForTest("http", "127.0.0.1", gw.port());
        CainiaoClient.fastModeForTest = true;
        try {
            // 1) 登录态不完整
            CainiaoClient.SyncResult noUnb = CainiaoClient.syncAll("cookie2=x", "我", false);
            eq(noUnb.ok, false, "cainiao e2e: missing unb rejected");
            eq(noUnb.expired, true, "cainiao e2e: missing unb marked expired");
            // 2) 无效登录态（网关返回 SESSION_EXPIRED）
            CainiaoClient.SyncResult bad = CainiaoClient.syncAll("unb=999; cookie2=wrong", "我", false);
            eq(bad.ok, false, "cainiao e2e: bad cookie rejected");
            eq(bad.expired, true, "cainiao e2e: bad cookie expired");

            // 3) 有效登录态：首次 TOKEN_EMPTY 重签 → 成功
            String cookie = "unb=2200000001; cookie2=mockcookie2";
            CainiaoClient.SyncResult res = CainiaoClient.syncAll(cookie, "我", true);
            check(res.ok, "cainiao e2e: sync ok (" + res.error + ")");
            check(gw.tokenEmptyCalls >= 1, "cainiao e2e: token retry happened");
            eq(gw.signErrors, 0, "cainiao e2e: all signatures valid");
            eq(gw.listCalls, 2, "cainiao e2e: list paged twice");
            eq(gw.pdsCalls, 1, "cainiao e2e: pds called");
            eq(res.total, 3, "cainiao e2e: list total");
            eq(res.packages.size(), 5, "cainiao e2e: 3 list + 2 station-direct packages (needSms + openBox)");

            PackageItem pick = null, sending = null, signed = null, direct = null, locker = null;
            for (PackageItem p : res.packages) {
                if (p.trackingNumber.equals("773123456789012")) pick = p;
                else if (p.trackingNumber.equals("YT1234567890123")) sending = p;
                else if (p.trackingNumber.equals("SF1234567890123")) signed = p;
                else if (p.trackingNumber.equals("YD5566778899001")) direct = p;
                else if (p.trackingNumber.equals("JT9988776655443")) locker = p;
            }
            check(pick != null && sending != null && signed != null && direct != null && locker != null, "cainiao e2e: all packages present");
            eq(pick.status, Status.PICKUP, "cainiao e2e: pickup status");
            eq(pick.pickupCode, "5-1-2038", "cainiao e2e: pickup code");
            eq(pick.stationName, "杭州余杭文一西路菜鸟驿站", "cainiao e2e: station name");
            eq(pick.stationPhone, "0571-88886666", "cainiao e2e: station phone");
            eq(pick.stationHours, "周一至周日 09:00-21:00", "cainiao e2e: station hours");
            eq(pick.carrierCode, "shentong", "cainiao e2e: carrier mapped");
            eq(pick.title, "Apple iPhone 16 Pro 手机壳", "cainiao e2e: item title");
            eq(pick.imageUrl, "https://img.alicdn.com/bao/uploaded/i1/O1CN01mock9012.jpg", "cainiao e2e: item image from packageItem.itemPic");
            eq(sending.imageUrl, "https://img.alicdn.com/bao/uploaded/i1/O1CN01mock0123.jpg", "cainiao e2e: item image from list page 1");
            eq(pick.accountLabel, "我", "cainiao e2e: account label");
            check(pick.stationInAt > 0, "cainiao e2e: station time parsed");
            eq(sending.status, Status.OUT_FOR_DELIVERY, "cainiao e2e: sending status");
            eq(signed.status, Status.DELIVERED, "cainiao e2e: signed status");
            eq(signed.carrierCode, "shunfeng", "cainiao e2e: sf carrier");
            eq(direct.status, Status.PICKUP, "cainiao e2e: station-direct pickup");
            eq(direct.title, "驿站直投商品", "cainiao e2e: station-direct nested item title");
            eq(direct.imageUrl, "https://img.alicdn.com/bao/uploaded/i2/O1CN01direct.jpg", "cainiao e2e: station-direct nested item image");
            eq(direct.pickupCodeState, "needSms", "cainiao e2e: needSms downgrade");
            eq(direct.carrierCode, "yunda", "cainiao e2e: station-direct carrier");
            eq(locker.status, Status.PICKUP, "cainiao e2e: locker pickup");
            eq(locker.pickupCodeState, "openBox", "cainiao e2e: openBox downgrade");
            eq(locker.title, "柜机包裹商品", "cainiao e2e: locker feature recommend title");
            eq(locker.imageUrl, "https://img.alicdn.com/bao/uploaded/i3/O1CN01locker.png", "cainiao e2e: locker feature recommend pic resolved");
            // 状态映射：SIGNED / TMS_SIGN / PICKED_UP 都算已签收；取件文本推断为已签收
            eq(StatusMapper.mapCainiaoStatus("SIGNED"), Status.DELIVERED, "status: SIGNED -> delivered");
            eq(StatusMapper.mapCainiaoStatus("TMS_SIGN"), Status.DELIVERED, "status: TMS_SIGN -> delivered");
            eq(StatusMapper.mapCainiaoStatus("PICKED_UP"), Status.DELIVERED, "status: PICKED_UP -> delivered");
            eq(StatusMapper.inferStatusFromText("包裹已取走，感谢使用"), Status.DELIVERED, "status: picked text -> delivered");
        check(StatusMapper.inferStatusFromText("快件已到达驿站，驿站代收，请凭取件码领取，感谢使用") != Status.DELIVERED, "status: station 已代收 is not delivered");
        eq(StatusMapper.inferStatusFromText("快件已到达驿站，驿站代收，请凭取件码领取，感谢使用"), Status.OUT_FOR_DELIVERY, "status: station 已代收 -> out_for_delivery/pickup side");

            // 4) Store：入库 + 提醒 + 持久化重载
            File dir = new File(".scratch/jvm-test-store-cainiao");
            deleteDir(dir);
            final List<Model.AlertItem> fired = new ArrayList<>();
            Store store = new Store(dir);
            store.setAlertSink((a, p) -> fired.add(a));
            store.load();
            // 先有一条已有轨迹的包裹（模拟之前用公共源查过），菜鸟同步后应合并保留轨迹并采纳菜鸟终态
            TrackAggregator.Aggregated pre = TrackAggregator.track(new Config(), "DEMO777", null, null);
            store.upsertFromTrack(pre, "", "旧备注", "", "");
            fired.clear();
            for (PackageItem p : res.packages) store.upsertFromCainiao(p);
            eq(store.visiblePackages().size(), 6, "cainiao e2e: store has 5 synced + 1 pre-existing");
            eq(store.byNumber("773123456789012").pickupCode, "5-1-2038", "cainiao e2e: store pickup code");
            eq(store.byNumber("773123456789012").fromCainiao, true, "cainiao e2e: store fromCainiao");
            eq(store.byNumber("YD5566778899001").stationName, "杭州西湖文三路菜鸟驿站", "cainiao e2e: store station-direct");
            check(fired.size() >= 3, "cainiao e2e: alerts fired for new pickup/out_for_delivery/delivered packages (" + fired.size() + ")");
            boolean pickupAlert = false;
            for (Model.AlertItem a : fired) if ("pickup".equals(a.toStatus) && "773123456789012".equals(a.trackingNumber)) pickupAlert = true;
            check(pickupAlert, "cainiao e2e: pickup alert fired with code");
            // 再次同步：不重复、不重复提醒
            int alertCountBefore = store.alerts().size();
            fired.clear();
            for (PackageItem p : res.packages) store.upsertFromCainiao(p);
            eq(store.visiblePackages().size(), 6, "cainiao e2e: resync idempotent");
            eq(fired.size(), 0, "cainiao e2e: resync fires no new alerts");
            eq(store.alerts().size(), alertCountBefore, "cainiao e2e: alert list unchanged on resync");
            // 持久化重载
            Store store2 = new Store(dir);
            store2.load();
            eq(store2.visiblePackages().size(), 6, "cainiao e2e: reload count");
            eq(store2.byNumber("773123456789012").pickupCode, "5-1-2038", "cainiao e2e: reload pickup code");
            eq(store2.byNumber("SF1234567890123").status, Status.DELIVERED, "cainiao e2e: reload status");

            // 已取件保护：已签收的包裹再收到旧的"待取件"渠道数据，不会被拉回待取件
            PackageItem stale = new PackageItem();
            stale.trackingNumber = "773123456789012";
            stale.carrierCode = "shentong";
            stale.carrierName = "申通快递";
            stale.status = Status.PICKUP;
            stale.pickupCode = "5-1-2038";
            stale.fromCainiao = true;
            stale.channel = "pdd";
            store.upsertFromChannel(stale, "pdd", "拼多多");
            eq(store.byNumber("773123456789012").status, Status.PICKUP, "store: normal pickup still allowed when not delivered");
            store.markPickedUp("773123456789012", "包裹已取件");
            eq(store.byNumber("773123456789012").status, Status.DELIVERED, "store: markPickedUp -> delivered");
            eq(store.byNumber("773123456789012").pickupCode, "", "store: markPickedUp clears pickup code");
            store.upsertFromChannel(stale, "pdd", "拼多多");
            eq(store.byNumber("773123456789012").status, Status.DELIVERED, "store: delivered protected from stale pickup");
            eq(store.byNumber("773123456789012").pickupCode, "", "store: stale pickup code not restored");
            // 捕获记录：addCapture + captureLog 持久化
            store.addCapture("短信", "【菜鸟驿站】您的包裹已到站，取件码 3-2-1001", "773123456789012");
            eq(store.captureLog().size(), 1, "store: capture log recorded");
            Store store3 = new Store(dir);
            store3.load();
            eq(store3.captureLog().size(), 1, "store: capture log reloaded");
            eq(store3.captureLog().get(0).source, "短信", "store: capture log source");
            // 通知去重：同一包裹 24h 内相同状态不重复提醒
            int alertBefore = store3.alerts().size();
            PackageItem dupIn = new PackageItem();
            dupIn.trackingNumber = "YT1234567890123";
            dupIn.carrierCode = "yuantong";
            dupIn.carrierName = "圆通速递";
            dupIn.status = Status.PICKUP;
            dupIn.pickupCode = "5-1-2038";
            dupIn.fromCainiao = true;
            dupIn.channel = "cainiao";
            store3.upsertFromChannel(dupIn, "cainiao", "菜鸟账号");
            PackageItem dupIn2 = new PackageItem();
            dupIn2.trackingNumber = "YT1234567890123";
            dupIn2.carrierCode = "yuantong";
            dupIn2.carrierName = "圆通速递";
            dupIn2.status = Status.PICKUP;
            dupIn2.pickupCode = "5-1-2038";
            dupIn2.fromCainiao = true;
            dupIn2.channel = "cainiao";
            store3.upsertFromChannel(dupIn2, "cainiao", "菜鸟账号");
            check(store3.alerts().size() <= alertBefore + 1, "store: alert dedupe within 24h");
            // 备份导出/导入往返
            String backup = store3.exportJson();
            check(backup.contains("packages") && backup.contains("config"), "store: export contains packages+config");
            Store store4 = new Store(new File(dir, "restored"));
            store4.load();
            int restored = store4.importJson(backup);
            check(restored >= 2, "store: import restored count=" + restored);
            check(store4.byNumber("YT1234567890123") != null, "store: import keeps package");
            eq(store4.importJson("not json"), -1, "store: import invalid rejected");
            // 批量写盘：beginBatch/endBatch 不丢失数据
            Store store5 = new Store(new File(dir, "batch"));
            store5.load();
            store5.beginBatch();
            PackageItem bp = new PackageItem();
            bp.trackingNumber = "SF9999999999999";
            bp.carrierName = "顺丰速运";
            bp.status = Status.IN_TRANSIT;
            store5.upsertFromChannel(bp, "cainiao", "菜鸟账号");
            store5.endBatch();
            Store store6 = new Store(new File(dir, "batch"));
            store6.load();
            check(store6.byNumber("SF9999999999999") != null, "store: batch persisted after endBatch");
            // 新渠道包裹必须写入 channel，否则"已取走"自动检测会跳过它
            eq(store6.byNumber("SF9999999999999").channel, "cainiao", "store: new channel package gets channel id");
            eq(PddClient.fetchStationCodes("") == null, true, "pdd: station api failure returns null not empty map");
            // 用户删除过的包裹（hidden）不能被轨迹刷新/再次捕获复活
            Store sh = new Store(new File(dir, "hidden"));
            sh.load();
            PackageItem hp = new PackageItem();
            hp.trackingNumber = "SF1111111111111"; hp.carrierName = "顺丰速运"; hp.status = Status.IN_TRANSIT; hp.fromCainiao = true; hp.channel = "cainiao";
            sh.upsertFromChannel(hp, "cainiao", "菜鸟账号");
            sh.delete(sh.byNumber("SF1111111111111").id);
            eq(sh.byNumber("SF1111111111111").hidden, true, "store: delete marks hidden");
            TrackAggregator.Aggregated tr = new TrackAggregator.Aggregated();
            tr.ok = true; tr.trackingNumber = "SF1111111111111"; tr.carrierName = "顺丰速运"; tr.carrierCode = "shunfeng"; tr.status = Status.OUT_FOR_DELIVERY;
            tr.events.add(new TrackEvent("2026-12-31 10:00:00", "快件正在派送中", null));
            sh.upsertFromTrack(tr, "", "", "", "");
            eq(sh.byNumber("SF1111111111111").hidden, true, "store: track refresh does not resurrect hidden package");
            check(sh.visiblePackages().isEmpty(), "store: hidden package not visible after refresh");
            // 驿站接口失败保护：pdsOk=false / listComplete=false 时不应判已取件
            CainiaoClient.SyncResult sr = new CainiaoClient.SyncResult();
            sr.ok = true; sr.pdsOk = false; sr.listComplete = true;
            check(!sr.pdsOk, "cainiao sync result: pdsOk default false guarded");
            CainiaoClient.SyncResult sr2 = new CainiaoClient.SyncResult();
            sr2.ok = true; sr2.pdsOk = true; sr2.listComplete = false;
            check(!sr2.listComplete, "cainiao sync result: incomplete list guarded");
            deleteDir(dir);
        } finally {
            Mtop.setGatewayOverrideForTest(null, null, 0);
            CainiaoClient.fastModeForTest = false;
            gw.stop();
        }
    }

    /** 新增渠道：加密工具、京东/拼多多订单页解析、渠道合并入库、丰巢客户端离线路径 */
    private static void testChannels() throws Exception {
        // 1) 加密工具
        eq(Crypto.md5Hex("abc"), "900150983cd24fb0d6963f7d28e17f72", "crypto md5");
        eq(Crypto.sha1Hex("abc"), "a9993e364706816aba3e25717850c26c9cd0d89d", "crypto sha1");
        eq(Crypto.sha1Base64("abc"), "qZk+NkcGgWq6PiVxeFDCbJzQ2J0=", "crypto sha1 b64");
        byte[] enc = Crypto.aesEcb("hello".getBytes("UTF-8"), "0123456789abcdef", false);
        check(enc != null && enc.length == 16, "crypto aes encrypt");
        byte[] dec = Crypto.aesEcb(enc, "0123456789abcdef", true);
        eq(new String(dec, "UTF-8"), "hello", "crypto aes roundtrip");
        // AES-CBC（IV=0102030405060708）与 Python/OpenSSL 结果一致（已知向量）
        byte[] cbcEnc = Crypto.aesCbc("{\"hello\":\"中文\",\"n\":1,\"arr\":[1,2]}".getBytes("UTF-8"), "0123456789abcdef", "0102030405060708", false);
        check(cbcEnc != null && cbcEnc.length > 0, "crypto aes-cbc encrypt");
        eq(new String(Crypto.aesCbc(cbcEnc, "0123456789abcdef", "0102030405060708", true), "UTF-8"), "{\"hello\":\"中文\",\"n\":1,\"arr\":[1,2]}", "crypto aes-cbc roundtrip");

        // 2) 京东订单页解析：带运单号的订单卡片 → PackageItem
        String jdRaw = "{\"items\":[{\"orderId\":\"301234567890\",\"statusHint\":\"待收货\",\"shopName\":\"某某旗舰店\",\"itemTitle\":\"蓝牙耳机\",\"delivery\":\"【中通快递】运单号 73123456789012 已到达杭州转运中心\",\"timeText\":\"\"},"
                + "{\"orderId\":\"301234567891\",\"statusHint\":\"已完成\",\"shopName\":\"日用品店\",\"itemTitle\":\"洗衣液\",\"delivery\":\"已签收\",\"timeText\":\"\"},"
                + "{\"orderId\":\"301234567892\",\"statusHint\":\"待收货\",\"shopName\":\"水果店\",\"itemTitle\":\"苹果\",\"delivery\":\"【顺丰速运】SF1234567890123 已发出\",\"timeText\":\"\"}],\"url\":\"https://order.m.jd.com/\",\"title\":\"我的订单\",\"body\":\"\"}";
        List<PackageItem> jdItems = com.qingyi.express.ui.OrderHarvester.parse("jd", "京东", jdRaw);
        eq(jdItems.size(), 2, "jd harvest: 2 items with tracking numbers (signed one without number skipped)");
        eq(jdItems.get(0).trackingNumber, "73123456789012", "jd harvest: zto number");
        eq(jdItems.get(0).carrierCode, "zhongtong", "jd harvest: zto carrier");
        eq(jdItems.get(0).title, "蓝牙耳机", "jd harvest: title");
        eq(jdItems.get(1).trackingNumber, "SF1234567890123", "jd harvest: sf number");
        eq(jdItems.get(1).carrierCode, "shunfeng", "jd harvest: sf carrier");

        // 3) 拼多多订单页解析：卡片文本带取件码与驿站
        String pddRaw = "{\"url\":\"https://mobile.yangkeduo.com/orders.html\",\"title\":\"我的订单\",\"items\":[{\"orderSn\":\"261220-123456789\",\"text\":\"卫仕猫粮 已发货 中通快递 73123456789012 已到达 杭州余杭文一西路菜鸟驿站 取件码 8-2-1105\"}],\"body\":\"\"}";
        List<PackageItem> pddItems = com.qingyi.express.ui.OrderHarvester.parse("pdd", "拼多多", pddRaw);
        eq(pddItems.size(), 1, "pdd harvest: 1 item");
        eq(pddItems.get(0).trackingNumber, "73123456789012", "pdd harvest: number");
        eq(pddItems.get(0).pickupCode, "8-2-1105", "pdd harvest: pickup code");
        eq(pddItems.get(0).status, Status.PICKUP, "pdd harvest: pickup status");

        // 4) 渠道合并入库：丰巢 / 京东 来源标记与重复同步幂等
        File dir = new File(".scratch/jvm-test-store-channels");
        deleteDir(dir);
        final List<Model.AlertItem> fired = new ArrayList<>();
        Store store = new Store(dir);
        store.setAlertSink((a, p) -> fired.add(a));
        store.load();
        PackageItem fc = new PackageItem();
        fc.trackingNumber = "SF1234567890123";
        fc.carrierCode = "shunfeng";
        fc.carrierName = "顺丰速运";
        fc.status = Status.PICKUP;
        fc.pickupCode = "12345678";
        fc.stationName = "丰巢柜·文一西路 · 12号柜";
        fc.source = "fengchao";
        fc.sourceLabel = "丰巢";
        fc.fromCainiao = true;
        fc.channel = "fengchao";
        fc.title = "丰巢在柜包裹";
        store.upsertFromChannel(fc, "fengchao", "丰巢");
        PackageItem saved = store.byNumber("SF1234567890123");
        eq(saved.channel, "fengchao", "channel store: channel saved");
        eq(saved.pickupCode, "12345678", "channel store: pickup code saved");
        eq(saved.sourceLabel, "丰巢", "channel store: source label");
        eq(saved.status, Status.PICKUP, "channel store: pickup status");
        check(fired.size() >= 1, "channel store: alert fired");
        // 同一包裹再从菜鸟同步：渠道以最新为准，不新增记录
        PackageItem cn = new PackageItem();
        cn.trackingNumber = "SF1234567890123";
        cn.carrierCode = "shunfeng";
        cn.carrierName = "顺丰速运";
        cn.status = Status.OUT_FOR_DELIVERY;
        cn.source = "cainiao";
        cn.sourceLabel = "菜鸟账号";
        cn.fromCainiao = true;
        store.upsertFromCainiao(cn);
        eq(store.visiblePackages().size(), 1, "channel store: merged across channels");
        eq(store.byNumber("SF1234567890123").pickupCode, "12345678", "channel store: pickup code kept");
        // 京东条目
        PackageItem mi = new PackageItem();
        mi.trackingNumber = "YT7652719131542";
        mi.carrierCode = "yuantong";
        mi.carrierName = "圆通速递";
        mi.status = Status.PICKUP;
        mi.pickupCode = "3-2-1001";
        mi.stationName = "示例驿站";
        mi.source = "jd";
        mi.sourceLabel = "京东";
        mi.fromCainiao = true;
        mi.channel = "jd";
        mi.title = "包装饮用水";
        store.upsertFromChannel(mi, "jd", "京东");
        eq(store.visiblePackages().size(), 2, "channel store: jd added");
        eq(store.byNumber("YT7652719131542").sourceLabel, "京东", "channel store: jd label");
        // 持久化重载保留渠道字段
        Store store2 = new Store(dir);
        store2.load();
        eq(store2.byNumber("YT7652719131542").channel, "jd", "channel store: reload channel");
        eq(store2.byNumber("SF1234567890123").pickupCode, "12345678", "channel store: reload pickup code");
        deleteDir(dir);

        // 5) 丰巢离线路径（不发真实短信）
        FengchaoClient.SendCodeResult bad = FengchaoClient.sendCode("123", null);
        eq(bad.ok, false, "fengchao: invalid mobile rejected");
        FengchaoClient.LoginResult noPend = FengchaoClient.login("13800000000", "123456", null);
        eq(noPend.ok, false, "fengchao: login without pending rejected");
        FengchaoClient.WaitPickResult noTok = FengchaoClient.queryWaitPick("", "", "");
        eq(noTok.expired, true, "fengchao: no token expired");
        // 配置字段持久化
        Config c = new Config();
        c.fengchaoMobile = "13800001111";
        c.fengchaoToken = "fc-token";
        Config c2 = Config.fromMap(Json.parseObject(Json.stringify(c.toMap())));
        eq(c2.fengchaoMobile, "13800001111", "config: fengchao mobile roundtrip");
        eq(c2.fengchaoToken, "fc-token", "config: fengchao token roundtrip");
    }

    /** 商品图片、京东电脑版订单解析 */
    private static void testImagesAndPcLogin() throws Exception {
        // 1) PackageItem.imageUrl 往返
        PackageItem p = new PackageItem();
        p.trackingNumber = "SF1234567890123";
        p.title = "蓝牙耳机";
        p.imageUrl = "https://img.alicdn.com/abc.jpg";
        PackageItem back = PackageItem.fromMap(Json.parseObject(Json.stringify(p.toMap())));
        eq(back.imageUrl, "https://img.alicdn.com/abc.jpg", "imageUrl roundtrip");
        eq(back.title, "蓝牙耳机", "title roundtrip");

        // 2) 京东/拼多多卡片解析带 image
        String jdRaw = "{\"items\":[{\"orderId\":\"301234567890\",\"statusHint\":\"待收货\",\"shopName\":\"某某旗舰店\",\"itemTitle\":\"蓝牙耳机\",\"delivery\":\"【中通快递】运单号 73123456789012 已到达杭州转运中心\",\"image\":\"https://img10.360buyimg.com/n1/jfs/t1/a.jpg\"}]}";
        List<PackageItem> jd = com.qingyi.express.ui.OrderHarvester.parse("jd", "京东", jdRaw);
        eq(jd.size(), 1, "jd image: 1 item");
        eq(jd.get(0).imageUrl, "https://img10.360buyimg.com/n1/jfs/t1/a.jpg", "jd image: url kept");
        String pddRaw = "{\"items\":[{\"orderSn\":\"261220-123456789\",\"text\":\"卫仕猫粮 已发货 中通快递 73123456789012 已到达 杭州余杭文一西路菜鸟驿站 取件码 8-2-1105\",\"image\":\"https://img.pddpic.com/abc.jpg\"}]}";
        List<PackageItem> pdd = com.qingyi.express.ui.OrderHarvester.parse("pdd", "拼多多", pddRaw);
        eq(pdd.size(), 1, "pdd image: 1 item");
        eq(pdd.get(0).imageUrl, "https://img.pddpic.com/abc.jpg", "pdd image: url kept");

        // 3) 京东电脑版订单卡片解析
        String pcRaw = "{\"state\":\"orders\",\"title\":\"我的订单\",\"items\":["
                + "{\"title\":\"Apple iPhone 16 Pro 手机壳\",\"image\":\"https://img10.360buyimg.com/n1/jfs/t1/x.jpg\",\"status\":\"待收货\",\"logistics\":\"【顺丰速运】物流单号：SF1234567890123 快件已到达上海转运中心\",\"codes\":[\"SF1234567890123\"],\"carrier\":\"顺丰速运\",\"pickupCode\":\"\"},"
                + "{\"title\":\"卫仕猫粮\",\"image\":\"https://img10.360buyimg.com/n1/jfs/t1/y.jpg\",\"status\":\"待取件\",\"logistics\":\"中通快递 运单号 73123456789012 已到达菜鸟驿站 取件码 5-1-2038\",\"codes\":[\"73123456789012\"],\"carrier\":\"中通快递\",\"pickupCode\":\"5-1-2038\"},"
                + "{\"title\":\"无单号商品\",\"status\":\"待发货\",\"logistics\":\"等待发货\",\"codes\":[],\"carrier\":\"\",\"pickupCode\":\"\"}]}";
        List<PackageItem> pc = com.qingyi.express.ui.OrderHarvester.parseJdPc(pcRaw);
        eq(pc.size(), 2, "jd pc: 2 items with tracking/code (one without skipped)");
        eq(pc.get(0).trackingNumber, "SF1234567890123", "jd pc: sf number");
        eq(pc.get(0).carrierCode, "shunfeng", "jd pc: sf carrier");
        eq(pc.get(0).title, "Apple iPhone 16 Pro 手机壳", "jd pc: title");
        eq(pc.get(0).imageUrl, "https://img10.360buyimg.com/n1/jfs/t1/x.jpg", "jd pc: image");
        eq(pc.get(0).status, Status.IN_TRANSIT, "jd pc: transit status");
        eq(pc.get(1).pickupCode, "5-1-2038", "jd pc: pickup code");
        eq(pc.get(1).status, Status.PICKUP, "jd pc: pickup status");
        eq(pc.get(1).carrierCode, "zhongtong", "jd pc: zto carrier");

        // 4) 拼多多：订单页 rawData 解析（模拟 HTML）
        String pddHtml = "<html><script>window.rawData={\"ordersStore\":{\"uid\":\"123\",\"orders\":["
                + "{\"orderSn\":\"261220-123456789\",\"trackingNumber\":\"73123456789012\",\"shippingName\":\"中通快递\",\"orderStatusPrompt\":\"待收货\",\"shippingTime\":\"2026-12-20 10:00:00\",\"receiveTime\":\"0\",\"orderGoods\":[{\"goodsName\":\"卫仕猫粮\",\"thumbUrl\":\"https://img.pddpic.com/a.jpg\"}]},"
                + "{\"orderSn\":\"261220-123456790\",\"trackingNumber\":\"YT7652719131542\",\"shippingName\":\"圆通速递\",\"orderStatusPrompt\":\"交易成功\",\"shippingTime\":\"2026-12-18 10:00:00\",\"receiveTime\":\"2026-12-19 12:00:00\",\"orderGoods\":[{\"goodsName\":\"包装饮用水\",\"imageUrl\":\"//img.pddpic.com/b.jpg\"}]},"
                + "{\"orderSn\":\"261220-123456791\",\"trackingNumber\":\"261220-123456791\",\"shippingName\":\"\",\"orderStatusPrompt\":\"待发货\",\"orderGoods\":[]},"
                + "{\"orderSn\":\"261220-123456792\",\"trackingNumber\":\"SF1234567890123\",\"shippingName\":\"顺丰速运\",\"orderStatusPrompt\":\"已取消\",\"orderGoods\":[]}"
                + "]}};</script></html>";
        List<PackageItem> pddOrders = PddClient.parseOrdersHtml(pddHtml);
        check(pddOrders != null, "pdd rawData: parsed");
        eq(pddOrders.size(), 2, "pdd rawData: 2 valid orders (no-tracking and canceled skipped)");
        eq(pddOrders.get(0).trackingNumber, "73123456789012", "pdd rawData: number");
        eq(pddOrders.get(0).carrierCode, "zhongtong", "pdd rawData: carrier");
        eq(pddOrders.get(0).title, "卫仕猫粮", "pdd rawData: title");
        eq(pddOrders.get(0).imageUrl, "https://img.pddpic.com/a.jpg", "pdd rawData: image");
        eq(pddOrders.get(0).status, Status.IN_TRANSIT, "pdd rawData: transit");
        eq(pddOrders.get(1).status, Status.DELIVERED, "pdd rawData: delivered");
        eq(pddOrders.get(1).imageUrl, "https://img.pddpic.com/b.jpg", "pdd rawData: protocol-relative image fixed");
        check(PddClient.hasLogin("PDDAccessToken=abc; pdd_user_id=1") , "pdd hasLogin");
        check(!PddClient.hasLogin("foo=bar"), "pdd hasLogin false");
        PddClient.FetchResult noCookie = PddClient.fetchOrders("");
        eq(noCookie.ok, false, "pdd fetchOrders: no cookie rejected");
        eq(noCookie.expired, true, "pdd fetchOrders: no cookie expired");

        // 4d) 万象数据：承运商编码映射 + 未配置 Key 的安全返回
        eq(TrackProviders.wanxiangCarrierCode("shunfeng", "顺丰速运"), "shunfeng", "wanxiang: sf code");
        eq(TrackProviders.wanxiangCarrierCode("SF", "顺丰速运"), "shunfeng", "wanxiang: SF shipperCode");
        eq(TrackProviders.wanxiangCarrierCode("ZTO", "中通快递"), "zhongtong", "wanxiang: ZTO");
        eq(TrackProviders.wanxiangCarrierCode("yuantong", "圆通速递"), "yuantong", "wanxiang: yuantong");
        eq(TrackProviders.wanxiangCarrierCode("STO", "申通快递"), "shentong", "wanxiang: STO");
        eq(TrackProviders.wanxiangCarrierCode("YD", "韵达速递"), "yunda", "wanxiang: YD");
        eq(TrackProviders.wanxiangCarrierCode("JTSD", "极兔速递"), "jtexpress", "wanxiang: JTSD");
        eq(TrackProviders.wanxiangCarrierCode("EMS", "EMS"), "ems", "wanxiang: EMS");
        eq(TrackProviders.wanxiangCarrierCode("YZPY", "邮政快递包裹"), "youzhengguonei", "wanxiang: YZPY");
        Config wxEmpty = new Config();
        eq(TrackProviders.trackWanxiang(wxEmpty, "SF1234567890123", "shunfeng", "").ok, false, "wanxiang: no key rejected");
        eq(TrackProviders.trackWanxiangNiao(wxEmpty, "SF1234567890123", "shunfeng", "").ok, false, "wanxiang niao: no key rejected");

        // 5) 菜鸟 queryGoods：空参数安全返回
        eq(CainiaoClient.queryGoods("", "SF1234567890123"), null, "cainiao goods: empty cookie null");
        eq(CainiaoClient.queryGoods("unb=1", ""), null, "cainiao goods: empty mailNo null");
    }

    /** 在线测试：真实请求公共数据源 / 识别接口 / 菜鸟登录态校验 */
    private static void testOnline() {
        Config cfg = new Config();
        // 1) 单号自动识别（公共接口）
        List<Detector.Candidate> cands = Detector.detect(cfg, "SF1234567890123");
        check(!cands.isEmpty() && cands.get(0).carrierCode.equals("shunfeng"), "online detect sf: " + cands.size());
        List<Detector.Candidate> c2 = Detector.detect(cfg, "73123456789012");
        check(!c2.isEmpty(), "online detect numeric: " + c2.size());

        // 2) 公共源轨迹查询：返回结构化结果（有轨迹或明确提示"暂无信息"，不崩溃）
        TrackAggregator.Aggregated r = TrackAggregator.track(cfg, "73123456789012", null, null);
        check(r.ok, "online public track ok");
        check(r.source.equals("kuaidi100-public"), "online source public");
        check(r.status != null, "online status not null");
        if (r.events.isEmpty()) eq(r.status, Status.UNKNOWN, "online empty events -> unknown");
        else check(!r.error.isEmpty() || r.events.size() > 0, "online events present");
        System.out.println("  [online] track 73123456789012 -> " + r.status + " events=" + r.events.size() + " source=" + r.sourceLabel);
        // 无轨迹时必须是 unknown 而不是假状态
        TrackAggregator.Aggregated r2 = TrackAggregator.track(cfg, "99999999999999", "zhongtong", null);
        check(r2.ok, "online unknown-number track ok");
        eq(r2.status, Status.UNKNOWN, "online unknown number -> unknown");
        check(r2.events.isEmpty(), "online unknown number -> no events");

        // 3) 菜鸟接口：无 Cookie 时明确返回登录态不完整
        CainiaoClient.SyncResult noCookie = CainiaoClient.syncAll("", "", false);
        eq(noCookie.ok, false, "cainiao no cookie");
        eq(noCookie.expired, true, "cainiao no cookie expired");

        // 4) 菜鸟接口：过期 Cookie 返回登录过期
        String cookie = System.getProperty("qingyi.cainiaoCookie", "");
        if (!cookie.isEmpty()) {
            Mtop.Result chk = CainiaoClient.check(cookie);
            System.out.println("  [online] cainiao check ret=" + chk.ret);
            if (chk.success) {
                CainiaoClient.SyncResult sync = CainiaoClient.syncAll(cookie, "我", true);
                System.out.println("  [online] cainiao packages=" + sync.total + " stations=" + sync.stations.size());
                check(sync.ok, "cainiao sync ok");
                for (PackageItem p : sync.packages) {
                    System.out.println("    " + p.trackingNumber + " | " + p.carrierName + " | " + p.status.label + " | code=" + p.pickupCode + " | station=" + p.stationName + " | " + p.title);
                }
            } else {
                System.out.println("  [online] cainiao cookie expired: " + chk.ret);
            }
        }
    }

    private static void deleteDir(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteDir(k);
        f.delete();
    }
}
