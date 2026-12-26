package com.qingyi.express.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.R;
import com.qingyi.express.core.CainiaoClient;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Mtop;

/**
 * 菜鸟/淘宝登录页：应用内嵌官方淘宝登录页（全屏 WebView），
 * 支持扫码登录、账号密码登录、短信验证码与滑块验证（都在页面内完成）；
 * 登录成功后自动检测到登录态（Cookie 含 unb），自动导出完整 Cookie 并同步名下全部包裹与取件码。
 */
public class LoginPage {
    public interface Host {
        void closeLogin(boolean synced);
    }

    private static final String LOGIN_URL = "https://login.taobao.com/member/login.jhtml?redirectURL=" + Uri.encode("https://www.taobao.com/");
    /** 读取 Cookie 的站点（淘宝登录态分散在多个域名下） */
    private static final String[] COOKIE_URLS = {
            "https://www.taobao.com",
            "https://login.taobao.com",
            "https://i.taobao.com",
            "https://m.taobao.com",
            "https://h5api.m.taobao.com",
            "https://acs.m.taobao.com",
            "https://passport.taobao.com",
            "https://page.cainiao.com",
            "https://www.tmall.com",
            "https://cart.taobao.com",
            "https://cnlogin.cainiao.com",
            "https://www.cainiao.com",
            "https://m.cainiao.com",
    };

    private final Activity activity;
    private final Host host;
    private final LinearLayout root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView webView;
    private EditText accountName;
    private TextView status;
    private TextView doneBtn;
    private TextView hintView;
    private boolean busy;
    private boolean shown;
    private boolean syncedOnce;
    private boolean destroyed;
    private String lastUrl = "";
    private int pollTicks;

    /** 每 1.5 秒检查一次登录态 */
    private final Runnable loginWatcher = new Runnable() {
        @Override
        public void run() {
            if (destroyed || busy || syncedOnce) return;
            pollTicks++;
            String url = webView == null ? "" : webView.getUrl();
            if (url == null) url = "";
            lastUrl = url;
            Mtop.CookieJar jar = readCookies();
            boolean hasUnb = jar.has("unb");
            boolean onLoginPage = url.contains("login.taobao.com") || url.contains("passport.taobao.com") || url.contains("identity_verify") || url.contains("login_unusual") || url.contains("havanaone/login") || url.contains("cnlogin.cainiao.com");
            if (hasUnb && !onLoginPage) {
                // 登录成功：自动校验并同步
                updateHint("已检测到登录成功，正在校验并同步包裹…", Ui.jade());
                tryExtract(true);
                return;
            }
            // 更新底部提示，让用户知道当前状态
            if (url.contains("identity_verify") || url.contains("passport.taobao.com")) {
                updateHint("请按页面提示完成身份验证（短信验证码 / 滑块验证）", Ui.seal());
            } else if (url.contains("login_unusual")) {
                updateHint("页面提示登录环境异常：请按页面提示完成验证，或点「我已完成登录」重试", Ui.seal());
            } else if (hasUnb && onLoginPage) {
                updateHint("已检测到登录凭证，等待页面跳转…", Ui.jade());
            } else if (pollTicks % 4 == 0) {
                updateHint("请在页面内完成登录：手机号 + 短信验证码 / 扫码 / 账号密码均可（也可点页面上的「短信登录」）", Ui.ink3());
            }
            handler.postDelayed(this, 1500);
        }
    };

