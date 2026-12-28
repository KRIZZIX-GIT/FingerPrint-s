package com.custom.glassfp;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.view.WindowManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Extracts the current lockscreen wallpaper (falling back to the home/system wallpaper)
 * using WallpaperManager: FLAG_LOCK -> FLAG_SYSTEM -> getDrawable()/peekDrawable().
 */
public final class WallpaperExtractor {

    public static final String TAG = "GlassFP";
    public static final String SOURCE_FILE = "wallpaper_source.png";

    private WallpaperExtractor() {}

    public static final class Result {
        public final Bitmap bitmap;
        public final String source;
        Result(Bitmap bitmap, String source) {
            this.bitmap = bitmap;
            this.source = source;
        }
    }

    /** Center-crop rectangle (in source pixels) that maps the source onto dstW x dstH. */
    /** Returns {left, top, right, bottom} in source pixels. */
    public static int[] centerCropRect(int srcW, int srcH, int dstW, int dstH) {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return new int[]{0, 0, Math.max(0, srcW), Math.max(0, srcH)};
        float srcAspect = (float) srcW / srcH;
        float dstAspect = (float) dstW / dstH;
        if (srcAspect > dstAspect) {
            int cropW = Math.max(1, Math.round(srcH * dstAspect));
            int left = (srcW - cropW) / 2;
            return new int[]{left, 0, left + cropW, srcH};
        } else {
            int cropH = Math.max(1, Math.round(srcW / dstAspect));
            int top = (srcH - cropH) / 2;
            return new int[]{0, top, srcW, top + cropH};
        }
    }

    public static Bitmap centerCrop(Bitmap src, int dstW, int dstH) {
        if (src == null) return null;
        int[] cr = centerCropRect(src.getWidth(), src.getHeight(), dstW, dstH);
        Rect crop = new Rect(cr[0], cr[1], cr[2], cr[3]);
        Bitmap out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(src, crop, new Rect(0, 0, dstW, dstH), p);
        return out;
    }

    public static int[] screenSize(Context ctx) {
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            Rect b = wm.getMaximumWindowMetrics().getBounds();
            if (b.width() > 0 && b.height() > 0) return new int[]{b.width(), b.height()};
        } catch (Throwable ignored) {}
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    static int sampleSize(int w, int h, int reqW, int reqH) {
        int sample = 1;
        while ((w / (sample * 2)) >= reqW && (h / (sample * 2)) >= reqH) sample *= 2;
        return sample;
    }

    private static Bitmap decodeFileSampled(File f, int reqW, int reqH) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        o.inSampleSize = sampleSize(o.outWidth, o.outHeight, reqW, reqH);
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    }

    private static Bitmap decodePfd(ParcelFileDescriptor pfd, File tmp, int reqW, int reqH) {
        if (pfd == null) return null;
        try (ParcelFileDescriptor p = pfd;
             InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(p);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        } catch (Throwable t) {
            Log.i(TAG, "wallpaper pfd copy failed: " + t);
            return null;
        }
        return decodeFileSampled(tmp, reqW, reqH);
    }

    @SuppressWarnings("MissingPermission")
    static Bitmap fromApi(Context ctx, int reqW, int reqH, String[] sourceOut) {
        WallpaperManager wpm = WallpaperManager.getInstance(ctx);
        File tmp = new File(ctx.getFilesDir(), "wallpaper_api_tmp.img");
        try {
            Bitmap b = decodePfd(wpm.getWallpaperFile(WallpaperManager.FLAG_LOCK), tmp, reqW, reqH);
            if (b != null) { sourceOut[0] = "api-lock"; return b; }
        } catch (Throwable t) {
            Log.i(TAG, "getWallpaperFile(FLAG_LOCK) failed: " + t.getClass().getSimpleName());
        }
        try {
            Bitmap b = decodePfd(wpm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM), tmp, reqW, reqH);
            if (b != null) { sourceOut[0] = "api-system"; return b; }
        } catch (Throwable t) {
            Log.i(TAG, "getWallpaperFile(FLAG_SYSTEM) failed: " + t.getClass().getSimpleName());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
        try {
            Drawable d = null;
            try { d = wpm.getDrawable(); } catch (Throwable ignored) {}
            if (d == null) d = wpm.peekDrawable();
            if (d != null) {
                int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : reqW;
                int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : reqH;
                // Render at source aspect, limited to ~2x screen, then center-crop later.
                float s = Math.min(1f, Math.max((float) reqW * 2 / w, (float) reqH * 2 / h));
                int bw = Math.max(1, Math.round(w * s));
                int bh = Math.max(1, Math.round(h * s));
                Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                d.setBounds(0, 0, bw, bh);
                d.draw(c);
                sourceOut[0] = "api-drawable";
                return bmp;
            }
        } catch (Throwable t) {
            Log.i(TAG, "WallpaperManager.getDrawable failed: " + t.getClass().getSimpleName());
        }
        return null;
    }

    /**
     * Extracts and center-crops the lockscreen wallpaper to the screen size.
     * Returns null if nothing could be read. Does not touch wallpaper_source.png.
     */
    public static Result extract(Context ctx) {
        int[] sz = screenSize(ctx);
        int sw = sz[0], sh = sz[1];
        String[] src = new String[]{"none"};
        Bitmap raw = fromApi(ctx, sw, sh, src);
        if (raw == null) {
            Log.i(TAG, "wallpaper extract: no source available");
            return null;
        }
        Bitmap cropped = centerCrop(raw, sw, sh);
        if (cropped != raw && !raw.isRecycled()) raw.recycle();
        Log.i(TAG, "wallpaper extract: source=" + src[0] + " -> " + sw + "x" + sh);
        return new Result(cropped, src[0]);
    }

    /** Extracts and saves to wallpaper_source.png. Returns the screen-sized bitmap or null. */
    public static Bitmap extractAndSave(Context ctx) {
        Result r = extract(ctx);
        if (r == null || r.bitmap == null) return null;
        File out = new File(ctx.getFilesDir(), SOURCE_FILE);
        File tmp = new File(ctx.getFilesDir(), SOURCE_FILE + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            r.bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
            if (!tmp.renameTo(out)) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(out);
            }
        } catch (Throwable t) {
            Log.i(TAG, "wallpaper save failed: " + t);
        }
        return r.bitmap;
    }

    public static boolean hasCustomWallpaper(Context ctx) {
        return ctx.getSharedPreferences("fp_prefs", Context.MODE_PRIVATE)
            .getBoolean("has_custom_wallpaper", false);
    }
}
