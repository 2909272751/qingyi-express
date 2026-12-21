package com.qingyi.express.notify;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import com.qingyi.express.MainActivity;
import com.qingyi.express.QingYiApp;
import com.qingyi.express.R;
import com.qingyi.express.core.Model.AlertItem;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;

/** 系统通知：状态变化提醒、到站取件提醒（含取件码）、同步进度。 */
public final class Notifier {
    private Notifier() {
    }

    public static final int ID_SYNC = 100;
    private static int seq = 1000;

    private static PendingIntent openApp(Context ctx, String packageId) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (packageId != null && !packageId.isEmpty()) i.putExtra("packageId", packageId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(ctx, (int) (System.nanoTime() & 0x7fffffff), i, flags);
    }

    public static void alert(Context ctx, AlertItem a, PackageItem p) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean pickup = Status.PICKUP.key.equals(a.toStatus);
        String channel = pickup ? QingYiApp.CHANNEL_PICKUP : QingYiApp.CHANNEL_ALERTS;

        String title;
        if (pickup) {
            title = "待取件" + (p.pickupCode.isEmpty() ? "" : " · 取件码 " + p.pickupCode);
        } else {
            title = a.toLabel + " · " + a.carrierName;
        }
        StringBuilder body = new StringBuilder();
        if (pickup && !p.stationName.isEmpty()) body.append(p.stationName).append("　");
        if (pickup && !p.stationPhone.isEmpty()) body.append(p.stationPhone).append("　");
        body.append(a.context == null || a.context.isEmpty() ? a.trackingNumber : a.context);
        if (pickup && !p.pickupCode.isEmpty()) {
            // 取件码放最前，方便一眼看到
            body.setLength(0);
            if (!p.stationName.isEmpty()) body.append(p.stationName).append(" · ");
            body.append(a.context == null ? "" : a.context);
        }
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_package)
                .setContentTitle(title)
                .setContentText(body.toString())
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body.toString()))
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx, p.id))
                .setPriority(pickup ? NotificationCompat.PRIORITY_HIGH : NotificationCompat.PRIORITY_DEFAULT)
                .setDefaults(NotificationCompat.DEFAULT_ALL);
        if (!p.title.isEmpty()) b.setSubText(p.title);
        int id = nextId();
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {
            // 未授予通知权限
        }
    }

    /** 自动捕获到新包裹/取件码时的轻量提示 */
    public static void captured(Context ctx, PackageItem p, String sourceLabel) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean pickup = p.status == Status.PICKUP;
        String channel = pickup ? QingYiApp.CHANNEL_PICKUP : QingYiApp.CHANNEL_ALERTS;
        String title = pickup ? ("待取件" + (p.pickupCode.isEmpty() ? "" : " · 取件码 " + p.pickupCode)) : ("已自动识别 · " + p.carrierName);
        StringBuilder body = new StringBuilder();
        if (!p.stationName.isEmpty()) body.append(p.stationName).append(" · ");
        if (p.latestEvent() != null && !p.latestEvent().context.isEmpty()) body.append(p.latestEvent().context);
        else body.append(p.trackingNumber);
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_package)
                .setContentTitle(title)
                .setContentText(body.toString())
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body.toString()))
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx, p.id))
                .setSubText("来自" + sourceLabel)
                .setPriority(pickup ? NotificationCompat.PRIORITY_HIGH : NotificationCompat.PRIORITY_DEFAULT)
                .setDefaults(NotificationCompat.DEFAULT_ALL);
        try {
            nm.notify(nextId(), b.build());
        } catch (SecurityException ignored) {
        }
    }

    public static void syncProgress(Context ctx, String text, boolean ongoing) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, QingYiApp.CHANNEL_SYNC)
                .setSmallIcon(R.drawable.ic_refresh)
                .setContentTitle("轻驿正在同步")
                .setContentText(text)
                .setOngoing(ongoing)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(openApp(ctx, null));
        try {
            nm.notify(ID_SYNC, b.build());
        } catch (SecurityException ignored) {
        }
    }

    public static void cancelSync(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.cancel(ID_SYNC);
    }

    private static synchronized int nextId() {
        seq++;
        if (seq > 9000) seq = 1000;
        return seq;
    }
}
