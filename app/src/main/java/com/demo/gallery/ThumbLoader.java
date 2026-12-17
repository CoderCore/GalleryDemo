package com.demo.gallery;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import androidx.collection.LruCache;

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 后台降采样 + LRU 缓存；未命中前显示占位色块 */
public class ThumbLoader {

    private final Context ctx;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final LruCache<String, Bitmap> cache;
    private final ConcurrentHashMap<String, Boolean> loading = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, List<Callback>> waiters = new ConcurrentHashMap<>();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    public interface Callback { void onResult(Bitmap bmp); }

    public ThumbLoader(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        int maxSize = (int) (Runtime.getRuntime().maxMemory() / 10);
        cache = new LruCache<>(maxSize);
    }

    public void load(final PhotoInfo p, final int sizePx, final Callback cb) {
        final String key = p.uri.toString() + "_" + sizePx;
        Bitmap hit = cache.get(key);
        if (hit != null) {
            cb.onResult(hit);
            return;
        }
        if (loading.putIfAbsent(key, Boolean.TRUE) != null) {
            // 正在解码：登记回调，完成时统一派发
            waiters.computeIfAbsent(key, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(cb);
            return;
        }
        pool.submit(() -> {
            Bitmap bmp = decode(p, sizePx);
            loading.remove(key);
            List<Callback> pending = waiters.remove(key);
            if (bmp != null) cache.put(key, bmp);
            main.post(() -> {
                if (pending != null) for (Callback c : pending) c.onResult(bmp);
                cb.onResult(bmp);
            });
        });
    }

    private Bitmap decode(PhotoInfo p, int sizePx) {
        try {
            // provider 流不可 seek，必须开两次
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in1 = ctx.getContentResolver().openInputStream(p.uri)) {
                if (in1 != null) BitmapFactory.decodeStream(in1, null, o);
            }
            int srcW = o.outWidth, srcH = o.outHeight;
            if (srcW <= 0 || srcH <= 0) return null;
            int sample = 1;
            while (Math.min(srcW, srcH) / sample > sizePx * 2) sample <<= 1;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap big;
            try (InputStream in2 = ctx.getContentResolver().openInputStream(p.uri)) {
                if (in2 == null) return null;
                big = BitmapFactory.decodeStream(in2, null, o2);
            }
            if (big == null) return null;
            // 精确中心裁剪到 sizePx 正方形，和 centerCrop 视觉一致、位图最小
            float scale = Math.max(sizePx / (float) big.getWidth(), sizePx / (float) big.getHeight());
            int w = Math.round(big.getWidth() * scale);
            int h = Math.round(big.getHeight() * scale);
            Bitmap scaled = Bitmap.createScaledBitmap(big, w, h, true);
            if (scaled != big) big.recycle();
            int cl = Math.max((w - sizePx) / 2, 0);
            int ct = Math.max((h - sizePx) / 2, 0);
            Bitmap out = Bitmap.createBitmap(scaled, cl, ct, sizePx, sizePx);
            if (scaled != out) scaled.recycle();
            return out;
        } catch (Exception e) {
            return null;
        }
    }
}
