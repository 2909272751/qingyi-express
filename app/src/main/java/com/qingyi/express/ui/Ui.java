package com.qingyi.express.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.qingyi.express.core.Model;

/** 视图与样式工具：浅色/深色两套主题色，圆角、水波纹、文字。 */
public final class Ui {
    private Ui() {
    }

    public static final int JADE = 0xFF0E5E4A;
    public static final int JADE_DARK = 0xFF3BB695;
    public static final int SEAL = 0xFFE0603F;
    public static final int SEAL_DARK = 0xFFF07A58;

    public static boolean dark = false;

    // 浅色
    public static final int L_BG = 0xFFF3F4EF;
    public static final int L_SURFACE = 0xFFFFFFFF;
    public static final int L_SURFACE2 = 0xFFF8F9F6;
    public static final int L_LINE = 0xFFDDE2DA;
    public static final int L_LINE_STRONG = 0xFFC9D1C6;
    public static final int L_INK = 0xFF16211C;
    public static final int L_INK2 = 0xFF44524B;
    public static final int L_INK3 = 0xFF7C8A82;
    public static final int L_JADE_SOFT = 0xFFE2F0EB;
    public static final int L_SEAL_SOFT = 0xFFFBEAE4;
    // 深色
    public static final int D_BG = 0xFF0F1512;
    public static final int D_SURFACE = 0xFF19231E;
    public static final int D_SURFACE2 = 0xFF1F2B25;
    public static final int D_LINE = 0xFF2A3832;
    public static final int D_LINE_STRONG = 0xFF3A4C44;
    public static final int D_INK = 0xFFE9EFE9;
    public static final int D_INK2 = 0xFFA9B8B0;
    public static final int D_INK3 = 0xFF74857C;
    public static final int D_JADE_SOFT = 0xFF143029;
    public static final int D_SEAL_SOFT = 0xFF3A2018;

    public static int bg() { return dark ? D_BG : L_BG; }
    public static int surface() { return dark ? D_SURFACE : L_SURFACE; }
    public static int surface2() { return dark ? D_SURFACE2 : L_SURFACE2; }
    public static int line() { return dark ? D_LINE : L_LINE; }
    public static int lineStrong() { return dark ? D_LINE_STRONG : L_LINE_STRONG; }
    public static int ink() { return dark ? D_INK : L_INK; }
    public static int ink2() { return dark ? D_INK2 : L_INK2; }
    public static int ink3() { return dark ? D_INK3 : L_INK3; }
    public static int jade() { return dark ? JADE_DARK : JADE; }
    public static int jadeSoft() { return dark ? D_JADE_SOFT : L_JADE_SOFT; }
    public static int seal() { return dark ? SEAL_DARK : SEAL; }
    public static int sealSoft() { return dark ? D_SEAL_SOFT : L_SEAL_SOFT; }

    public static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static int dpi(Context c, float v) {
        return Math.round(dp(c, v));
    }

    public static int sp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable stroke(int fill, int strokeColor, float strokePx, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        d.setStroke(Math.max(1, Math.round(strokePx)), strokeColor);
        return d;
    }

    public static GradientDrawable oval(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    public static GradientDrawable circleStroke(int fill, int strokeColor, float strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        d.setStroke(Math.max(1, Math.round(strokePx)), strokeColor);
        return d;
    }

    public static Drawable ripple(Drawable content, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    public static Drawable rippleRound(int fill, float radiusPx) {
        return ripple(round(fill, radiusPx), 0x1F000000);
    }

    public static TextView text(Context c, String value, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        tv.setIncludeFontPadding(false);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLineSpacing(0, 1.15f);
        return tv;
    }

    public static TextView mono(Context c, String value, float sizeSp, int color, boolean bold) {
        TextView tv = text(c, value, sizeSp, color, bold);
        tv.setTypeface(Typeface.create("monospace", bold ? Typeface.BOLD : Typeface.NORMAL));
        return tv;
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(android.view.Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static void margins(View v, int l, int t, int r, int b) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p == null) {
            // 视图尚未加入父容器时没有 LayoutParams，先给一个默认的
            p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        if (p instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) p).setMargins(l, t, r, b);
        }
        v.setLayoutParams(p);
    }

    /** 状态色（前景、背景、描边、圆点） */
    public static int[] statusColors(Model.Status s) {
        switch (s) {
            case PICKED_UP: return new int[]{0xFF2563A8, dark ? 0xFF16283D : 0xFFE8F0FA, 0xFF9DBBDD, 0xFF3B82C4};
            case IN_TRANSIT: return new int[]{jade(), jadeSoft(), dark ? 0xFF24594B : 0xFFB7D6CC, jade()};
            case OUT_FOR_DELIVERY: return new int[]{dark ? 0xFFF0A040 : 0xFFA85A08, dark ? 0xFF3A2A12 : 0xFFFCEEDC, 0xFFE0B070, 0xFFE08A1E};
            case PICKUP: return new int[]{dark ? 0xFFF0A040 : 0xFFA85A08, dark ? 0xFF3A2A12 : 0xFFFCEEDC, 0xFFE0B070, 0xFFE08A1E};
            case DELIVERED: return new int[]{jade(), jadeSoft(), dark ? 0xFF24594B : 0xFFB7D6CC, jade()};
            case EXCEPTION: return new int[]{seal(), sealSoft(), dark ? 0xFF6B3A2C : 0xFFF3C4B4, seal()};
            case RETURNED: return new int[]{0xFFA855C8, dark ? 0xFF2E1D38 : 0xFFF1E4F7, 0xFFD0A6E0, 0xFFA855C8};
            default: return new int[]{ink2(), surface2(), line(), ink3()};
        }
    }

    public static boolean isApiM() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M;
    }
}
