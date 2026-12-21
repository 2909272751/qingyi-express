package com.qingyi.express.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.graphics.BitmapFactory;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.R;
import com.qingyi.express.core.Carriers;
import com.qingyi.express.core.Json;
import com.qingyi.express.core.Model;
import com.qingyi.express.core.Mtop;
import com.qingyi.express.core.PddClient;
import com.qingyi.express.core.XiaomiExpressClient;
import com.qingyi.express.core.Model.Config;
import com.qingyi.express.core.Model.PackageItem;

import java.util.List;
import java.util.Map;

/**
 * 渠道授权与同步页：菜鸟/淘宝、丰巢（手机号+短信）、小米快递（小米账号+手机号）、
 * 京东 / 拼多多（应用内登录后从订单页提取）。
 */
public class ChannelsPage {
    public interface Host {
        void closeChannels();
        void openTaobaoLogin();
        void pasteText();
    }

    private final Activity activity;
    private final Host host;
    private final FrameLayout root;
    private final LinearLayout content;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // WebView 覆盖层（京东 / 拼多多 / 小米登录与提取）
    private LinearLayout overlay;
    private WebView webView;
    private TextView overlayStatus;
    private TextView overlayAction;
    private String overlayMode = ""; // jd / pdd / xiaomi
    private int step;
    private LinearLayout xiaomiPanel;
    private ImageView xiaomiQrImage;
    private TextView xiaomiQrStatus;
    private XiaomiExpressClient.QrChallenge xiaomiChallenge;
    private volatile boolean xiaomiPolling;
    private boolean pddQrClicked;

