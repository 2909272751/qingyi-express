package com.qingyi.express;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;

import com.qingyi.express.ui.AlertsPage;
import com.qingyi.express.ui.ChannelsPage;
import com.qingyi.express.ui.DetailPage;
import com.qingyi.express.ui.HomePage;
import com.qingyi.express.ui.LoginPage;
import com.qingyi.express.ui.SettingsPage;
import com.qingyi.express.ui.Ui;

/** 单 Activity：首页 / 详情 / 提醒 / 设置 / 登录 五个页面，简单视图栈管理。 */
public class MainActivity extends Activity implements HomePage.Host, DetailPage.Host, AlertsPage.Host, SettingsPage.Host, LoginPage.Host, ChannelsPage.Host {
    private static final int REQ_SMS = 2001;
    private static final int REQ_NOTIFY = 2002;

    private FrameLayout container;
    private HomePage homePage;
    private DetailPage detailPage;
    private AlertsPage alertsPage;
    private SettingsPage settingsPage;
    private LoginPage loginPage;
    private ChannelsPage channelsPage;
    private String page = "home";
    private final Runnable dataListener = new Runnable() {
        @Override
        public void run() {
            refreshCurrent();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 恢复主题
        Ui.dark = getSharedPreferences("qingyi", MODE_PRIVATE).getBoolean("dark", false);
        applySystemBars();
        container = new FrameLayout(this);
        container.setBackgroundColor(Ui.bg());
        // 适配手势导航条/系统栏：给容器加上下内边距
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(container, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(View v, androidx.core.view.WindowInsetsCompat insets) {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                v.setPadding(0, bars.top, 0, bars.bottom);
                return insets;
            }
        });
        setContentView(container);
        homePage = new HomePage(this, this);
        show("home");
        QingYiApp.get().addListener(dataListener);
        // 首次启动主动申请通知与短信权限（自动识别功能所需）
        android.content.SharedPreferences sp = getSharedPreferences("qingyi", MODE_PRIVATE);
        if (!sp.getBoolean("perm_asked", false)) {
            sp.edit().putBoolean("perm_asked", true).apply();
            requestNotificationPermission(this);
            requestSmsPermission(this);
        }
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        // 仅 debug 构建存在 DebugGatewayHook（测试钩子）；release 包中反射失败直接忽略
        try {
            Class.forName("com.qingyi.express.DebugGatewayHook").getMethod("applyIntent", Intent.class).invoke(null, intent);
        } catch (Throwable ignored) {
        }
        String pkgId = intent.getStringExtra("packageId");
        if (pkgId != null && !pkgId.isEmpty()) {
            openDetail(pkgId);
            intent.removeExtra("packageId");
            return;
        }
        if (Intent.ACTION_SEND.equals(intent.getAction()) && "text/plain".equals(intent.getType())) {
            CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (text != null && text.length() > 0) {
                String s = text.toString();
                if (com.qingyi.express.core.TextParser.looksLikeLogistics(s) || com.qingyi.express.core.StatusMapper.isValidTrackingNumber(com.qingyi.express.core.StatusMapper.cleanTrackingNumber(s))) {
                    QingYiApp.get().captureFromTextAsync(s, "分享", "分享");
                    android.widget.Toast.makeText(this, "已从分享内容识别快递信息", android.widget.Toast.LENGTH_SHORT).show();
                }
            }
            intent.setAction(null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if ("home".equals(page) || "settings".equals(page)) refreshCurrent();
        // 打开软件（回到前台）时自动同步：距上次同步超过 5 分钟且有已登录渠道，后台静默同步
        final QingYiApp app = QingYiApp.get();
        com.qingyi.express.core.Model.Config cfg = app.store.getConfig();
        boolean anyChannel = !cfg.cainiaoCookie.isEmpty() || !cfg.fengchaoToken.isEmpty()
                || !cfg.xiaomiServiceToken.isEmpty() || !cfg.pddCookie.isEmpty();
        long staleMs = 5 * 60 * 1000L;
        if (anyChannel && !app.isSyncing() && (app.lastSyncAt() == 0 || System.currentTimeMillis() - app.lastSyncAt() > staleMs)) {
            app.syncAll(null);
        }
    }

    @Override
    protected void onDestroy() {
        QingYiApp.get().removeListener(dataListener);
        if (loginPage != null) loginPage.destroy();
        super.onDestroy();
    }

    private void applySystemBars() {
        Window w = getWindow();
        w.setStatusBarColor(Ui.bg());
        w.setNavigationBarColor(Ui.bg());
        View decor = w.getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (Ui.dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (Ui.dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            else flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    private void show(String target) {
        page = target;
        container.removeAllViews();
        View v;
        if ("detail".equals(target)) {
            if (detailPage == null) detailPage = new DetailPage(this, this);
            v = detailPage.getView();
        } else if ("alerts".equals(target)) {
            if (alertsPage == null) alertsPage = new AlertsPage(this, this);
            alertsPage.refresh();
            v = alertsPage.getView();
        } else if ("settings".equals(target)) {
            if (settingsPage == null) settingsPage = new SettingsPage(this, this);
            settingsPage.refresh();
            v = settingsPage.getView();
        } else if ("login".equals(target)) {
            if (loginPage == null) loginPage = new LoginPage(this, this);
            loginPage.onShow();
            v = loginPage.getView();
        } else if ("channels".equals(target)) {
            if (channelsPage == null) channelsPage = new ChannelsPage(this, this);
            channelsPage.refresh();
            v = channelsPage.getView();
        } else {
            homePage.refresh();
            v = homePage.getView();
        }
        container.addView(v, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void refreshCurrent() {
        if ("home".equals(page)) homePage.refresh();
        else if ("detail".equals(page) && detailPage != null) detailPage.refresh();
        else if ("alerts".equals(page) && alertsPage != null) alertsPage.refresh();
    }

    // ---------- 导航 ----------

    @Override
    public void openDetail(String packageId) {
        if (detailPage == null) detailPage = new DetailPage(this, this);
        detailPage.bind(packageId);
        page = "detail";
        container.removeAllViews();
        container.addView(detailPage.getView(), new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override
    public void closeDetail() {
        show("home");
    }

    @Override
    public void openAlerts() {
        show("alerts");
    }

    @Override
    public void closeAlerts() {
        show("home");
    }

    @Override
    public void openSettings() {
        show("settings");
    }

    @Override
    public void closeSettings() {
        show("home");
    }

    @Override
    public void showLoginSheet() {
        show("login");
    }

    @Override
    public void openLogin() {
        show("login");
    }

    @Override
    public void openChannels() {
        show("channels");
    }

    @Override
    public void closeChannels() {
        show("home");
    }

    @Override
    public void closeLogin(boolean synced) {
        show("home");
    }

    @Override
    public void refreshHome() {
        if (homePage != null) homePage.refresh();
    }

    @Override
    public void openTaobaoLogin() {
        show("login");
    }

    @Override
    public void pasteText() {
        show("home");
        homePage.pasteAndIdentify();
    }

    @Override
    public void toggleTheme() {
        Ui.dark = !Ui.dark;
        getSharedPreferences("qingyi", MODE_PRIVATE).edit().putBoolean("dark", Ui.dark).apply();
        applySystemBars();
        container.setBackgroundColor(Ui.bg());
        // 重新创建页面以应用新主题
        detailPage = null;
        alertsPage = null;
        settingsPage = null;
        if (loginPage != null) {
            loginPage.destroy();
            loginPage = null;
        }
        if (channelsPage != null) {
            channelsPage.destroy();
            channelsPage = null;
        }
        homePage = new HomePage(this, this);
        show("settings");
    }

    @Override
    public void onBackPressed() {
        if (!"home".equals(page)) {
            if ("detail".equals(page)) closeDetail();
            else if ("channels".equals(page)) closeChannels();
            else if ("alerts".equals(page)) closeAlerts();
            else if ("settings".equals(page)) closeSettings();
            else if ("login".equals(page)) closeLogin(false);
            else show("home");
            return;
        }
        super.onBackPressed();
    }

    // ---------- 系统权限/设置跳转 ----------

    public static boolean isNotificationListenerEnabled(Activity a) {
        try {
            String enabled = Settings.Secure.getString(a.getContentResolver(), "enabled_notification_listeners");
            if (enabled == null) return false;
            return enabled.contains(a.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static void openNotificationAccess(Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Throwable t) {
            try {
                a.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    public static void openAppSettings(Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    public static boolean hasSmsPermission(Activity a) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return a.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
                && a.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    public static void requestSmsPermission(Activity a) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!hasSmsPermission(a)) {
                a.requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS}, REQ_SMS);
            }
        }
    }

    public static void requestNotificationPermission(Activity a) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SMS || requestCode == REQ_NOTIFY) {
            if (settingsPage != null && "settings".equals(page)) settingsPage.refresh();
        }
    }
}
