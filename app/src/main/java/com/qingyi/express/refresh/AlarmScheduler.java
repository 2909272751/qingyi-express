package com.qingyi.express.refresh;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.core.Model.Config;

/** 定时刷新调度：AlarmManager + BroadcastReceiver，进程被杀后也能由系统唤醒。 */
public final class AlarmScheduler {
    private AlarmScheduler() {
    }

    private static final int REQ_CODE = 4201;

    public static PendingIntent pendingIntent(Context ctx) {
        Intent i = new Intent(ctx, RefreshReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, REQ_CODE, i, flags);
    }

    public static void schedule(Context ctx) {
        QingYiApp app = QingYiApp.get();
        if (app == null) return;
        Config cfg = app.store.getConfig();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = pendingIntent(ctx);
        am.cancel(pi);
        if (!cfg.autoRefreshEnabled) return;
        long intervalMs = Math.max(10, cfg.autoRefreshMinutes) * 60_000L;
        // 省电：低电量且未充电时降频（间隔 ×3）
        try {
            android.os.BatteryManager bm = (android.os.BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            int pct = bm == null ? 100 : bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            boolean charging = bm != null && bm.isCharging();
            if (!charging && pct <= 25) intervalMs = intervalMs * 3;
        } catch (Throwable ignored) {
        }
        long triggerAt = System.currentTimeMillis() + intervalMs;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else {
                am.setInexactRepeating(AlarmManager.RTC_WAKEUP, triggerAt, intervalMs, pi);
            }
        } catch (SecurityException ignored) {
        }
        scheduleJob(ctx, intervalMs);
    }

    private static void scheduleJob(Context ctx, long intervalMs) {
        try {
            android.app.job.JobScheduler js = (android.app.job.JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            js.cancel(4202);
            android.app.job.JobInfo info = new android.app.job.JobInfo.Builder(4202, new android.content.ComponentName(ctx, SyncJobService.class))
                    .setMinimumLatency(intervalMs)
                    .setOverrideDeadline(intervalMs + 5 * 60_000L)
                    .setPersisted(true)
                    .build();
            js.schedule(info);
        } catch (Throwable ignored) {
        }
    }
}