    public LoginPage(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        root = Ui.column(activity);
        root.setBackgroundColor(Ui.bg());
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶栏：返回 + 标题 + 账号备注
        LinearLayout top = Ui.row(activity);
        top.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 6));
        LinearLayout back = Ui.row(activity);
        back.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8));
        back.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        back.addView(Icons.view(activity, R.drawable.ic_back, Ui.ink(), 21));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.closeLogin(false);
            }
        });
        top.addView(back);
        TextView title = Ui.text(activity, "登录菜鸟 / 淘宝账号", 15, Ui.ink(), true);
        title.setPadding(Ui.dpi(activity, 4), 0, 0, 0);
        top.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        accountName = new EditText(activity);
        accountName.setHint("备注：我/家人");
        accountName.setHintTextColor(Ui.ink3());
        accountName.setTextColor(Ui.ink());
        accountName.setTextSize(12);
        accountName.setSingleLine(true);
        accountName.setText(QingYiApp.get().store.getConfig().cainiaoAccount);
        accountName.setBackground(Ui.stroke(Ui.surface(), Ui.line(), 1, Ui.dp(activity, 10)));
        accountName.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 6), Ui.dpi(activity, 8), Ui.dpi(activity, 6));
        top.addView(accountName, Ui.lp(Ui.dpi(activity, 104), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(top);

        // 提示条
        LinearLayout hintBar = Ui.row(activity);
        hintBar.setBackgroundColor(Ui.jadeSoft());
        hintBar.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 7), Ui.dpi(activity, 14), Ui.dpi(activity, 7));
        hintView = Ui.text(activity, "请在下方官方登录页内完成登录：手机号+短信验证码 / 扫码 / 账号密码均可（推荐用「手机号 + 短信验证码」直接登录菜鸟账号），登录成功后会自动同步名下全部包裹", 11.5f, Ui.jade(), false);
        hintView.setLineSpacing(0, 1.2f);
        hintBar.addView(hintView, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(hintBar);

        // 全屏 WebView 容器
        FrameLayout webBox = new FrameLayout(activity);
        webBox.setBackgroundColor(0xFFFFFFFF);
        webView = new WebView(activity);
        configureWebView(webView);
        webBox.addView(webView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(webBox, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // 底部状态 + 按钮
        LinearLayout footer = Ui.column(activity);
        footer.setBackgroundColor(Ui.surface());
        footer.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 8), Ui.dpi(activity, 14), Ui.dpi(activity, 10));
        status = Ui.text(activity, "", 12, Ui.ink2(), false);
        status.setMaxLines(2);
        status.setPadding(0, 0, 0, Ui.dpi(activity, 6));
        footer.addView(status, Ui.matchWrap());
        doneBtn = Ui.text(activity, "我已完成登录，校验并同步", 14, 0xFFFFFFFF, true);
        doneBtn.setGravity(Gravity.CENTER);
        doneBtn.setPadding(0, Ui.dpi(activity, 12), 0, Ui.dpi(activity, 12));
        doneBtn.setBackground(Ui.rippleRound(Ui.jade(), Ui.dp(activity, 14)));
        doneBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tryExtract(false);
            }
        });
        footer.addView(doneBtn, Ui.matchWrap());
        root.addView(footer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Config cfg = QingYiApp.get().store.getConfig();
        if (!cfg.cainiaoCookie.isEmpty()) {
            setStatus("当前已保存登录态" + (cfg.cainiaoAccount.isEmpty() ? "" : "（" + cfg.cainiaoAccount + "）") + "，重新登录成功后会覆盖。", Ui.ink2());
        } else {
            setStatus("尚未登录", Ui.ink2());
        }
    }

    public View getView() {
        return root;
    }

    public void onShow() {
        if (shown) return;
        shown = true;
        // 清掉旧的淘宝登录 Cookie，避免旧会话干扰本次登录
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Throwable ignored) {
        }
        webView.loadUrl(LOGIN_URL);
        handler.postDelayed(loginWatcher, 2500);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView wv) {
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        // 去掉 WebView 标识，避免被识别为内置浏览器
        String ua = ws.getUserAgentString();
        if (ua != null) ws.setUserAgentString(ua.replace("; wv", "").replace(" wv", ""));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        }
        CookieManager.getInstance().setAcceptCookie(true);
        wv.setWebChromeClient(new WebChromeClient());
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url == null) return;
                lastUrl = url;
                if (url.contains("identity_verify") || url.contains("passport.taobao.com")) {
                    updateHint("请按页面提示完成身份验证（短信验证码 / 滑块验证）", Ui.seal());
                } else if (url.contains("login_unusual")) {
                    updateHint("页面提示登录环境异常：请按页面提示完成验证，或点底部按钮重试", Ui.seal());
                } else if (!url.contains("login.taobao.com") && !url.contains("havanaone/login")) {
                    // 已离开登录页：尝试提取
                    if (!busy && !syncedOnce) tryExtract(true);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null ? "" : request.getUrl().toString();
                if (url.startsWith("http") || url.startsWith("https") || url.startsWith("about:")) {
                    // 淘宝/支付宝/菜鸟域名都在 WebView 内打开（含验证页）
                    if (url.contains("taobao.com") || url.contains("tmall.com") || url.contains("cainiao.com") || url.contains("alipay.com") || url.contains("alibaba.com") || url.contains("alicdn.com")) {
                        return false;
                    }
                    // 其它外部链接交给系统浏览器，避免登录流程被打断
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
                // alipays:// 等外部 scheme：尝试交给系统（支付宝 App），失败则忽略
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Throwable ignored) {
                }
                return true;
            }
        });
    }

    private void setStatus(String text, int color) {
        if (status != null) {
            status.setText(text);
            status.setTextColor(color);
        }
    }

    private void updateHint(String text, int color) {
        if (hintView != null && !destroyed) {
            hintView.setText(text);
            hintView.setTextColor(color);
        }
    }

    /** 从多个域名合并读取 Cookie */
    private Mtop.CookieJar readCookies() {
        Mtop.CookieJar jar = new Mtop.CookieJar();
        CookieManager cm = CookieManager.getInstance();
        try {
            cm.flush();
        } catch (Throwable ignored) {
        }
        for (String url : COOKIE_URLS) {
            try {
                String c = cm.getCookie(url);
                if (c != null && !c.isEmpty()) jar.load(c);
            } catch (Throwable ignored) {
            }
        }
        return jar;
    }

    /** 尝试导出 Cookie 并同步；silent=true 时仅在已登录（有 unb）时才继续 */
    private void tryExtract(final boolean silent) {
        if (busy || syncedOnce) return;
        final Mtop.CookieJar jar = readCookies();
        if (!jar.has("unb")) {
            if (!silent) {
                String msg = "还没有登录成功（缺少登录凭证）。请先在页面内完成登录：扫码、账号密码、短信验证码或滑块验证都可以，完成后会自动同步。";
                setStatus(msg, Ui.seal());
                Toast.makeText(activity, "还没有检测到登录凭证，请先完成页面内的登录", Toast.LENGTH_LONG).show();
            }
            return;
        }
        busy = true;
        doneBtn.setEnabled(false);
        doneBtn.setAlpha(0.6f);
        setStatus("检测到登录凭证，正在校验登录态并同步包裹…", Ui.jade());
        final String account = accountName.getText().toString().trim();
        final QingYiApp app = QingYiApp.get();
        app.net.execute(new Runnable() {
            @Override
            public void run() {
                final String finalCookie = jar.toHeader();
                final String label = account.isEmpty() ? "我" : account;
                CainiaoClient.SyncResult res = CainiaoClient.syncAll(finalCookie, label, true);
                if (!res.ok) {
                    final String err = res.error;
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            doneBtn.setEnabled(true);
                            doneBtn.setAlpha(1f);
                            setStatus("校验未通过：" + err + "。可点下方按钮重试，或重新登录。", Ui.seal());
                            updateHint("校验未通过：" + err, Ui.seal());
                            if (!silent) Toast.makeText(activity, err, Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }
                Config cfg = app.store.getConfig();
                cfg.cainiaoCookie = finalCookie;
                cfg.cainiaoAccount = label;
                cfg.cainiaoEnabled = true;
                app.store.saveConfig(cfg);
                app.store.beginBatch();
                try {
                    for (PackageItem p : res.packages) app.store.upsertFromCainiao(p);
                } finally {
                    app.store.endBatch();
                }
                app.notifyDataChanged();
                syncedOnce = true;
                final int count = res.packages.size();
                final int stations = res.stations.size();
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        doneBtn.setEnabled(true);
                        doneBtn.setAlpha(1f);
                        setStatus("登录成功，已同步 " + count + " 件包裹" + (stations > 0 ? "（含 " + stations + " 条驿站取件信息）" : ""), Ui.jade());
                        Toast.makeText(activity, "登录成功，已同步 " + count + " 件包裹", Toast.LENGTH_SHORT).show();
                        handler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                host.closeLogin(true);
                            }
                        }, 700);
                    }
                });
            }
        });
    }

    public void destroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (webView != null) {
            try {
                webView.stopLoading();
                webView.destroy();
            } catch (Throwable ignored) {
            }
            webView = null;
        }
    }
}
