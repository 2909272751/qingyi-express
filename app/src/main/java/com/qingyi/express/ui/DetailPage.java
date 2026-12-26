package com.qingyi.express.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.qingyi.express.QingYiApp;
import com.qingyi.express.R;
import com.qingyi.express.core.Carriers;
import com.qingyi.express.core.Model;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.Model.TrackEvent;

import java.util.List;

/** 包裹详情：状态卡、操作、驿站/取件码、物流时间线。 */
public class DetailPage {
    public interface Host {
        void closeDetail();
        void refreshHome();
    }

    private final Activity activity;
    private final Host host;
    private final LinearLayout root;
    private final ScrollView scroll;
    private final LinearLayout content;
    private String packageId;
    private boolean loading;

    public DetailPage(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        root = Ui.column(activity);
        root.setBackgroundColor(Ui.bg());
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶栏
        LinearLayout top = Ui.row(activity);
        top.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 10), Ui.dpi(activity, 14), Ui.dpi(activity, 6));
        LinearLayout back = Ui.row(activity);
        back.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8), Ui.dpi(activity, 8));
        back.setBackground(Ui.rippleRound(0x00000000, Ui.dp(activity, 12)));
        back.addView(Icons.view(activity, R.drawable.ic_back, Ui.ink(), 21));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.closeDetail();
            }
        });
        top.addView(back);
        TextView title = Ui.text(activity, "包裹详情", 16, Ui.ink(), true);
        title.setPadding(Ui.dpi(activity, 4), 0, 0, 0);
        top.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView refresh = Ui.text(activity, "刷新", 12.5f, Ui.jade(), true);
        refresh.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 7), Ui.dpi(activity, 12), Ui.dpi(activity, 7));
        refresh.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 12)));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doRefresh();
            }
        });
        top.addView(refresh);
        root.addView(top);

        scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(activity);
        content.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 4), Ui.dpi(activity, 14), Ui.dpi(activity, 30));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    }

    public View getView() {
        return root;
    }

    public void bind(String id) {
        this.packageId = id;
        rebuild();
    }

    public void refresh() {
        rebuild();
    }

    private void rebuild() {
        content.removeAllViews();
        QingYiApp app = QingYiApp.get();
        PackageItem p = packageId == null ? null : app.store.byId(packageId);
        if (p == null) {
            TextView t = Ui.text(activity, "包裹不存在或已删除", 14, Ui.ink2(), false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dpi(activity, 60), 0, 0);
            content.addView(t);
            return;
        }
        int[] sc = Ui.statusColors(p.status);
        Model.Carrier carrier = Carriers.byCode(p.carrierCode);

        // ---- 头部 ----
        LinearLayout head = Ui.row(activity);
        head.setPadding(Ui.dpi(activity, 4), Ui.dpi(activity, 6), Ui.dpi(activity, 4), Ui.dpi(activity, 10));
        int markColor = carrier != null ? carrier.color : 0xFF0E5E4A;
        FrameLayout thumbBox = new FrameLayout(activity);
        TextView mark = Ui.text(activity, firstChar(p.carrierName), 19, 0xFFFFFFFF, true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(Ui.round(markColor, Ui.dp(activity, 14)));
        thumbBox.addView(mark, new FrameLayout.LayoutParams(Ui.dpi(activity, 54), Ui.dpi(activity, 54)));
        ImageView thumb = new ImageView(activity);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Thumbs.round(thumb, 14);
        thumbBox.addView(thumb, new FrameLayout.LayoutParams(Ui.dpi(activity, 54), Ui.dpi(activity, 54)));
        Thumbs.bind(thumb, mark, p.imageUrl);
        head.addView(thumbBox, Ui.lp(Ui.dpi(activity, 54), Ui.dpi(activity, 54)));
        LinearLayout hc = Ui.column(activity);
        hc.setPadding(Ui.dpi(activity, 12), 0, 0, 0);
        LinearLayout hr = Ui.row(activity);
        hr.addView(Ui.text(activity, p.carrierName, 18, Ui.ink(), true));
        TextView badge = Ui.text(activity, p.status.label, 11, sc[0], true);
        badge.setBackground(Ui.stroke(sc[1], sc[2], 1, Ui.dp(activity, 20)));
        badge.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 3), Ui.dpi(activity, 8), Ui.dpi(activity, 3));
        LinearLayout.LayoutParams blp = Ui.wrapWrap();
        blp.leftMargin = Ui.dpi(activity, 8);
        hr.addView(badge, blp);
        hc.addView(hr);
        LinearLayout numRow = Ui.row(activity);
        numRow.setPadding(0, Ui.dpi(activity, 5), 0, 0);
        numRow.addView(Ui.mono(activity, p.trackingNumber, 13.5f, Ui.ink2(), true));
        TextView copy = Ui.text(activity, "复制", 11.5f, Ui.jade(), true);
        copy.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 4), Ui.dpi(activity, 8), Ui.dpi(activity, 4));
        copy.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 8)));
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("tracking", p.trackingNumber));
                    Toast.makeText(activity, "单号已复制", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams clp = Ui.wrapWrap();
        clp.leftMargin = Ui.dpi(activity, 8);
        numRow.addView(copy, clp);
        hc.addView(numRow);
        head.addView(hc, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(head);

        // ---- 状态卡 ----
        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.stroke(sc[1], sc[2], 1, Ui.dp(activity, 18)));
        card.setPadding(Ui.dpi(activity, 16), Ui.dpi(activity, 14), Ui.dpi(activity, 16), Ui.dpi(activity, 14));
        LinearLayout st = Ui.row(activity);
        View dot = new View(activity);
        dot.setBackground(Ui.oval(sc[3]));
        st.addView(dot, Ui.lp(Ui.dpi(activity, 8), Ui.dpi(activity, 8)));
        TextView stv = Ui.text(activity, p.status.label + (p.isPickup() && !p.pickupCode.isEmpty() ? " · 取件码 " + p.pickupCode : ""), 13.5f, sc[0], true);
        stv.setPadding(Ui.dpi(activity, 7), 0, 0, 0);
        st.addView(stv);
        card.addView(st);
        TrackEvent latest = p.latestEvent();
        TextView ctx = Ui.text(activity, latest != null ? latest.context : (p.lastError.isEmpty() ? "暂无物流信息，点击右上角刷新重试" : p.lastError), 14, Ui.ink(), false);
        ctx.setPadding(0, Ui.dpi(activity, 8), 0, 0);
        ctx.setLineSpacing(0, 1.25f);
        card.addView(ctx);
        String eta = QingYiApp.estimateEta(p);
        if (!eta.isEmpty()) {
            TextView et = Ui.text(activity, "⏱ " + eta + "（仅供参考）", 12, Ui.ink2(), false);
            et.setPadding(0, Ui.dpi(activity, 6), 0, 0);
            card.addView(et);
        }
        if (latest != null) {
            TextView time = Ui.mono(activity, latest.time, 12, Ui.ink2(), false);
            time.setPadding(0, Ui.dpi(activity, 6), 0, 0);
            card.addView(time);
        }
        if (!p.lastError.isEmpty() && latest != null) {
            TextView err = Ui.text(activity, "最近一次刷新提示：" + p.lastError, 12, Ui.seal(), false);
            err.setPadding(0, Ui.dpi(activity, 6), 0, 0);
            card.addView(err);
        }
        content.addView(card);

        // ---- 商品信息 ----
        if (!p.title.isEmpty() || !p.imageUrl.isEmpty()) {
            LinearLayout goods = Ui.row(activity);
            goods.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
            goods.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 12), Ui.dpi(activity, 14), Ui.dpi(activity, 12));
            Ui.margins(goods, 0, Ui.dpi(activity, 10), 0, 0);
            if (!p.imageUrl.isEmpty()) {
                FrameLayout gb = new FrameLayout(activity);
                TextView gph = Ui.text(activity, "📦", 20, Ui.ink3(), false);
                gph.setGravity(Gravity.CENTER);
                gph.setBackground(Ui.round(Ui.surface2(), Ui.dp(activity, 12)));
                gb.addView(gph, new FrameLayout.LayoutParams(Ui.dpi(activity, 64), Ui.dpi(activity, 64)));
                ImageView gim = new ImageView(activity);
                gim.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Thumbs.round(gim, 12);
                gb.addView(gim, new FrameLayout.LayoutParams(Ui.dpi(activity, 64), Ui.dpi(activity, 64)));
                Thumbs.bind(gim, gph, p.imageUrl);
                LinearLayout.LayoutParams glp = Ui.lp(Ui.dpi(activity, 64), Ui.dpi(activity, 64));
                glp.rightMargin = Ui.dpi(activity, 12);
                goods.addView(gb, glp);
            }
            LinearLayout gcol = Ui.column(activity);
            gcol.addView(Ui.text(activity, "商品", 11.5f, Ui.ink3(), false));
            TextView gt = Ui.text(activity, p.title.isEmpty() ? "未识别到商品名" : p.title, 13.5f, Ui.ink(), true);
            gt.setLineSpacing(0, 1.2f);
            gt.setPadding(0, Ui.dpi(activity, 3), 0, 0);
            gcol.addView(gt);
            goods.addView(gcol, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            content.addView(goods);
        }

        // ---- 待取件：取件码 / 驿站 ----
        if (p.isPickup() || !p.pickupCode.isEmpty() || !p.stationName.isEmpty()) {
            content.addView(buildPickupCard(p));
        }

        // ---- 操作行 ----
        LinearLayout ops = Ui.row(activity);
        ops.setPadding(0, Ui.dpi(activity, 12), 0, Ui.dpi(activity, 4));
        ops.addView(opButton(p.starred ? R.drawable.ic_star_filled : R.drawable.ic_star, p.starred ? "已星标" : "星标", p.starred ? Ui.seal() : Ui.ink2(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                QingYiApp.get().store.updateMeta(p.id, !p.starred, null, null, null, null, null);
                rebuild();
                host.refreshHome();
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ops.addView(opButton(R.drawable.ic_edit, "备注", Ui.ink2(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editRemark(p);
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ops.addView(opButton(R.drawable.ic_archive, p.archived ? "取消归档" : "归档", Ui.ink2(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                QingYiApp.get().store.updateMeta(p.id, null, !p.archived, null, null, null, null);
                Toast.makeText(activity, p.archived ? "已取消归档" : "已归档", Toast.LENGTH_SHORT).show();
                host.closeDetail();
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ops.addView(opButton(R.drawable.ic_trash, "删除", Ui.seal(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDelete(p);
            }
        }), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(ops);

        // ---- 手动标记已取件/已签收（兜底：渠道没给终态时用户可自己确认） ----
        if (p.status != Status.DELIVERED && p.status != Status.RETURNED) {
            LinearLayout doneRow = Ui.row(activity);
            doneRow.setPadding(0, Ui.dpi(activity, 10), 0, 0);
            TextView done = Ui.text(activity, "✓ 已取件 / 已签收（不再提醒）", 13, 0xFFFFFFFF, true);
            done.setGravity(Gravity.CENTER);
            done.setPadding(0, Ui.dpi(activity, 11), 0, Ui.dpi(activity, 11));
            done.setBackground(Ui.rippleRound(Ui.jade(), Ui.dp(activity, 14)));
            done.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmPickedUp(p);
                }
            });
            doneRow.addView(done, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            content.addView(doneRow);
        }

        // ---- 联系快递 ----
        if (carrier != null && ((carrier.phone != null && !carrier.phone.isEmpty()) || (carrier.site != null && !carrier.site.isEmpty()))) {
            LinearLayout links = Ui.row(activity);
            links.setPadding(0, Ui.dpi(activity, 4), 0, Ui.dpi(activity, 2));
            if (carrier.phone != null && !carrier.phone.isEmpty()) {
                TextView call = Ui.text(activity, "☎ 客服 " + carrier.phone, 12.5f, Ui.ink2(), false);
                call.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 8), Ui.dpi(activity, 12), Ui.dpi(activity, 8));
                call.setBackground(Ui.rippleRound(Ui.surface(), Ui.dp(activity, 12)));
                call.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            activity.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + carrier.phone)));
                        } catch (Throwable ignored) {
                        }
                    }
                });
                links.addView(call);
            }
            if (carrier.site != null && !carrier.site.isEmpty()) {
                TextView site = Ui.text(activity, "↗ 官网查询", 12.5f, Ui.ink2(), false);
                site.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 8), Ui.dpi(activity, 12), Ui.dpi(activity, 8));
                site.setBackground(Ui.rippleRound(Ui.surface(), Ui.dp(activity, 12)));
                site.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(carrier.site)));
                        } catch (Throwable ignored) {
                        }
                    }
                });
                LinearLayout.LayoutParams slp = Ui.wrapWrap();
                slp.leftMargin = Ui.dpi(activity, 8);
                links.addView(site, slp);
            }
            content.addView(links);
        }

        // ---- 信息卡 ----
        LinearLayout info = Ui.column(activity);
        info.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 16)));
        info.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 12), Ui.dpi(activity, 14), Ui.dpi(activity, 12));
        Ui.margins(info, 0, Ui.dpi(activity, 12), 0, 0);
        info.addView(infoRow("数据来源", p.sourceLabel.isEmpty() ? "—" : p.sourceLabel + (p.accountLabel.isEmpty() ? "" : " · " + p.accountLabel)));
        info.addView(infoRow("最近更新", p.fetchedAt.isEmpty() ? "尚未成功查询" : p.fetchedAt));
        info.addView(infoRow("添加时间", p.createdAt));
        if (!p.title.isEmpty()) info.addView(infoRow("商品", p.title));
        if (!p.remark.isEmpty()) info.addView(infoRow("备注", p.remark));
        if (p.phoneTail != null && !p.phoneTail.isEmpty()) info.addView(infoRow("手机尾号", "****" + p.phoneTail));
        if (p.demo) info.addView(infoRow("提示", "演示数据，以 DEMO 开头的单号会生成本地模拟轨迹"));
        content.addView(info);

        // ---- 时间线 ----
        content.addView(buildTimeline(p));
    }

    private void confirmPickedUp(final PackageItem p) {
        new android.app.AlertDialog.Builder(activity)
                .setTitle("标记为已取件 / 已签收？")
                .setMessage("将清掉取件码并停止后续提醒，之后渠道同步也不会再把它拉回待取件。")
                .setPositiveButton("确认", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        QingYiApp.get().store.markPickedUp(p.trackingNumber, "已手动确认取件");
                        QingYiApp.get().notifyDataChanged();
                        Toast.makeText(activity, "已标记为已签收", Toast.LENGTH_SHORT).show();
                        rebuild();
                        host.refreshHome();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private View buildPickupCard(final PackageItem p) {
        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 18)));
        card.setPadding(Ui.dpi(activity, 16), Ui.dpi(activity, 14), Ui.dpi(activity, 16), Ui.dpi(activity, 14));
        Ui.margins(card, 0, Ui.dpi(activity, 10), 0, 0);
        if (!p.pickupCode.isEmpty()) {
            LinearLayout row = Ui.row(activity);
            row.addView(Ui.text(activity, "取件码", 12.5f, Ui.ink3(), false));
            TextView code = Ui.mono(activity, p.pickupCode, 24, Ui.seal(), true);
            code.setPadding(Ui.dpi(activity, 10), 0, 0, 0);
            row.addView(code, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView copy = Ui.text(activity, "复制", 12.5f, Ui.jade(), true);
            copy.setPadding(Ui.dpi(activity, 12), Ui.dpi(activity, 7), Ui.dpi(activity, 12), Ui.dpi(activity, 7));
            copy.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 10)));
            copy.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("pickup", p.pickupCode));
                        Toast.makeText(activity, "取件码已复制", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            row.addView(copy);
            card.addView(row);
        } else if ("needSms".equals(p.pickupCodeState)) {
            card.addView(Ui.text(activity, "该驿站需要短信验证，请在菜鸟 App 内验证一次后重新同步", 12.5f, Ui.seal(), false));
        } else if ("openBox".equals(p.pickupCodeState)) {
            card.addView(Ui.text(activity, "柜机/门禁站无数字取件码：到站用 App 扫码或凭身份码开箱", 12.5f, Ui.seal(), false));
        }
        if (!p.stationName.isEmpty()) {
            TextView sn = Ui.text(activity, "▍" + p.stationName, 14, Ui.ink(), true);
            sn.setPadding(0, Ui.dpi(activity, 10), 0, 0);
            card.addView(sn);
        }
        if (!p.stationPhone.isEmpty() || !p.stationHours.isEmpty()) {
            LinearLayout row = Ui.row(activity);
            row.setPadding(0, Ui.dpi(activity, 6), 0, 0);
            if (!p.stationPhone.isEmpty()) {
                TextView call = Ui.text(activity, "☎ " + p.stationPhone, 12.5f, Ui.jade(), true);
                call.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 6), Ui.dpi(activity, 10), Ui.dpi(activity, 6));
                call.setBackground(Ui.rippleRound(Ui.jadeSoft(), Ui.dp(activity, 10)));
                call.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            activity.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + p.stationPhone)));
                        } catch (Throwable ignored) {
                        }
                    }
                });
                row.addView(call);
            }
            if (!p.stationHours.isEmpty()) {
                TextView h = Ui.text(activity, "营业 " + p.stationHours, 11.5f, Ui.ink2(), false);
                h.setPadding(Ui.dpi(activity, 10), 0, 0, 0);
                row.addView(h);
            }
            card.addView(row);
        }
        return card;
    }

    private View buildTimeline(PackageItem p) {
        LinearLayout box = Ui.column(activity);
        box.setPadding(0, Ui.dpi(activity, 16), 0, 0);
        LinearLayout head = Ui.row(activity);
        head.addView(Ui.text(activity, "物流轨迹", 14, Ui.ink(), true), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(Ui.text(activity, "共 " + p.events.size() + " 条", 12, Ui.ink3(), false));
        head.setPadding(Ui.dpi(activity, 4), 0, Ui.dpi(activity, 4), Ui.dpi(activity, 8));
        box.addView(head);
        if (p.events.isEmpty()) {
            LinearLayout empty = Ui.column(activity);
            empty.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 16)));
            empty.setPadding(Ui.dpi(activity, 16), Ui.dpi(activity, 18), Ui.dpi(activity, 16), Ui.dpi(activity, 18));
            empty.addView(Ui.text(activity, "暂无物流轨迹", 13.5f, Ui.ink(), true));
            TextView h = Ui.text(activity, p.lastError.isEmpty() ? "快递公司可能尚未揽收，稍后点击右上角“刷新”再试。" : p.lastError, 12.5f, Ui.ink2(), false);
            h.setPadding(0, Ui.dpi(activity, 4), 0, 0);
            empty.addView(h);
            box.addView(empty);
            return box;
        }
        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.round(Ui.surface(), Ui.dp(activity, 16)));
        card.setPadding(Ui.dpi(activity, 14), Ui.dpi(activity, 8), Ui.dpi(activity, 14), Ui.dpi(activity, 8));
        int total = p.events.size();
        String lastDay = "";
        for (int i = 0; i < total; i++) {
            TrackEvent e = p.events.get(i);
            boolean isLatest = i == 0;
            String day = dayOf(e.time);
            if (!day.equals(lastDay)) {
                lastDay = day;
                TextView dt = Ui.text(activity, day, 11.5f, Ui.ink2(), true);
                dt.setBackground(Ui.stroke(Ui.surface2(), Ui.line(), 1, Ui.dp(activity, 8)));
                dt.setPadding(Ui.dpi(activity, 8), Ui.dpi(activity, 3), Ui.dpi(activity, 8), Ui.dpi(activity, 3));
                LinearLayout.LayoutParams dlp = Ui.wrapWrap();
                dlp.topMargin = Ui.dpi(activity, 8);
                dlp.bottomMargin = Ui.dpi(activity, 4);
                card.addView(dt, dlp);
            }
            LinearLayout row = Ui.row(activity);
            row.setGravity(Gravity.TOP);
            row.setPadding(0, Ui.dpi(activity, 6), 0, Ui.dpi(activity, 6));
            // 节点
            LinearLayout nodeCol = Ui.column(activity);
            nodeCol.setGravity(Gravity.CENTER_HORIZONTAL);
            View dot = new View(activity);
            int dotColor = isLatest ? (e.status != null ? Ui.statusColors(e.status)[3] : Ui.jade()) : Ui.lineStrong();
            int dotPx = Ui.dpi(activity, isLatest ? 10 : 7);
            dot.setBackground(Ui.oval(dotColor));
            nodeCol.addView(dot, Ui.lp(dotPx, dotPx));
            if (i < total - 1) {
                View line = new View(activity);
                line.setBackgroundColor(Ui.line());
                LinearLayout.LayoutParams llp = Ui.lp(1, 0, 1);
                llp.topMargin = Ui.dpi(activity, 4);
                nodeCol.addView(line, llp);
            }
            LinearLayout.LayoutParams nlp = Ui.lp(Ui.dpi(activity, 22), ViewGroup.LayoutParams.MATCH_PARENT);
            nlp.topMargin = Ui.dpi(activity, isLatest ? 2 : 4);
            row.addView(nodeCol, nlp);
            // 内容
            LinearLayout body = Ui.column(activity);
            body.setPadding(Ui.dpi(activity, 6), 0, 0, Ui.dpi(activity, isLatest ? 4 : 2));
            TextView c = Ui.text(activity, e.context, 13.5f, isLatest ? Ui.ink() : Ui.ink2(), isLatest);
            c.setLineSpacing(0, 1.25f);
            body.addView(c);
            String meta = e.time == null ? "" : e.time.substring(Math.min(11, e.time.length()));
            if (e.location != null && !e.location.isEmpty()) meta += "  ·  " + e.location;
            if (isLatest) meta += "  ·  最新";
            TextView mt = Ui.mono(activity, meta, 11.5f, Ui.ink3(), false);
            mt.setPadding(0, Ui.dpi(activity, 3), 0, 0);
            body.addView(mt);
            row.addView(body, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            card.addView(row);
        }
        box.addView(card);
        return box;
    }

    private View infoRow(String k, String v) {
        LinearLayout row = Ui.row(activity);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, Ui.dpi(activity, 5), 0, Ui.dpi(activity, 5));
        TextView kt = Ui.text(activity, k, 12.5f, Ui.ink3(), false);
        kt.setWidth(Ui.dpi(activity, 72));
        row.addView(kt);
        TextView vt = Ui.text(activity, v, 12.5f, Ui.ink(), false);
        row.addView(vt, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private View opButton(int icon, String label, int color, View.OnClickListener l) {
        LinearLayout box = Ui.column(activity);
        box.setGravity(Gravity.CENTER);
        box.setPadding(0, Ui.dpi(activity, 8), 0, Ui.dpi(activity, 8));
        box.setBackground(Ui.rippleRound(Ui.surface(), Ui.dp(activity, 14)));
        box.addView(Icons.view(activity, icon, color, 19));
        TextView tv = Ui.text(activity, label, 11.5f, color, false);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, Ui.dpi(activity, 4), 0, 0);
        box.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.setOnClickListener(l);
        LinearLayout.LayoutParams lp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.leftMargin = Ui.dpi(activity, 3);
        lp.rightMargin = Ui.dpi(activity, 3);
        box.setLayoutParams(lp);
        return box;
    }

    private void doRefresh() {
        final QingYiApp app = QingYiApp.get();
        final PackageItem p = packageId == null ? null : app.store.byId(packageId);
        if (p == null || loading) return;
        loading = true;
        Toast.makeText(activity, "正在刷新…", Toast.LENGTH_SHORT).show();
        app.refreshOne(p, new QingYiApp.Callback<PackageItem>() {
            @Override
            public void onDone(PackageItem result, String error) {
                loading = false;
                rebuild();
                host.refreshHome();
                if (error != null && !error.isEmpty()) Toast.makeText(activity, error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void editRemark(final PackageItem p) {
        LinearLayout box = Ui.column(activity);
        box.setPadding(Ui.dpi(activity, 20), Ui.dpi(activity, 8), Ui.dpi(activity, 20), 0);
        box.addView(Ui.text(activity, "备注", 12, Ui.ink2(), false));
        final EditText input = new EditText(activity);
        input.setText(p.remark);
        input.setHint("给包裹起个名字，例如：给妈妈的礼物");
        input.setSingleLine(true);
        input.setTextColor(0xFF16211C);
        input.setHintTextColor(0xFF7C8A82);
        input.setBackground(Ui.stroke(0xFFFFFFFF, 0xFFDDE2DA, 1, Ui.dp(activity, 10)));
        input.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        box.addView(input, Ui.matchWrap());
        TextView tl = Ui.text(activity, "手机号后 4 位（顺丰 / 中通等需要尾号校验的快递用）", 12, Ui.ink2(), false);
        tl.setPadding(0, Ui.dpi(activity, 12), 0, 0);
        box.addView(tl);
        final EditText tail = new EditText(activity);
        tail.setText(p.phoneTail);
        tail.setHint("例如 1234");
        tail.setSingleLine(true);
        tail.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        tail.setTextColor(0xFF16211C);
        tail.setHintTextColor(0xFF7C8A82);
        tail.setBackground(Ui.stroke(0xFFFFFFFF, 0xFFDDE2DA, 1, Ui.dp(activity, 10)));
        tail.setPadding(Ui.dpi(activity, 10), Ui.dpi(activity, 9), Ui.dpi(activity, 10), Ui.dpi(activity, 9));
        box.addView(tail, Ui.matchWrap());
        new AlertDialog.Builder(activity)
                .setTitle("备注与手机尾号")
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String t = tail.getText().toString().replaceAll("\\D", "");
                        if (t.length() > 4) t = t.substring(t.length() - 4);
                        QingYiApp.get().store.updateMeta(p.id, null, null, input.getText().toString().trim(), t, null, null);
                        rebuild();
                        host.refreshHome();
                        if (!t.isEmpty()) {
                            // 填了尾号：立即按新尾号重查一次（顺丰等需要尾号校验）
                            QingYiApp.get().refreshOne(QingYiApp.get().store.byId(p.id), new QingYiApp.Callback<PackageItem>() {
                                @Override
                                public void onDone(PackageItem result, String error) {
                                    rebuild();
                                    host.refreshHome();
                                }
                            });
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDelete(final PackageItem p) {
        new AlertDialog.Builder(activity)
                .setTitle("删除包裹")
                .setMessage("确定删除 " + p.trackingNumber + " 吗？物流轨迹和提醒记录将一并移除" + (p.fromCainiao ? "（菜鸟同步不会再次拉回）。" : "。"))
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        QingYiApp.get().store.delete(p.id);
                        Toast.makeText(activity, "已删除", Toast.LENGTH_SHORT).show();
                        host.closeDetail();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static String dayOf(String time) {
        if (time == null || time.length() < 10) return "未知日期";
        String d = time.substring(0, 10);
        String today = com.qingyi.express.core.Store.nowIso().substring(0, 10);
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.add(java.util.Calendar.DAY_OF_YEAR, -1);
        String yesterday = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(c.getTime());
        if (d.equals(today)) return "今天";
        if (d.equals(yesterday)) return "昨天";
        return d.substring(5);
    }

    private static String firstChar(String name) {
        if (name == null || name.isEmpty()) return "?";
        String n = name.replace("速运", "").replace("速递", "").replace("快递", "").replace("物流", "").replace("快运", "").replace("国际", "").replace("包裹", "");
        return n.isEmpty() ? name.substring(0, 1) : n.substring(0, 1);
    }
}
