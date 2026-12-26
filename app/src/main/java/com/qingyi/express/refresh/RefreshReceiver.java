package com.qingyi.express.refresh;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.notify.Notifier;

/** 定时刷新广播：菜鸟同步 + 在途包裹刷新，完成后重新排下一次。 */
public class RefreshReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final Context ctx = context.getApplicationContext();
        final QingYiApp app = QingYiApp.get();
        if (app == null) return;
        final Config cfg = app.store.getConfig();
        if (!cfg.autoRefreshEnabled) return;
        // 省电：电量很低且未充电时跳过本次后台同步
        try {
            android.os.BatteryManager bm = (android.os.BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null && !bm.isCharging() && bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) <= 15) {
                AlarmScheduler.schedule(ctx);
                return;
            }
        } catch (Throwable ignored) {
        }
        // 让广播接收尽快返回；同步放到后台线程
        app.net.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (cfg.notifyEnabled) Notifier.syncProgress(ctx, "正在同步菜鸟账号与在途包裹…", true);
                    app.syncAll(null);
                } finally {
                    Notifier.cancelSync(ctx);
                    AlarmScheduler.schedule(ctx);
                }
            }
        });
    }
}
