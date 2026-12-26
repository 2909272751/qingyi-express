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

import android.content.Context;

import com.qingyi.express.core.Mtop;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 商品缩略图加载器：内存 LRU 缓存 + 并发下载（最多 3 线程），
 * 给列表/详情里的 ImageView 绑定图片 URL；加载中/失败时显示占位（承运商首字标）。
 */
public final class Thumbs {
    private Thumbs() {
    }

    private static final int MAX = 128;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(MAX);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> INFLIGHT = Collections.synchronizedSet(new HashSet<String>());
    /** 失败 URL 负缓存（5 分钟内不重试，省流量/省电） */
    private static final Map<String, Long> FAILED = Collections.synchronizedMap(new LinkedHashMap<String, Long>());
    /** 同一 URL 的等待者：加载完成后统一回填，避免同一张图被多个 ImageView 重复下载 */
    private static final Map<String, java.util.List<Object[]>> WAITERS = Collections.synchronizedMap(new LinkedHashMap<String, java.util.List<Object[]>>());
    private static final long DISK_MAX_BYTES = 24L * 1024 * 1024;
    private static File diskDir;

    private static File diskFile(Context c, String url) {
        try {
            if (diskDir == null) {
                File base = c.getApplicationContext().getCacheDir();
                diskDir = new File(base, "thumbs");
                if (!diskDir.exists()) diskDir.mkdirs();
            }
            return new File(diskDir, Mtop.md5(url) + ".img");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap decodeScaled(byte[] raw) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
        int sample = 1;
        int maxSide = Math.max(opts.outWidth, opts.outHeight);
        while (maxSide / sample > 320) sample *= 2;
        opts.inJustDecodeBounds = false;
        opts.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
    }

    private static byte[] readDisk(File f) {
        if (f == null || !f.exists() || f.length() <= 0) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return b;
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeDisk(File f, byte[] raw) {
        if (f == null || raw == null || raw.length == 0) return;
        try {
            if (f.exists() && f.length() >= raw.length) {
                f.setLastModified(System.currentTimeMillis());
                return;
            }
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(raw);
            }
            if (!tmp.renameTo(f)) {
                if (f.exists()) f.delete();
                tmp.renameTo(f);
            }
            trimDisk();
        } catch (Throwable ignored) {
        }
    }

    private static void trimDisk() {
        try {
            File[] files = diskDir == null ? null : diskDir.listFiles();
            if (files == null || files.length < 40) return;
            long total = 0;
            for (File f : files) total += f.length();
            if (total <= DISK_MAX_BYTES) return;
            java.util.Arrays.sort(files, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            for (File f : files) {
                if (total <= DISK_MAX_BYTES * 3 / 4) break;
                total -= f.length();
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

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
        Long failAt = FAILED.get(url);
        if (failAt != null && System.currentTimeMillis() - failAt < 5L * 60_000L) {
            iv.setVisibility(ImageView.GONE);
            placeholder.setVisibility(TextView.VISIBLE);
            return;
        }
        final Context ctx = iv.getContext().getApplicationContext();
        final File df = diskFile(ctx, url);
        if (!INFLIGHT.add(url)) {
            // 同一 URL 已在加载中：登记等待，加载完成后统一回填
            java.util.List<Object[]> list = WAITERS.get(url);
            if (list == null) {
                list = new java.util.ArrayList<>();
                WAITERS.put(url, list);
            }
            list.add(new Object[]{iv, placeholder});
            return;
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    // 先查磁盘缓存（重启后秒出图，不重复下载）
                    if (df != null && df.exists() && df.length() > 0) {
                        byte[] raw = readDisk(df);
                        bmp = raw == null ? null : decodeScaled(raw);
                        if (bmp == null && df.exists()) df.delete(); // 损坏文件删掉重下
                    }
                    if (bmp == null) bmp = fetch(url, df);
                    if (bmp != null) {
                        CACHE.put(url, bmp);
                        FAILED.remove(url);
                    } else {
                        FAILED.put(url, System.currentTimeMillis());
                        if (FAILED.size() > 120) {
                            synchronized (FAILED) {
                                java.util.Iterator<Map.Entry<String, Long>> it = FAILED.entrySet().iterator();
                                if (it.hasNext()) { it.next(); it.remove(); }
                            }
                        }
                    }
                } finally {
                    INFLIGHT.remove(url);
                }
                final Bitmap fb = bmp;
                final java.util.List<Object[]> waiters = WAITERS.remove(url);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        applyResult(iv, placeholder, url, fb);
                        if (waiters != null) {
                            for (Object[] w : waiters) {
                                applyResult((ImageView) w[0], (TextView) w[1], url, fb);
                            }
                        }
                    }
                });
            }
        });
    }

    private static void applyResult(ImageView iv, TextView placeholder, String url, Bitmap bmp) {
        if (iv == null || !url.equals(iv.getTag())) return;
        if (bmp != null) {
            iv.setImageBitmap(bmp);
            iv.setVisibility(ImageView.VISIBLE);
            placeholder.setVisibility(TextView.GONE);
        }
    }

    private static Bitmap fetch(String url, File df) {
        try {
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Referer", refererFor(url));
            Http.Response resp = Http.get(url, h, 8000);
            if (resp.code != 200 || resp.raw == null || resp.raw.length == 0) return null;
            Bitmap bmp = decodeScaled(resp.raw);
            if (bmp != null) {
                CACHE.put(url, bmp);
                writeDisk(df, resp.raw);
            }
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
