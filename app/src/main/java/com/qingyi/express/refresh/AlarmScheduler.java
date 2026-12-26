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

    private static final int JOB_ID = 4202;

    /**
     * 定时同步调度：只用 JobScheduler（Android 5.0+ 均支持；持久化、Doze 下自动合并唤醒，比 AlarmManager 省电）。
     * 旧版本同时排了 AlarmManager + JobScheduler，会导致同一个周期触发两次同步，已移除 AlarmManager。
     * 若任务已在队列中则不重复排（避免每次打开 App/保存配置都把计时重置）。
     */
    public static void schedule(Context ctx) {
        QingYiApp app = QingYiApp.get();
        if (app == null) return;
        Config cfg = app.store.getConfig();
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(pendingIntent(ctx));
        } catch (Throwable ignored) {
        }
        if (!cfg.autoRefreshEnabled) {
            cancelJob(ctx);
            return;
        }
        long intervalMs = Math.max(10, cfg.autoRefreshMinutes) * 60_000L;
        // 省电：低电量且未充电时降频（间隔 ×3）
        try {
            android.os.BatteryManager bm = (android.os.BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            int pct = bm == null ? 100 : bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            boolean charging = bm != null && bm.isCharging();
            if (!charging && pct <= 25) intervalMs = intervalMs * 3;
        } catch (Throwable ignored) {
        }
        scheduleJob(ctx, intervalMs, false);
    }

    /** 立即重排（同步完成后调用，用于周期滚动） */
    public static void rescheduleAfterRun(Context ctx) {
        schedule(ctx);
    }

    private static void cancelJob(Context ctx) {
        try {
            android.app.job.JobScheduler js = (android.app.job.JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID);
        } catch (Throwable ignored) {
        }
    }

    private static void scheduleJob(Context ctx, long intervalMs, boolean force) {
        try {
            android.app.job.JobScheduler js = (android.app.job.JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            if (!force && js.getPendingJob(JOB_ID) != null) return; // 已有待执行任务，不重置计时
            js.cancel(JOB_ID);
            android.app.job.JobInfo info = new android.app.job.JobInfo.Builder(JOB_ID, new android.content.ComponentName(ctx, SyncJobService.class))
                    .setMinimumLatency(intervalMs)
                    .setOverrideDeadline(intervalMs + 5 * 60_000L)
                    .setPersisted(true)
                    .build();
            js.schedule(info);
        } catch (Throwable ignored) {
        }
    }

    /** 配置变更（间隔/开关）时强制重排 */
    public static void reschedule(Context ctx) {
        cancelJob(ctx);
        schedule(ctx);
    }
}
