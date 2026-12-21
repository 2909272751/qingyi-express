package com.qingyi.express;

import android.content.Intent;

import com.qingyi.express.core.Mtop;

/**
 * 仅存在于 debug 构建的测试钩子：
 * 通过 adb 启动参数指定模拟 mtop 网关与测试 Cookie，用于在模拟器上验证"菜鸟同步"的完整 UI 链路。
 * 例：adb shell am start -n com.qingyi.express/.MainActivity \
 *       --es debug_gateway "http://10.0.2.2:8799" --es debug_cookie "unb=2200000001; cookie2=mockcookie2"
 * 正式 release 包不包含本类，也不会调用。
 */
public final class DebugGatewayHook {
    private DebugGatewayHook() {
    }

    public static void applyIntent(Intent intent) {
        if (intent == null) return;
        String gw = intent.getStringExtra("debug_gateway");
        if (gw != null && !gw.isEmpty()) {
            try {
                java.net.URI u = java.net.URI.create(gw);
                int port = u.getPort() > 0 ? u.getPort() : 80;
                Mtop.setGatewayOverrideForTest(u.getScheme(), u.getHost(), port);
            } catch (Exception ignored) {
            }
        } else {
            Mtop.setGatewayOverrideForTest(null, null, 0);
        }
        // 注意：adb am start --es 会把值里的分号/空格截断，这里用逗号分隔的 "unb,cookie2" 形式传入
        String cookieParts = intent.getStringExtra("debug_cookie_parts");
        String cookie = intent.getStringExtra("debug_cookie");
        if (cookieParts != null && !cookieParts.isEmpty()) {
            String[] parts = cookieParts.split(",");
            if (parts.length >= 2) cookie = "unb=" + parts[0] + "; cookie2=" + parts[1];
        }
        if (cookie != null && !cookie.isEmpty() && QingYiApp.get() != null) {
            com.qingyi.express.core.Model.Config cfg = QingYiApp.get().store.getConfig();
            cfg.cainiaoCookie = cookie;
            cfg.cainiaoAccount = "测试账号";
            cfg.cainiaoEnabled = true;
            QingYiApp.get().store.saveConfig(cfg);
        }
    }
}
