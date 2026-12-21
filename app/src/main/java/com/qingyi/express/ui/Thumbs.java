package com.qingyi.express.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.qingyi.express.core.Http;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 商品缩略图加载器：内存 LRU 缓存 + 并发下载（最多 3 线程），
 * 给列表/详情里的 ImageView 绑定图片 URL；加载中/失败时显示占位（承运商首字标）。
 */
public final class Thumbs {
    private Thumbs() {
    }

    private static final int MAX = 96;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(MAX);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 占位视图：承运商首字标（无图片或加载失败时显示） */
    public static TextView placeholder(android.content.Context c, String carrierName, int color, int sizeDp) {
        String ch = firstChar(carrierName);
        TextView mark = Ui.text(c, ch, Math.round(sizeDp * 0.42f), 0xFFFFFFFF, true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(Ui.round(color, Ui.dp(c, 12)));
        return mark;
    }

    private static String firstChar(String name) {
        if (name == null || name.isEmpty()) return "?";
        String n = name.replace("速运", "").replace("速递", "").replace("快递", "").replace("物流", "").replace("快运", "").replace("国际", "").replace("包裹", "");
        return n.isEmpty() ? name.substring(0, 1) : n.substring(0, 1);
    }

    /** 绑定图片：url 为空时直接显示占位；有缓存立即显示；否则异步加载后替换 */
    public static void bind(final ImageView iv, final TextView placeholder, final String url) {
        iv.setTag(url == null ? "" : url);
        if (url == null || url.isEmpty()) {
            iv.setVisibility(ImageView.GONE);
            placeholder.setVisibility(TextView.VISIBLE);
            return;
        }
        Bitmap cached = CACHE.get(url);
        if (cached != null) {
            iv.setImageBitmap(cached);
            iv.setVisibility(ImageView.VISIBLE);
            placeholder.setVisibility(TextView.GONE);
            return;
        }
        iv.setVisibility(ImageView.GONE);
        placeholder.setVisibility(TextView.VISIBLE);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bmp = fetch(url);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!url.equals(iv.getTag())) return;
                        if (bmp != null) {
                            iv.setImageBitmap(bmp);
                            iv.setVisibility(ImageView.VISIBLE);
                            placeholder.setVisibility(TextView.GONE);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap fetch(String url) {
        try {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Referer", refererFor(url));
            Http.Response resp = Http.get(url, h, 8000);
            if (resp.code != 200 || resp.raw == null || resp.raw.length == 0) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(resp.raw, 0, resp.raw.length, opts);
            int sample = 1;
            int maxSide = Math.max(opts.outWidth, opts.outHeight);
            while (maxSide / sample > 320) sample *= 2;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeByteArray(resp.raw, 0, resp.raw.length, opts);
            if (bmp != null) CACHE.put(url, bmp);
            return bmp;
        } catch (IOException e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String refererFor(String url) {
        if (url.contains("alicdn.com") || url.contains("taobao.com") || url.contains("tmall.com")) return "https://www.taobao.com/";
        if (url.contains("360buyimg.com") || url.contains("jd.com")) return "https://www.jd.com/";
        if (url.contains("yangkeduo.com") || url.contains("pinduoduo.com")) return "https://mobile.yangkeduo.com/";
        if (url.contains("miui.com") || url.contains("mi.com")) return "https://www.mi.com/";
        return "";
    }

    /** 给 ImageView 套一个圆角裁剪背景（简单：设置 padding + clipToOutline） */
    public static void round(ImageView iv, float radiusDp) {
        iv.setClipToOutline(true);
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xFFEEEEEE);
        d.setCornerRadius(Ui.dp(iv.getContext(), radiusDp));
        iv.setBackground(d);
    }
}
