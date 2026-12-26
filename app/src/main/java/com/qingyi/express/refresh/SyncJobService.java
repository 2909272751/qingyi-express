package com.qingyi.express.refresh;

import android.app.job.JobParameters;
import android.app.job.JobService;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.notify.Notifier;

/**
 * JobScheduler 定时同步：Android 5.0+ 用系统 JobScheduler 调度（持久化、Doze 下自动合并唤醒，比 AlarmManager 省电）。
 * 每次执行结束后重新排下一次（一次性任务滚动），避免周期性任务在部分 ROM 上被清理。
 */
public class SyncJobService extends JobService {
    @Override
    public boolean onStartJob(final JobParameters params) {
        final QingYiApp app = QingYiApp.get();
        if (app == null) return false;
        final Config cfg = app.store.getConfig();
        if (!cfg.autoRefreshEnabled) return false;
        // 省电：低电量且未充电时跳过本次
        try {
            android.os.BatteryManager bm = (android.os.BatteryManager) getSystemService(BATTERY_SERVICE);
            if (bm != null && !bm.isCharging() && bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) <= 15) {
                AlarmScheduler.schedule(SyncJobService.this);
                return false;
            }
        } catch (Throwable ignored) {
        }
        if (cfg.notifyEnabled) Notifier.syncProgress(this, "正在同步…", true);
        app.net.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    app.syncAll(null);
                } finally {
                    Notifier.cancelSync(SyncJobService.this);
                    jobFinished(params, false);
                    AlarmScheduler.reschedule(SyncJobService.this); // 本次任务已结束，强制排下一次
                }
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
