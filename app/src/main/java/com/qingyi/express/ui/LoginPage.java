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
 * 菜鸟/淘宝登录页：应用内嵌淘宝官方登录页（全屏 WebView）。
 *
 * 用电脑版 UA 打开 login.taobao.com：页面本身就是「大二维码 + 密码登录 + 短信登录」双栏布局，
 * 并且不会加载手机 H5 页的「打开淘宝 App」唤醒脚本（未装淘宝 App 时那套脚本会反复跳去下载页，
 * 装了的会直接跳出轻驿）。注入一段 CSS 把双栏重排成手机竖屏：二维码置顶放大，下面就是密码/短信表单。
 * 登录成功后自动检测到登录态（Cookie 含 unb），自动导出完整 Cookie 并同步名下全部包裹与取件码。
 */
public class LoginPage {
    public interface Host {
        void closeLogin(boolean synced);
    }

    private static final String LOGIN_URL = "https://login.taobao.com/member/login.jhtml?redirectURL=" + Uri.encode("https://www.taobao.com/");
    /**
     * 电脑版 Chrome UA：打开 login.taobao.com 得到 taobao_pc 页面（默认就是二维码登录，无「打开淘宝App」浮层/自动跳转），
     * 页面里的密码登录、短信登录、滑块验证都在同一个 WebView 内完成。
     */
    private static final String PC_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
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

    /**
     * 把电脑版登录页重排成手机竖屏：二维码置顶放大，下面接密码/短信登录表单；
     * 隐藏页头页脚、阿里企业购、支付宝/钉钉第三方登录、免费注册等与登录无关的内容。
     */
    private static final String RESTYLE_CSS =
            "html,body{background:#fff!important;overflow-x:hidden!important;height:auto!important;min-height:0!important}"
                    + "#page{padding:0!important}"
                    + "#header,#page>.footer,.enterprise-login-entry,.sns-login-links,.register-a-link,.forgot-username-a-link,#ariaTipText{display:none!important}"
                    + "#content{margin:0!important;padding:0!important}"
                    + ".content-layout{margin:0!important;padding:0!important;height:auto!important}"
                    + ".login-box-warp{display:block!important;width:100%!important;height:auto!important;padding:0!important;background:#fff!important}"
                    + ".login-box-warp .login-box{width:100%!important;height:auto!important;min-height:0!important;margin:0!important;padding:0!important;border-radius:0!important;box-shadow:none!important;background:#fff!important}"
                    + "#login{display:flex!important;flex-direction:column!important;width:100%!important;height:auto!important;padding:0!important;margin:0!important}"
                    + ".extra-login-content{order:1!important;width:100%!important;height:auto!important;margin:0!important;padding:16px 0 10px!important;float:none!important}"
                    + ".login-content{order:2!important;width:100%!important;height:auto!important;margin:0!important;padding:6px 22px 18px!important;box-sizing:border-box!important;border-top:1px solid #eef0f2!important}"
                    + ".login-password,.login-form{width:100%!important}"
                    + ".login-content .fm-field,.login-content .input-plain-wrap,.login-content .fm-text{width:100%!important;box-sizing:border-box!important}"
                    + ".login-content .fm-text{font-size:16px!important}"
                    + ".extra-login-content .qrcode-login{position:static!important;display:flex!important;flex-direction:column!important;align-items:center!important;width:100%!important;height:auto!important;padding:0!important;margin:0!important}"
                    + ".extra-login-content .qrcode-login:after{display:none!important}"
                    + ".extra-login-content .qrcode-title{font-size:17px!important;line-height:24px!important}"
                    + "#qrcode-img{position:static!important;width:236px!important;height:236px!important;margin:12px auto 0!important}"
                    + "#qrcode-img canvas{width:204px!important;height:204px!important;margin:16px!important}"
                    + "#qrcode-img-guide,#qrcode-login-tips{display:none!important}"
                    + ".extra-login-content .qrcode-desc{width:auto!important;margin:6px auto 0!important}"
                    + ".extra-login-content .qrcode-desc p{justify-content:center!important}";

    /** 注入重排样式（幂等：已注入过直接返回） */
    private static final String RESTYLE_JS = "(function(){var id='qy-pc-mobile-css';if(document.getElementById(id))return 'exists';"
            + "var s=document.createElement('style');s.id=id;s.type='text/css';s.appendChild(document.createTextNode("
            + org.json.JSONObject.quote(RESTYLE_CSS) + "));"
            + "(document.head||document.documentElement).appendChild(s);return 'ok';})()";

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
    private boolean blockedAppJumpHinted;
    private String lastUrl = "";
    private int pollTicks;

