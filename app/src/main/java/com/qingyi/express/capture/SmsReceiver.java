package com.qingyi.express.capture;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.telephony.SmsMessage;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.core.Model.Config;

/**
 * 短信接收：自动从快递短信中提取单号/取件码并入库。
 * 收到短信时在后台线程写入本地库，不阻塞系统广播。
 */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !"android.provider.Telephony.SMS_RECEIVED".equals(intent.getAction())) return;
        QingYiApp app = QingYiApp.get();
        if (app == null) return;
        Config cfg = app.store.getConfig();
        if (!cfg.captureSms) return;
        Bundle bundle = intent.getExtras();
        if (bundle == null) return;
        Object[] pdus = (Object[]) bundle.get("pdus");
        if (pdus == null || pdus.length == 0) return;
        String format = bundle.getString("format");
        StringBuilder sb = new StringBuilder();
        for (Object pdu : pdus) {
            try {
                SmsMessage msg = SmsMessage.createFromPdu((byte[]) pdu, format);
                if (msg != null && msg.getMessageBody() != null) sb.append(msg.getMessageBody());
            } catch (Throwable ignored) {
            }
        }
        String body = sb.toString();
        if (body.length() < 6) return;
        app.captureFromTextAsync(body, "短信", "短信");
    }
}
