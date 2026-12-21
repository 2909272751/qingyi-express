package com.qingyi.express.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.R;
import com.qingyi.express.core.Model;
import com.qingyi.express.core.Model.AlertItem;

import java.util.ArrayList;
import java.util.List;

/** 状态提醒列表：揽收、派送、到站取件、签收、异常。 */
public class AlertsPage {
    public interface Host {
        void closeAlerts();
        void openDetail(String packageId);
    }

    private final Activity activity;
    private final Host host;
    private final LinearLayout root;
    private final LinearLayout content;

    public AlertsPage(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        root = Ui.column(activity);
        root.setBackgroundColor(Ui.bg());
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = Ui.row(activity);
        top.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 14), Ui.dpi(activity, 6));
        LinearLayout back = Ui.row(activity);
        back.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8));
        back.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        back.addView(Icons.view(activity, R.drawable.ic_back, Ui.ink(), 21));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.closeAlerts();
            }
        });
        top.addView(back);
        TextView title = Ui.text(activity, "状态提醒", 16, Ui.ink(), true);
        title.setPadding(Ui.dpi(activity, 4), 0, 0, 0);
        top.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView readAll = Ui.text(activity, "全部已读", 12.5f, Ui.jade(), true);
        readAll.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 7), Ui.dpi(activity, 10), Ui.dpi(activity, 7));
        readAll.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 12)));
        readAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                QingYiApp.get().markAlertsRead(new ArrayList<String>());
                rebuild();
            }
        });
        top.addView(readAll);
        root.addView(top);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(activity);
        content.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 4), Ui.dpi(activity, 14), Ui.dpi(activity, 24));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    }

    public View getView() {
        return root;
    }

    public void refresh() {
        rebuild();
    }

    private void rebuild() {
        content.removeAllViews();
        List<AlertItem> alerts = QingYiApp.get().store.alerts();
        if (alerts.isEmpty()) {
            LinearLayout box = Ui.column(activity);
            box.setGravity(Gravity.CENTER);
            box.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
            box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 36), Ui.dpi(activity, 20), Ui.dpi(activity, 36));
            box.addView(Icons.view(activity, R.drawable.ic_bell, Ui.ink3(), 30));
            TextView t = Ui.text(activity, "还没有状态提醒", 15, Ui.ink(), true);
            t.setPadding(0, Ui.dpi(activity, 12), 0, 0);
            box.addView(t);
            TextView h = Ui.text(activity, "包裹被揽收、开始派送、到站待取、签收或出现异常时，提醒会出现在这里。", 12.5f, Ui.ink2(), false);
            h.setGravity(Gravity.CENTER);
            h.setPadding(0, Ui.dpi(activity, 6), 0, 0);
            box.addView(h);
            content.addView(box);
            return;
        }
        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        card.setPadding(Ui.dpi(activity, 4), Ui.dpi(activity, 4), Ui.dpi(activity, 4), Ui.dpi(activity, 4));
        for (int i = 0; i < alerts.size(); i++) {
            final AlertItem a = alerts.get(i);
            Model.Status st = Model.Status.fromKey(a.toStatus);
            int[] sc = Ui.statusColors(st);
            LinearLayout row = Ui.row(activity);
            row.setGravity(Gravity.TOP);
            row.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 12), Ui.dpi(activity, 12), Ui.dpi(activity, 12));
            row.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 14)));
            LinearLayout iconBox = new LinearLayout(activity);
            iconBox.setGravity(Gravity.CENTER);
            iconBox.setBackground(Ui.round(sc[1], Ui.dp(activity, 12)));
            iconBox.addView(Icons.view(activity, iconOf(st), sc[0], 17));
            LinearLayout.LayoutParams ilp = Ui.lp(Ui.dpi(activity, 36), Ui.dpi(activity, 36));
            row.addView(iconBox, ilp);
            LinearLayout body = Ui.column(activity);
            body.setPadding(Ui.dpi(activity, 10), 0, 0, 0);
            LinearLayout l1 = Ui.row(activity);
            l1.addView(Ui.text(activity, a.carrierName, 13.5f, Ui.ink(), true));
            TextView b = Ui.text(activity, st.label, 10.5f, sc[0], true);
            b.setBackground(Ui.round(sc[1], Ui.dp(activity, 8)));
            b.setPadding(Ui.dpi(activity, 6), 1, Ui.dpi(activity, 6), 1);
            LinearLayout.LayoutParams blp = Ui.wrapWrap();
            blp.leftMargin = Ui.dpi(activity, 6);
            l1.addView(b, blp);
            if (!a.read) {
                View dot = new View(activity);
                dot.setBackground(Ui.oval(Ui.seal()));
                LinearLayout.LayoutParams dlp = Ui.lp(Ui.dpi(activity, 7), Ui.dpi(activity, 7));
                dlp.leftMargin = Ui.dpi(activity, 6);
                l1.addView(dot, dlp);
            }
            body.addView(l1);
            TextView tn = Ui.mono(activity, a.trackingNumber, 11.5f, Ui.ink2(), false);
            tn.setPadding(0, Ui.dpi(activity, 2), 0, 0);
            body.addView(tn);
            TextView ctx = Ui.text(activity, a.context.isEmpty() ? "状态更新为「" + a.toLabel + "」" : a.context, 12.5f, a.read ? Ui.ink2() : Ui.ink(), false);
            ctx.setPadding(0, Ui.dpi(activity, 3), 0, 0);
            ctx.setMaxLines(2);
            body.addView(ctx);
            TextView time = Ui.text(activity, a.createdAt, 11, Ui.ink3(), false);
            time.setPadding(0, Ui.dpi(activity, 3), 0, 0);
            body.addView(time);
            row.addView(body, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String> ids = new ArrayList<>();
                    ids.add(a.id);
                    QingYiApp.get().markAlertsRead(ids);
                    host.openDetail(a.packageId);
                }
            });
            card.addView(row);
            if (i < alerts.size() - 1) {
                View div = new View(activity);
                div.setBackgroundColor(Ui.line());
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
                dlp.leftMargin = Ui.dpi(activity, 58);
                card.addView(div, dlp);
            }
        }
        content.addView(card);
    }

    private int iconOf(Model.Status s) {
        if (s == Model.Status.DELIVERED) return R.drawable.ic_check;
        if (s == Model.Status.EXCEPTION || s == Model.Status.RETURNED) return R.drawable.ic_alert;
        if (s == Model.Status.PICKUP) return R.drawable.ic_store;
        return R.drawable.ic_truck;
    }
}
