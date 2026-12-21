package com.qingyi.express.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

import androidx.core.content.ContextCompat;

import com.qingyi.express.R;

/** 矢量图标着色与尺寸工具。 */
public final class Icons {
    private Icons() {
    }

    public static Drawable get(Context c, int resId, int color) {
        Drawable d = ContextCompat.getDrawable(c, resId);
        if (d == null) return null;
        Drawable m = d.mutate();
        m.setTint(color);
        return m;
    }

    public static ImageView view(Context c, int resId, int color, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageDrawable(get(c, resId, color));
        int px = Ui.dpi(c, sizeDp);
        iv.setLayoutParams(Ui.lp(px, px));
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return iv;
    }
}