    public ChannelsPage(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        root = new FrameLayout(activity);
        root.setBackgroundColor(Ui.bg());
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = Ui.column(activity);
        col.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout top = Ui.row(activity);
        top.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 14), Ui.dpi(activity, 6));
        LinearLayout back = Ui.row(activity);
        back.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8));
        back.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        back.addView(Icons.view(activity, R.drawable.ic_back, Ui.ink(), 21));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.closeChannels();
            }
        });
        top.addView(back);
        TextView title = Ui.text(activity, "渠道授权与同步", 16, Ui.ink(), true);
        title.setPadding(Ui.dpi(activity, 4), 0, 0, 0);
        top.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        col.addView(top);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(activity);
        content.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 4), Ui.dpi(activity, 14), Ui.dpi(activity, 30));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(scroll, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(col);

        buildOverlay();
        rebuild();
    }

    public View getView() {
        return root;
    }

    public void refresh() {
        rebuild();
    }

    public void destroy() {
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

    // ---------- 页面 ----------

    private void rebuild() {
        content.removeAllViews();
        Config cfg = QingYiApp.get().store.getConfig();

        content.addView(hint("轻驿会从多个渠道汇总包裹：菜鸟按手机号同步名下全部包裹；丰巢用手机号+短信、小米快递用手机扫码授权，按手机号查询在柜件/包裹；京东用电脑版登录页（App 扫码/密码/短信）、拼多多用手机 App 扫码登录，不挤掉手机端登录，再从订单页提取运单号、取件码与商品图。所有登录态只保存在本机。"));

        // 1) 菜鸟 / 淘宝
        boolean taobao = !cfg.cainiaoCookie.isEmpty();
        LinearLayout c1 = card();
        c1.addView(channelHeader("菜鸟 / 淘宝", "按手机号同步名下全部包裹、驿站与取件码", R.drawable.ic_qr, taobao ? "已登录" + (cfg.cainiaoAccount.isEmpty() ? "" : " · " + cfg.cainiaoAccount) : "未登录", taobao));
        c1.addView(buttonRow(taobao ? "重新登录" : "登录菜鸟 / 淘宝", Ui.jade(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openTaobaoLogin();
            }
        }));
        content.addView(c1);

        // 2) 丰巢
        boolean fc = !cfg.fengchaoToken.isEmpty();
        LinearLayout c2 = card();
        c2.addView(channelHeader("丰巢快递柜", "手机号 + 短信验证码登录，查在柜件与真实取件码", R.drawable.ic_store, fc ? "已登录 · " + maskMobile(cfg.fengchaoMobile) : "未登录", fc));
        LinearLayout fcBtns = Ui.row(activity);
        fcBtns.addView(button("获取验证码登录", Ui.jade(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFengchaoDialog();
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (fc) {
            fcBtns.addView(button("立即同步在柜件", Ui.jadeSoft(), Ui.jade(), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    syncFengchao();
                }
            }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        c2.addView(fcBtns);
        content.addView(c2);

        // 3) 小米快递
        boolean mi = !cfg.xiaomiUserId.isEmpty() && !cfg.xiaomiServiceToken.isEmpty();
        LinearLayout c3 = card();
        c3.addView(channelHeader("小米快递", "手机小米账号/米家 App 扫码授权（不输密码），按手机号聚合查询", R.drawable.ic_truck, mi ? "已授权 · " + cfg.xiaomiPhones : "未授权", mi));
        LinearLayout miBtns = Ui.row(activity);
        miBtns.addView(button(mi ? "重新扫码授权" : "扫码授权小米账号", Ui.jade(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openOverlay("xiaomi");
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (mi) {
            miBtns.addView(button("立即同步小米快递", Ui.jadeSoft(), Ui.jade(), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    syncXiaomi();
                }
            }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        c3.addView(miBtns);
        content.addView(c3);

        // 4) 京东
        LinearLayout c4 = card();
        c4.addView(channelHeader("京东", "电脑版登录页（App 扫码 / 密码 / 短信，不挤掉手机），从「我的订单」提取运单号、取件码与商品图", R.drawable.ic_package, cfg.jdEnabled ? "已启用" : "已关闭", cfg.jdEnabled));
        c4.addView(buttonRow("登录京东（电脑版）并同步订单", Ui.jade(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openOverlay("jd");
            }
        }));
        content.addView(c4);

        // 5) 拼多多
        LinearLayout c5 = card();
        boolean pdd = cfg.pddCookie != null && !cfg.pddCookie.isEmpty();
        c5.addView(channelHeader("拼多多", "用手机拼多多 App 扫码登录（不挤掉手机 App），同步订单运单号、取件码与商品图", R.drawable.ic_package, pdd ? "已登录" : "未登录", pdd));
        LinearLayout pddBtns = Ui.row(activity);
        pddBtns.addView(button(pdd ? "重新扫码登录" : "扫码登录拼多多", Ui.jade(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openOverlay("pdd");
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (pdd) {
            pddBtns.addView(button("立即同步拼多多", Ui.jadeSoft(), Ui.jade(), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    syncPdd();
                }
            }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        c5.addView(pddBtns);
        content.addView(c5);

        // 5b) 抖音：无公开网页订单接口，采用通知自动入库 + 一键跳转抖音订单页 + 粘贴识别
        LinearLayout cDy = card();
        cDy.addView(channelHeader("抖音", "抖音 App 物流通知自动入库；也可一键跳转抖音订单页复制物流文本识别", R.drawable.ic_bell, cfg.captureNotifications ? "通知监听已开启" : "通知监听未开启", cfg.captureNotifications));
        LinearLayout dyBtns = Ui.row(activity);
        dyBtns.addView(button("打开抖音订单页", Ui.jade(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDouyinOrders();
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        dyBtns.addView(button("粘贴抖音物流文本", Ui.jadeSoft(), Ui.jade(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.pasteText();
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        cDy.addView(dyBtns);
        TextView dyTip = Ui.text(activity, "抖音没有公开的网页版订单接口：开启「通知使用权」后，抖音/抖音极速版发来的发货、派送、取件码通知会自动入库；也可在抖音订单页长按复制物流信息，再点「粘贴抖音物流文本」。", 11.5f, Ui.ink3(), false);
        dyTip.setPadding(Ui.dpi(activity, 2), Ui.dpi(activity, 8), 0, 0);
        dyTip.setLineSpacing(0, 1.25f);
        cDy.addView(dyTip);
        content.addView(cDy);

        // 6) 说明：其它渠道
        LinearLayout c6 = card();
        c6.addView(channelHeader("其它渠道", "短信 / 通知监听自动识别，无需授权", R.drawable.ic_bell, cfg.captureSms ? "已开启" : "已关闭", cfg.captureSms));
        TextView t6 = Ui.text(activity, "顺丰、中通、圆通、申通、韵达、极兔、EMS 等快递短信与购物 App 物流通知会自动入库；手动输入单号仍作为兜底保留。", 12f, Ui.ink2(), false);
        t6.setPadding(0, Ui.dpi(activity, 4), 0, Ui.dpi(activity, 4));
        t6.setLineSpacing(0, 1.25f);
        c6.addView(t6);
        content.addView(c6);
    }

    private void openDouyinOrders() {
        // 优先用抖音 App 的订单页 deep link；失败则打开网页版/提示
        String[] urls = {"snssdk1128://ecom_order_list", "snssdk2329://ecom_order_list"};
        for (String u : urls) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(i);
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://haohuo.jinritemai.com/views/order/list"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
        } catch (Throwable ignored) {
            Toast.makeText(activity, "没有找到抖音 App 或浏览器", Toast.LENGTH_SHORT).show();
        }
    }

    private View hint(String text) {
        TextView tv = Ui.text(activity, text, 12f, Ui.ink2(), false);
        tv.setBackground(Ui.round(Ui.jadeSoft(), Ui.dp(activity, 14)));
        tv.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 10), Ui.dpi(activity, 12), Ui.dpi(activity, 10));
        tv.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dpi(activity, 10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout card() {
        LinearLayout c = Ui.column(activity);
        c.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        c.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 12), Ui.dpi(activity, 14), Ui.dpi(activity, 12));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dpi(activity, 10);
        c.setLayoutParams(lp);
        return c;
    }

    private View channelHeader(String name, String desc, int icon, String status, boolean ok) {
        LinearLayout row = Ui.row(activity);
        LinearLayout iconBox = new LinearLayout(activity);
        iconBox.setGravity(Gravity.CENTER);
        iconBox.setBackground(Ui.round(Ui.jadeSoft(), Ui.dp(activity, 10)));
        iconBox.addView(Icons.view(activity, icon, Ui.jade(), 18));
        row.addView(iconBox, Ui.lp(Ui.dpi(activity, 36), Ui.dpi(activity, 36)));
        LinearLayout col = Ui.column(activity);
        col.setPadding(Ui.dpi(activity, 10), 0, 0, 0);
        LinearLayout l1 = Ui.row(activity);
        l1.addView(Ui.text(activity, name, 14, Ui.ink(), true));
        TextView st = Ui.text(activity, status, 10.5f, ok ? Ui.jade() : Ui.ink3(), true);
        st.setBackground(Ui.round(ok ? Ui.jadeSoft() : Ui.surface2(), Ui.dp(activity, 8)));
        st.setPadding(Ui.dpi(activity, 6), 1, Ui.dpi(activity, 6), 1);
        LinearLayout.LayoutParams slp = Ui.wrapWrap();
        slp.leftMargin = Ui.dpi(activity, 6);
        l1.addView(st, slp);
        col.addView(l1);
        TextView d = Ui.text(activity, desc, 11.5f, Ui.ink2(), false);
        d.setPadding(0, Ui.dpi(activity, 2), 0, 0);
        col.addView(d);
        row.addView(col, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private View buttonRow(String label, int color, View.OnClickListener l) {
        LinearLayout row = Ui.row(activity);
        row.setPadding(0, Ui.dpi(activity, 10), 0, 0);
        row.addView(button(label, color, l), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private TextView button(String label, int bg, View.OnClickListener l) {
        return button(label, bg, 0xFFFFFFFF, l);
    }

    private TextView button(String label, int bg, int fg, View.OnClickListener l) {
        TextView tv = Ui.text(activity, label, 13, fg, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        tv.setBackground(Ui.rippleRound(bg, Ui.dp(activity, 12)));
        tv.setOnClickListener(l);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.leftMargin = Ui.dpi(activity, 3);
        lp.rightMargin = Ui.dpi(activity, 3);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static String maskMobile(String m) {
        if (m == null || m.length() < 7) return m == null ? "" : m;
        return m.substring(0, 3) + "****" + m.substring(m.length() - 4);
    }

    // ---------- 丰巢 ----------

    private EditText dialogField(String hint, String value, int inputType) {
        EditText e = new EditText(activity);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(inputType);
        e.setTextSize(14);
        e.setTextColor(Ui.ink());
        e.setHintTextColor(Ui.ink3());
        e.setBackground(Ui.stroke(Ui.surface2(), Ui.line(), 1, Ui.dp(activity, 10)));
        e.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        return e;
    }

    private void showFengchaoDialog() {
        final Config cfg = QingYiApp.get().store.getConfig();
        LinearLayout box = Ui.column(activity);
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 8), Ui.dpi(activity, 20), 0);
        box.addView(Ui.text(activity, "手机号（丰巢账号绑定手机）", 12, Ui.ink2(), false));
        final EditText phone = dialogField("11 位手机号", cfg.fengchaoMobile, InputType.TYPE_CLASS_PHONE);
        box.addView(phone, Ui.matchWrap());
        final LinearLayout codeRow = Ui.row(activity);
        codeRow.setPadding(0, Ui.dpi(activity, 10), 0, 0);
        final EditText code = dialogField("短信验证码", "", InputType.TYPE_CLASS_NUMBER);
        codeRow.addView(code, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final TextView sendBtn = Ui.text(activity, "获取验证码", 12.5f, Ui.jade(), true);
        sendBtn.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        sendBtn.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 10)));
        LinearLayout.LayoutParams slp = Ui.wrapWrap();
        slp.leftMargin = Ui.dpi(activity, 8);
        codeRow.addView(sendBtn, slp);
        box.addView(codeRow);
        final TextView tip = Ui.text(activity, "", 11.5f, Ui.ink2(), false);
        tip.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        box.addView(tip);

        final AlertDialog[] holder = new AlertDialog[1];
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String m = phone.getText().toString().replaceAll("\\D", "");
                if (m.length() != 11) {
                    tip.setText("请输入 11 位手机号");
                    tip.setTextColor(Ui.seal());
                    return;
                }
                sendBtn.setEnabled(false);
                tip.setText("正在发送验证码…");
                tip.setTextColor(Ui.ink2());
                QingYiApp.get().fengchaoSendCode(m, new QingYiApp.FengchaoLoginCallback() {
                    @Override
                    public void onDone(boolean ok, String message) {
                        sendBtn.setEnabled(true);
                        tip.setText(message);
                        tip.setTextColor(ok ? Ui.jade() : Ui.seal());
                    }
                });
            }
        });

        holder[0] = new AlertDialog.Builder(activity)
                .setTitle("丰巢登录")
                .setView(box)
                .setPositiveButton("登录并同步", null)
                .setNegativeButton("取消", null)
                .create();
        holder[0].show();
        holder[0].getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String m = phone.getText().toString().replaceAll("\\D", "");
                final String c = code.getText().toString().replaceAll("\\D", "");
                if (m.length() != 11 || c.length() < 4) {
                    tip.setText("请填写手机号和短信验证码");
                    tip.setTextColor(Ui.seal());
                    return;
                }
                tip.setText("正在登录…");
                tip.setTextColor(Ui.ink2());
                QingYiApp.get().fengchaoLogin(c, new QingYiApp.FengchaoLoginCallback() {
                    @Override
                    public void onDone(boolean ok, String message) {
                        tip.setText(message);
                        tip.setTextColor(ok ? Ui.jade() : Ui.seal());
                        if (ok) {
                            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
                            holder[0].dismiss();
                            rebuild();
                        }
                    }
                });
            }
        });
    }

    private void syncFengchao() {
        Toast.makeText(activity, "正在同步丰巢…", Toast.LENGTH_SHORT).show();
        QingYiApp.get().net.execute(new Runnable() {
            @Override
            public void run() {
                final int n = QingYiApp.get().syncFengchaoNow();
                QingYiApp.get().notifyDataChanged();
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (n >= 0) {
                            Toast.makeText(activity, "丰巢在柜 " + n + " 件", Toast.LENGTH_SHORT).show();
                            rebuild();
                        } else {
                            Toast.makeText(activity, "丰巢同步失败，请重新登录", Toast.LENGTH_LONG).show();
                            rebuild();
                        }
                    }
                });
            }
        });
    }

    private void syncXiaomi() {
        Toast.makeText(activity, "正在同步小米快递…", Toast.LENGTH_SHORT).show();
        QingYiApp.get().net.execute(new Runnable() {
            @Override
            public void run() {
                final int n = QingYiApp.get().syncXiaomiNow();
                QingYiApp.get().notifyDataChanged();
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (n >= 0) {
                            Toast.makeText(activity, "小米快递同步 " + n + " 条", Toast.LENGTH_SHORT).show();
                            rebuild();
                        } else {
                            Toast.makeText(activity, "小米快递同步失败，请重新登录", Toast.LENGTH_LONG).show();
                            rebuild();
                        }
                    }
                });
            }
        });
    }

    private void syncPdd() {
        Toast.makeText(activity, "正在同步拼多多…", Toast.LENGTH_SHORT).show();
        QingYiApp.get().net.execute(new Runnable() {
            @Override
            public void run() {
                final int n = QingYiApp.get().syncPddNow();
                QingYiApp.get().notifyDataChanged();
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (n >= 0) {
                            Toast.makeText(activity, "拼多多同步 " + n + " 条", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(activity, "拼多多同步失败，请重新扫码登录", Toast.LENGTH_LONG).show();
                        }
                        rebuild();
                    }
                });
            }
        });
    }

    // ---------- WebView 覆盖层（京东电脑版 / 拼多多扫码 / 小米扫码） ----------

    @SuppressLint("SetJavaScriptEnabled")
    private void buildOverlay() {
        overlay = Ui.column(activity);
        overlay.setBackgroundColor(Ui.bg());
        overlay.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setVisibility(View.GONE);
        LinearLayout bar = Ui.row(activity);
        bar.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 6));
        bar.setBackgroundColor(Ui.surface());
        TextView cancel = Ui.text(activity, "取消", 13, Ui.ink2(), false);
        cancel.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 8));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeOverlay();
            }
        });
        bar.addView(cancel);
        overlayStatus = Ui.text(activity, "", 12.5f, Ui.ink(), true);
        overlayStatus.setGravity(Gravity.CENTER);
        overlayStatus.setMaxLines(1);
        overlayStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(overlayStatus, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        overlayAction = Ui.text(activity, "完成并同步", 13, Ui.jade(), true);
        overlayAction.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 8));
        overlayAction.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 10)));
        overlayAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onOverlayAction();
            }
        });
        bar.addView(overlayAction);
        overlay.addView(bar, Ui.matchWrap());

        webView = new WebView(activity);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString(OrderHarvester.UA_MOBILE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        }
        CookieManager.getInstance().setAcceptCookie(true);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url == null) return;
                if ("jd".equals(overlayMode)) {
                    if (url.contains("passport.jd.com") || url.contains("plogin.m.jd.com")) {
                        overlayStatus.setText("请登录京东账号（扫码 / 密码 / 短信）");
                    } else if (url.contains("order.jd.com") || url.contains("wqs.jd.com") || url.contains("home.jd.com") || url.contains("jd.com/center")) {
                        overlayStatus.setText("已登录，正在提取京东订单…");
                        step = 0;
                        handler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                runJdPcSteps();
                            }
                        }, 1800);
                    }
                } else if ("pdd".equals(overlayMode)) {
                    if (url.contains("yangkeduo.com") && !url.contains("login")) {
                        overlayStatus.setText("已登录，正在同步订单…");
                        finishPddLogin();
                    } else if (url.contains("login")) {
                        overlayStatus.setText("拼多多扫码登录");
                        if (!pddQrClicked) {
                            pddQrClicked = true;
                            handler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (!"pdd".equals(overlayMode)) return;
                                    clickPddQrTab(0);
                                }
                            }, 1200);
                        }
                    }
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null ? "" : request.getUrl().toString();
                if (url.startsWith("http") || url.startsWith("https") || url.startsWith("about:")) {
                    if (url.contains("jd.com") || url.contains("jd.hk") || url.contains("3.cn") || url.contains("yangkeduo.com") || url.contains("pinduoduo.com") || url.contains("yangkeduo")) {
                        return false;
                    }
                    return true;
                }
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Throwable ignored) {
                }
                return true;
            }
        });
        overlay.addView(webView, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // 小米扫码面板（原生视图，不依赖 WebView）
        xiaomiPanel = Ui.column(activity);
        xiaomiPanel.setBackgroundColor(Ui.bg());
        xiaomiPanel.setGravity(Gravity.CENTER_HORIZONTAL);
        xiaomiPanel.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 28), Ui.dpi(activity, 20), Ui.dpi(activity, 20));
        xiaomiPanel.setVisibility(View.GONE);
        xiaomiPanel.addView(Ui.text(activity, "用手机「小米账号 / 米家」App 扫码并确认授权", 14, Ui.ink(), true));
        TextView sub = Ui.text(activity, "无需输入密码，不影响手机上的小米账号登录", 12, Ui.ink2(), false);
        sub.setPadding(0, Ui.dpi(activity, 6), 0, Ui.dpi(activity, 16));
        xiaomiPanel.addView(sub);
        xiaomiQrImage = new ImageView(activity);
        xiaomiQrImage.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(activity, 16)));
        xiaomiQrImage.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 12), Ui.dpi(activity, 12), Ui.dpi(activity, 12));
        xiaomiPanel.addView(xiaomiQrImage, Ui.lp(Ui.dpi(activity, 240), Ui.dpi(activity, 240)));
        xiaomiQrStatus = Ui.text(activity, "正在生成二维码…", 13, Ui.ink2(), false);
        xiaomiQrStatus.setPadding(0, Ui.dpi(activity, 14), 0, 0);
        xiaomiPanel.addView(xiaomiQrStatus);
        TextView refresh = Ui.text(activity, "刷新二维码", 13, Ui.jade(), true);
        refresh.setPadding(Ui.dpi(activity, 16), Ui.dpi(activity, 9), Ui.dpi(activity, 16), Ui.dpi(activity, 9));
        refresh.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 12)));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startXiaomiQr();
            }
        });
        LinearLayout.LayoutParams rlp = Ui.wrapWrap();
        rlp.topMargin = Ui.dpi(activity, 14);
        xiaomiPanel.addView(refresh, rlp);
        overlay.addView(xiaomiPanel, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        root.addView(overlay);
    }

    private void openOverlay(String mode) {
        overlayMode = mode;
        step = 0;
        pddQrClicked = false;
        xiaomiPolling = false;
        handler.removeCallbacksAndMessages(null);
        overlay.setVisibility(View.VISIBLE);
        xiaomiPanel.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        if ("jd".equals(mode)) {
            overlayStatus.setText("京东电脑版登录");
            overlayAction.setText("完成并同步");
            webView.getSettings().setUserAgentString(OrderHarvester.JD_PC_UA);
            webView.getSettings().setUseWideViewPort(false);
            webView.getSettings().setLoadWithOverviewMode(false);
            try {
                // 只清京东域 Cookie，避免复用死会话
                CookieManager cm = CookieManager.getInstance();
                for (String host : new String[]{"https://passport.jd.com", "https://www.jd.com", "https://order.jd.com", "https://home.jd.com"}) {
                    String c = cm.getCookie(host);
                    if (c == null) continue;
                    for (String kv : c.split(";")) {
                        int i = kv.indexOf('=');
                        if (i <= 0) continue;
                        cm.setCookie(host, kv.substring(0, i).trim() + "=; Max-Age=0; Path=/");
                    }
                }
                cm.flush();
            } catch (Throwable ignored) {
            }
            webView.loadUrl(OrderHarvester.JD_PC_LOGIN);
        } else if ("pdd".equals(mode)) {
            overlayStatus.setText("拼多多扫码登录");
            overlayAction.setText("我已完成登录");
            // 电脑 UA 的登录页才有「手机登录 / 扫码登录」两个标签；扫码用手机拼多多 App 确认
            webView.getSettings().setUserAgentString(OrderHarvester.PC_UA);
            webView.getSettings().setUseWideViewPort(false);
            webView.getSettings().setLoadWithOverviewMode(false);
            try {
                CookieManager cm = CookieManager.getInstance();
                for (String host : new String[]{"https://mobile.yangkeduo.com", "https://yangkeduo.com"}) {
                    String c = cm.getCookie(host);
                    if (c == null) continue;
                    for (String kv : c.split(";")) {
                        int i = kv.indexOf('=');
                        if (i <= 0) continue;
                        cm.setCookie(host, kv.substring(0, i).trim() + "=; Max-Age=0; Path=/");
                    }
                }
                cm.flush();
            } catch (Throwable ignored) {
            }
            webView.loadUrl("https://mobile.yangkeduo.com/login.html?_x_no_login_launch=1&from=" + Uri.encode(OrderHarvester.PDD_ORDERS));
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if ("pdd".equals(overlayMode)) pollPddLogin();
                }
            }, 2500);
        } else if ("xiaomi".equals(mode)) {
            overlayStatus.setText("小米账号扫码授权");
            overlayAction.setText("刷新二维码");
            webView.setVisibility(View.GONE);
            xiaomiPanel.setVisibility(View.VISIBLE);
            startXiaomiQr();
        }
    }

    private void closeOverlay() {
        handler.removeCallbacksAndMessages(null);
        xiaomiPolling = false;
        overlay.setVisibility(View.GONE);
        overlayMode = "";
        try {
            webView.stopLoading();
            webView.loadUrl("about:blank");
        } catch (Throwable ignored) {
        }
    }

    private void onOverlayAction() {
        if ("jd".equals(overlayMode)) {
            overlayStatus.setText("正在提取京东订单…");
            webView.loadUrl(OrderHarvester.JD_PC_ORDERS);
        } else if ("pdd".equals(overlayMode)) {
            finishPddLogin();
        } else if ("xiaomi".equals(overlayMode)) {
            startXiaomiQr();
        }
    }

    // ----- 拼多多 -----

    private String pddCookieHeader() {
        Mtop.CookieJar jar = new Mtop.CookieJar();
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.flush();
            for (String host : new String[]{"https://mobile.yangkeduo.com", "https://yangkeduo.com", "https://api.pinduoduo.com"}) {
                String c = cm.getCookie(host);
                if (c != null && !c.isEmpty()) jar.load(c);
            }
        } catch (Throwable ignored) {
        }
        return jar.toHeader();
    }

    private void pollPddLogin() {
        if (!"pdd".equals(overlayMode)) return;
        String cookie = pddCookieHeader();
        if (PddClient.hasLogin(cookie)) {
            finishPddLogin();
            return;
        }
        String url = webView.getUrl();
        if (url != null && url.contains("yangkeduo.com") && !url.contains("login") && !url.contains("login.html")) {
            // 已跳离登录页但还没拿到完整 Cookie：稍后再试
        }
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                pollPddLogin();
            }
        }, 1500);
    }

    private void clickPddQrTab(final int attempt) {
        webView.evaluateJavascript("(function(){var els=[].slice.call(document.querySelectorAll('div,span,a,button,p'));for(var i=0;i<els.length;i++){var t=(els[i].textContent||'').trim();if(t==='扫码登录'&&els[i].getClientRects().length){els[i].click();return 'ok';}}return 'no';})()", new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                boolean ok = value != null && value.contains("ok");
                if (!ok && attempt < 10 && "pdd".equals(overlayMode)) {
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            clickPddQrTab(attempt + 1);
                        }
                    }, 1500);
                }
            }
        });
    }

    private void finishPddLogin() {
        if (!"pdd".equals(overlayMode)) return;
        String cookie = pddCookieHeader();
        if (!PddClient.hasLogin(cookie)) {
            overlayStatus.setText("还没有检测到拼多多登录态，请先扫码并确认");
            Toast.makeText(activity, "还没有检测到拼多多登录态，请先在页面完成扫码登录", Toast.LENGTH_LONG).show();
            return;
        }
        handler.removeCallbacksAndMessages(null);
        overlayStatus.setText("登录成功，正在同步拼多多订单…");
        QingYiApp.get().pddFinishLogin(cookie, new QingYiApp.XiaomiLoginCallback() {
            @Override
            public void onDone(boolean ok, String message) {
                Toast.makeText(activity, message, ok ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                if (ok) {
                    closeOverlay();
                    rebuild();
                } else {
                    overlayStatus.setText(message);
                }
            }
        });
    }

    // ----- 京东电脑版 -----

    private void runJdPcSteps() {
        if (!"jd".equals(overlayMode)) return;
        if (step == 0) {
            step = 1;
            webView.evaluateJavascript(OrderHarvester.SCROLL_BOTTOM, null);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    runJdPcSteps();
                }
            }, 1200);
        } else if (step == 1) {
            step = 2;
            webView.evaluateJavascript(OrderHarvester.SCROLL_BOTTOM, null);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    runJdPcSteps();
                }
            }, 1200);
        } else {
            step = 0;
            webView.evaluateJavascript(OrderHarvester.JD_PC_DISCOVER, new android.webkit.ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    String raw = decodeJsValue(value);
                    Map<String, Object> env = Json.parseObject(raw);
                    String state = Json.str(env, "state");
                    if ("login".equals(state)) {
                        overlayStatus.setText("还没有登录成功，请先在页面内完成登录");
                        return;
                    }
                    if ("check".equals(state)) {
                        overlayStatus.setText("页面要求安全验证，请按页面提示完成后点「完成并同步」");
                        return;
                    }
                    List<PackageItem> items = OrderHarvester.parseJdPc(raw);
                    handleHarvestItems("jd", "京东", items);
                }
            });
        }
    }

    // ----- 拼多多 -----

    private void runPddSteps() {
        if (!"pdd".equals(overlayMode)) return;
        if (step == 0) {
            step = 1;
            webView.evaluateJavascript(OrderHarvester.SCROLL_BOTTOM, null);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    runPddSteps();
                }
            }, 1500);
        } else if (step == 1) {
            step = 2;
            webView.evaluateJavascript(OrderHarvester.SCROLL_BOTTOM, null);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    runPddSteps();
                }
            }, 1500);
        } else {
            step = 0;
            webView.evaluateJavascript(OrderHarvester.PDD_DISCOVER, new android.webkit.ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    handleHarvestResult("pdd", "拼多多", value);
                }
            });
        }
    }

    /** evaluateJavascript 返回的是 JSON 字符串字面量（带引号），需要先解一次 */
    private String decodeJsValue(String jsValue) {
        String raw = jsValue;
        try {
            if (raw != null && raw.startsWith("\"") && raw.endsWith("\"")) {
                Object decoded = Json.parse(raw);
                if (decoded instanceof String) raw = (String) decoded;
            }
        } catch (Throwable ignored) {
        }
        return raw == null ? "" : raw;
    }

    private void handleHarvestResult(String channelId, String channelLabel, String jsValue) {
        String raw = decodeJsValue(jsValue);
        List<PackageItem> items = OrderHarvester.parse(channelId, channelLabel, raw);
        handleHarvestItems(channelId, channelLabel, items);
    }

    private void handleHarvestItems(String channelId, String channelLabel, List<PackageItem> items) {
        if (items.isEmpty()) {
            overlayStatus.setText("没有提取到带运单号的订单，可返回列表页再点「完成并同步」");
            Toast.makeText(activity, "没有提取到订单，请确认已登录并打开订单列表", Toast.LENGTH_LONG).show();
            return;
        }
        int n = QingYiApp.get().applyHarvestedOrders(channelId, channelLabel, items);
        Toast.makeText(activity, channelLabel + " 提取到 " + n + " 条订单", Toast.LENGTH_SHORT).show();
        closeOverlay();
        rebuild();
    }

    // ----- 小米扫码授权 -----

    private void startXiaomiQr() {
        xiaomiPolling = false;
        handler.removeCallbacksAndMessages(null);
        xiaomiQrStatus.setText("正在生成二维码…");
        xiaomiQrStatus.setTextColor(Ui.ink2());
        QingYiApp.get().net.execute(new Runnable() {
            @Override
            public void run() {
                final XiaomiExpressClient.QrChallenge ch = XiaomiExpressClient.createQrChallenge();
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!"xiaomi".equals(overlayMode)) return;
                        if (!ch.ok) {
                            xiaomiQrStatus.setText("生成失败：" + ch.error);
                            xiaomiQrStatus.setTextColor(Ui.seal());
                            return;
                        }
                        xiaomiChallenge = ch;
                        try {
                            xiaomiQrImage.setImageBitmap(BitmapFactory.decodeByteArray(ch.qrPng, 0, ch.qrPng.length));
                        } catch (Throwable t) {
                            xiaomiQrStatus.setText("二维码图片解析失败");
                            xiaomiQrStatus.setTextColor(Ui.seal());
                            return;
                        }
                        xiaomiQrStatus.setText("请用手机扫码，并在手机上确认授权（约 5 分钟内有效）");
                        xiaomiQrStatus.setTextColor(Ui.ink2());
                        xiaomiPolling = true;
                        pollXiaomiOnce(ch);
                    }
                });
            }
        });
    }

    private void pollXiaomiOnce(final XiaomiExpressClient.QrChallenge ch) {
        if (!xiaomiPolling || !"xiaomi".equals(overlayMode)) return;
        QingYiApp.get().net.execute(new Runnable() {
            @Override
            public void run() {
                final XiaomiExpressClient.QrPoll r = XiaomiExpressClient.pollQr(ch);
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!xiaomiPolling || !"xiaomi".equals(overlayMode) || ch != xiaomiChallenge) return;
                        if ("CONFIRMED".equals(r.state)) {
                            xiaomiPolling = false;
                            xiaomiQrStatus.setText("已确认授权，请填写要查询的手机号");
                            xiaomiQrStatus.setTextColor(Ui.jade());
                            askXiaomiPhones(r.serviceToken, r.cUserId);
                        } else if ("EXPIRED".equals(r.state) || "CANCELED".equals(r.state)) {
                            xiaomiPolling = false;
                            xiaomiQrStatus.setText(r.message + "，请点「刷新二维码」");
                            xiaomiQrStatus.setTextColor(Ui.seal());
                        } else if ("ERROR".equals(r.state)) {
                            xiaomiPolling = false;
                            xiaomiQrStatus.setText(r.message + "，请点「刷新二维码」重试");
                            xiaomiQrStatus.setTextColor(Ui.seal());
                        } else {
                            handler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    pollXiaomiOnce(ch);
                                }
                            }, 1500);
                        }
                    }
                });
            }
        });
    }

    private void askXiaomiPhones(final String serviceToken, final String cUserId) {
        final Config cfg = QingYiApp.get().store.getConfig();
        final EditText phones = dialogField("逗号分隔，例如 13800001111,13900002222", cfg.xiaomiPhones, InputType.TYPE_CLASS_PHONE);
        LinearLayout box = Ui.column(activity);
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 8), Ui.dpi(activity, 20), 0);
        box.addView(Ui.text(activity, "要查询的手机号（小米快递按手机号聚合，可填多个）", 12, Ui.ink2(), false));
        box.addView(phones, Ui.matchWrap());
        new AlertDialog.Builder(activity)
                .setTitle("小米快递：填写手机号")
                .setView(box)
                .setPositiveButton("同步", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String ph = phones.getText().toString().trim();
                        xiaomiQrStatus.setText("正在同步小米快递…");
                        QingYiApp.get().xiaomiFinishQr(serviceToken, cUserId, ph, new QingYiApp.XiaomiLoginCallback() {
                            @Override
                            public void onDone(boolean ok, String message) {
                                Toast.makeText(activity, message, ok ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                                if (ok) {
                                    closeOverlay();
                                    rebuild();
                                } else {
                                    xiaomiQrStatus.setText(message);
                                    xiaomiQrStatus.setTextColor(Ui.seal());
                                }
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
