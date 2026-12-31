package com.qingyi.express.capture;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.core.Model.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 通知监听：自动从淘宝、京东、拼多多、抖音、菜鸟、丰巢、快递公司等 App 的通知中
 * 提取物流单号与取件码，直接入库（无需用户输入单号）。
 * 使用通知文本指纹去重，避免同一通知重复处理。
 */
public class LogisticsNotificationListener extends NotificationListenerService {

    /** 购物/物流/驿站类 App 包名 → 展示名 */
    private static final String[][] APPS = {
            {"com.taobao.taobao", "淘宝"},
            {"com.tmall.wireless", "天猫"},
            {"com.taobao.idlefish", "闲鱼"},
            {"com.taobao.litetao", "淘特"},
            {"com.alibaba.wireless", "1688"},
            {"com.jingdong.app.mall", "京东"},
            {"com.jingdong.app.jdmall", "京东"},
            {"com.xunmeng.pinduoduo", "拼多多"},
            {"com.ss.android.ugc.aweme", "抖音"},
            {"com.ss.android.ugc.aweme.lite", "抖音极速版"},
            {"com.smile.gifmaker", "快手"},
            {"com.taobao.cainiao", "菜鸟"},
            {"com.cainiao.guoguo", "菜鸟"},
            {"com.cainiao.wireless", "菜鸟"},
            {"com.suning.mobile.ebuy", "苏宁易购"},
            {"com.achievo.vipshop", "唯品会"},
            {"com.xingin.xhs", "小红书"},
            {"com.taobao.taobao.lite", "淘宝"},
            {"com.eg.android.AlipayGphone", "支付宝"},
            {"com.tencent.mm", "微信"},
            {"com.sf.activity", "顺丰速运"},
            {"com.sfexpress.kuaidi", "顺丰速运"},
            {"com.zto.ztoexpress", "中通快递"},
            {"com.yto.activity", "圆通速递"},
            {"com.sto.stoapp", "申通快递"},
            {"com.yunda.activity", "韵达快递"},
            {"com.jtexpress.app", "极兔速递"},
            {"com.fengchao.fcbox", "丰巢"},
            {"com.dangdang.buy2", "当当"},
            {"com.taobao.caipiao.agentmock", "淘宝"},
    };

    /** 明确非购物类来源：不处理（短信由 SmsReceiver 处理） */
    private static final Set<String> SMS_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.mms", "com.google.android.apps.messaging", "com.samsung.android.messaging",
            "com.android.messaging", "com.miui.smsextra", "com.android.phone"));

    private static final List<String> recentFingerprints = new ArrayList<>();
    private static final int MAX_FP = 80;

    private static String appNameOf(String pkg) {
        for (String[] a : APPS) if (a[0].equals(pkg)) return a[1];
        return null;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            handle(sbn);
        } catch (Throwable ignored) {
        }
    }

    private void handle(StatusBarNotification sbn) {
        if (sbn == null) return;
        String pkg = sbn.getPackageName();
        if (pkg == null) return;
        if (pkg.equals(getPackageName())) return;
        if (SMS_PACKAGES.contains(pkg)) return;
        QingYiApp app = QingYiApp.get();
        if (app == null) return;
        Config cfg = app.store.getConfig();
        if (!cfg.captureNotifications) return;
        Notification n = sbn.getNotification();
        if (n == null) return;
        Bundle extras = n.extras;
        if (extras == null) return;

        StringBuilder sb = new StringBuilder();
        CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (title != null) sb.append(title).append('\n');
        if (text != null) sb.append(text).append('\n');
        if (big != null && (text == null || !big.toString().contentEquals(text))) sb.append(big).append('\n');
        if (lines != null) for (CharSequence l : lines) if (l != null) sb.append(l).append('\n');
        String raw = sb.toString().trim();
        if (raw.length() < 4) return;

        String appName = appNameOf(pkg);
        // 非已知 App：只处理文本里明确含"快递/包裹/取件/驿站/签收"等强物流关键词的通知
        if (appName == null) {
            if (!(raw.contains("取件码") || raw.contains("快递") || raw.contains("包裹") || raw.contains("驿站") || raw.contains("签收") || raw.contains("已发货") || raw.contains("派送"))) return;
            appName = "通知";
        }
        // 指纹去重：同一内容短时间只处理一次
        String fp = pkg + "|" + raw.hashCode() + "|" + (raw.length() > 60 ? raw.substring(0, 60).hashCode() : 0);
        synchronized (recentFingerprints) {
            if (recentFingerprints.contains(fp)) return;
            recentFingerprints.add(fp);
            if (recentFingerprints.size() > MAX_FP) recentFingerprints.remove(0);
        }
        app.captureFromTextAsync(raw, "通知·" + appName, appName);
    }
}
