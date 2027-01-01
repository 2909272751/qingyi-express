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
        // 只在前台工作：打开软件（回到前台）时立即刷新一次；切到后台后不再发起任何请求
        final QingYiApp app = QingYiApp.get();
        app.setForeground(true);
        com.qingyi.express.core.Model.Config cfg = app.store.getConfig();
        boolean anyChannel = !cfg.cainiaoCookie.isEmpty() || !cfg.fengchaoToken.isEmpty()
                || !cfg.pddCookie.isEmpty();
        // 距上次同步超过 1 分钟才重新拉（避免从详情页返回首页等短暂切换就重复请求）
        long staleMs = 60 * 1000L;
        boolean willSync = cfg.syncOnOpen && anyChannel && !app.isSyncing()
                && (app.lastSyncAt() == 0 || System.currentTimeMillis() - app.lastSyncAt() > staleMs);
        if (willSync) {
            // 先启动打开同步（置 openingSync，首页首帧直接显示"正在同步"占位，不闪旧列表）
            // 打开软件触发的同步：等所有渠道都完成后一次性刷新界面，避免"先旧后新"的跳动
            app.syncAllOnOpen(null);
        }
        if ("home".equals(page) || "settings".equals(page)) refreshCurrent();
    }

    @Override
    protected void onPause() {
        super.onPause();
        QingYiApp.get().setForeground(false);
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
        // 关闭即销毁登录页：下次再点登录会重新加载，拿到新的二维码（旧二维码几分钟就过期）
        if (loginPage != null) {
            loginPage.destroy();
            loginPage = null;
        }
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


    private static final int REQ_EXPORT = 3101;
    private static final int REQ_IMPORT = 3102;

    @Override
    public void exportBackup() {
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "qingyi-backup-" + com.qingyi.express.core.Store.nowIso().substring(0, 10) + ".json");
            startActivityForResult(i, REQ_EXPORT);
        } catch (Throwable t) {
            android.widget.Toast.makeText(this, "无法打开文件选择器", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void importBackup() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        } catch (Throwable t) {
            android.widget.Toast.makeText(this, "无法打开文件选择器", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) {
            try {
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                if (os != null) {
                    os.write(QingYiApp.get().store.exportJson().getBytes("UTF-8"));
                    os.close();
                }
                android.widget.Toast.makeText(this, "备份已导出", android.widget.Toast.LENGTH_SHORT).show();
            } catch (Throwable t) {
                android.widget.Toast.makeText(this, "导出失败：" + t.getMessage(), android.widget.Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_IMPORT) {
            try {
                java.io.InputStream is = getContentResolver().openInputStream(uri);
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                is.close();
                String text = new String(bos.toByteArray(), "UTF-8");
                int count = QingYiApp.get().store.importJson(text);
                if (count < 0) {
                    android.widget.Toast.makeText(this, "不是有效的备份文件", android.widget.Toast.LENGTH_LONG).show();
                } else {
                    QingYiApp.get().notifyDataChanged();
                    android.widget.Toast.makeText(this, "已恢复 " + count + " 件包裹", android.widget.Toast.LENGTH_SHORT).show();
                    if (settingsPage != null) settingsPage.refresh();
                }
            } catch (Throwable t) {
                android.widget.Toast.makeText(this, "导入失败：" + t.getMessage(), android.widget.Toast.LENGTH_LONG).show();
            }
        }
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
