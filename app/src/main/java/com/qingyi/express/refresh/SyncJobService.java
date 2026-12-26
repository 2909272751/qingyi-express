package com.qingyi.express.refresh;

import android.app.job.JobParameters;
import android.app.job.JobService;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.notify.Notifier;

/**
 * JobScheduler 定时同步：Android 5.0+ 用系统 JobScheduler 调度（比 AlarmManager 更省电、被系统杀掉也能拉起）。
 * 与 AlarmManager 并行保留：JobScheduler 提供更可靠的周期触发，AlarmManager 作为兼容兜底。
 */
public class SyncJobService extends JobService {
    @Override
    public boolean onStartJob(final JobParameters params) {
        final QingYiApp app = QingYiApp.get();
        if (app == null) return false;
        final Config cfg = app.store.getConfig();
        if (!cfg.autoRefreshEnabled) return false;
        // 省电：低电量且未充电时跳过
        try {
            android.os.BatteryManager bm = (android.os.BatteryManager) getSystemService(BATTERY_SERVICE);
            if (bm != null && !bm.isCharging() && bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) <= 15) {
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