    private static final String HINT_DEFAULT = "扫码：打开手机淘宝 → 扫一扫上方二维码 → 手机上点「确认登录」；也可在下方点「短信登录」用手机号 + 验证码登录";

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
                updateHint(HINT_DEFAULT, Ui.ink3());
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
        hintView = Ui.text(activity, HINT_DEFAULT, 11.5f, Ui.jade(), false);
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
            setStatus("尚未登录：推荐手机淘宝扫码，或短信登录", Ui.ink2());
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
        // 电脑版 UA：拿到 taobao_pc 登录页（大二维码 + 密码/短信表单），且不会加载「打开淘宝App」唤醒脚本
        try {
            webView.getSettings().setUserAgentString(PC_UA);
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
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setUserAgentString(PC_UA);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        }
        CookieManager.getInstance().setAcceptCookie(true);
        wv.setWebChromeClient(new WebChromeClient());
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                // 电脑版登录页在注入重排样式之前先隐藏，避免闪一下电脑双栏布局
                if (url != null && isPcLoginPage(url)) view.setAlpha(0f);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url == null) return;
                lastUrl = url;
                if (url.contains("identity_verify") || url.contains("passport.taobao.com")) {
                    view.setAlpha(1f);
                    updateHint("请按页面提示完成身份验证（短信验证码 / 滑块验证）", Ui.seal());
                } else if (url.contains("login_unusual")) {
                    view.setAlpha(1f);
                    updateHint("页面提示登录环境异常：请按页面提示完成验证，或点底部按钮重试", Ui.seal());
                } else if (isPcLoginPage(url)) {
                    // 电脑版登录页：注入重排样式，把「二维码 + 密码/短信表单」排成手机竖屏，再显示出来
                    view.evaluateJavascript(RESTYLE_JS, new android.webkit.ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String value) {
                            if (!destroyed) view.setAlpha(1f);
                        }
                    });
                    // 兜底：即使 JS 回调没回来，也在 600ms 后显示页面，避免一直透明
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (!destroyed && webView != null) webView.setAlpha(1f);
                        }
                    }, 600);
                    if (pollTicks == 0) updateHint(HINT_DEFAULT, Ui.jade());
                } else {
                    view.setAlpha(1f);
                    // 已离开登录页：尝试提取
                    if (!busy && !syncedOnce) tryExtract(true);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
                super.onReceivedError(view, request, error);
                // 主文档加载失败时恢复显示（默认错误页），避免页面一直透明
                if (request != null && request.isForMainFrame()) view.setAlpha(1f);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null ? "" : request.getUrl().toString();
                return handleNavigation(url);
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // Android 6.0（API 23）只回调这个旧重载
                return handleNavigation(url == null ? "" : url);
            }
        });
    }

    /** 是否是电脑版登录页（login.taobao.com / havanaone 登录页，且不是手机版 login.m） */
    private static boolean isPcLoginPage(String url) {
        return url != null && (url.contains("login.taobao.com") || url.contains("havanaone/login")) && !url.contains("login.m.taobao.com");
    }

    /**
     * WebView 导航拦截：淘宝/支付宝/菜鸟域名留在 WebView 内；其它 http(s) 交给系统浏览器；
     * 「打开淘宝App」类唤醒链接（tbopen:// 等）直接拦掉，不跳出轻驿、也不把页面带去下载页。
     */
    private boolean handleNavigation(String url) {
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
        // 页面里的「打开淘宝App」等唤醒链接（tbopen:// / taobao:// / taobaolite:// / dps://）：
        // 不交给系统。未装淘宝 App 时它只会把页面带去应用市场下载页；装了就跳出轻驿，打断登录。
        if (url.startsWith("tbopen") || url.startsWith("taobao:") || url.startsWith("taobaolite") || url.startsWith("dps:")) {
            if (!blockedAppJumpHinted) {
                blockedAppJumpHinted = true;
                updateHint("已忽略页面的「打开淘宝App」跳转：直接用上方二维码扫码，或在下方用短信登录", Ui.ink3());
            }
            return true;
        }
        // alipays:// 等其它外部 scheme：尝试交给系统（支付宝 App），失败则忽略
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {
        }
        return true;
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
                String msg = "还没有登录成功（缺少登录凭证）。请先用手机淘宝扫上方二维码并确认，或在下方「短信登录」完成登录，完成后会自动同步。";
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
