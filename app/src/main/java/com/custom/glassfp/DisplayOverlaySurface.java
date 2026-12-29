package com.custom.glassfp;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;

import androidx.annotation.RequiresApi;

/**
 * API 34+ zero-input-channel overlay rendered onto a raw SurfaceControl attached via
 * AccessibilityService.attachAccessibilityOverlayToDisplay().
 *
 * Driven explicitly by Choreographer.FrameCallback (passing frameTimeNanos directly into
 * LiquidDropView so detached views advance deterministically without relying on invalidate()).
 * Any render error immediately releases the SurfaceControl and notifies ErrorListener so a
 * frozen frame can never remain on screen.
 */
@RequiresApi(api = 34)
public final class DisplayOverlaySurface {

    public interface ErrorListener {
        void onSurfaceError(String reason, Throwable error);
    }

    private static final String TAG = "GlassFP";

    private final View view;
    private final int width;
    private final int height;
    private final boolean continuous;
    private final ErrorListener errorListener;
    private SurfaceControl surfaceControl;
    private Surface surface;
    private boolean released = false;
    private boolean visible = true;
    private float alpha = 1f;
    private boolean frameLoopActive = false;
    private long renderedFrames = 0L;
    private long lastFrameUptimeMs = 0L;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (released || !frameLoopActive) return;
            if (view instanceof LiquidDropView) {
                ((LiquidDropView) view).setExternalFrameTimeNs(frameTimeNanos);
            }
            if (!renderFrameSafe()) {
                return;
            }
            if (view instanceof LiquidDropView && !((LiquidDropView) view).isRunning()) {
                stopFrameLoop();
                return;
            }
            if (!released && frameLoopActive) {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    private DisplayOverlaySurface(View view, SurfaceControl sc, Surface surface,
                                  int width, int height, boolean continuous,
                                  ErrorListener errorListener) {
        this.view = view;
        this.surfaceControl = sc;
        this.surface = surface;
        this.width = width;
        this.height = height;
        this.continuous = continuous;
        this.errorListener = errorListener;
        this.lastFrameUptimeMs = SystemClock.uptimeMillis();
    }

    public static DisplayOverlaySurface attach(AccessibilityService service,
                                               String name,
                                               View view,
                                               int left,
                                               int top,
                                               int width,
                                               int height,
                                               int zLayer,
                                               boolean continuous) {
        return attach(service, name, view, left, top, width, height, zLayer, continuous, null);
    }

    public static DisplayOverlaySurface attach(AccessibilityService service,
                                               String name,
                                               View view,
                                               int left,
                                               int top,
                                               int width,
                                               int height,
                                               int zLayer,
                                               boolean continuous,
                                               ErrorListener errorListener) {
        if (Build.VERSION.SDK_INT < 34) {
            throw new UnsupportedOperationException("DisplayOverlaySurface requires API 34+");
        }
        int safeW = Math.max(1, width);
        int safeH = Math.max(1, height);
        SurfaceControl sc = null;
        Surface surf = null;
        try {
            sc = new SurfaceControl.Builder()
                .setName(name)
                .setBufferSize(safeW, safeH)
                .setFormat(PixelFormat.TRANSLUCENT)
                .build();

            service.attachAccessibilityOverlayToDisplay(Display.DEFAULT_DISPLAY, sc);

            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                tx.setPosition(sc, left, top)
                  .setLayer(sc, zLayer)
                  .setAlpha(sc, 1f)
                  .setVisibility(sc, true)
                  .apply();
            }

            surf = new Surface(sc);

            int wSpec = View.MeasureSpec.makeMeasureSpec(safeW, View.MeasureSpec.EXACTLY);
            int hSpec = View.MeasureSpec.makeMeasureSpec(safeH, View.MeasureSpec.EXACTLY);
            view.measure(wSpec, hSpec);
            view.layout(0, 0, safeW, safeH);

            DisplayOverlaySurface holder = new DisplayOverlaySurface(
                view, sc, surf, safeW, safeH, continuous, errorListener);
            // Render the first frame synchronously to verify GPU lockHardwareCanvas works;
            // caller should NOT call requestRender() again synchronously right after attach().
            holder.renderFrameOrThrow();
            if (continuous) {
                holder.startFrameLoop();
            }
            return holder;
        } catch (Throwable t) {
            if (surf != null) {
                try { surf.release(); } catch (Throwable ignored) {}
            }
            if (sc != null) {
                try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                    tx.reparent(sc, null).apply();
                } catch (Throwable ignored) {}
                try { sc.release(); } catch (Throwable ignored) {}
            }
            throw (t instanceof RuntimeException) ? (RuntimeException) t : new RuntimeException(t);
        }
    }

    public View getView() {
        return view;
    }

    public long getRenderedFrames() {
        return renderedFrames;
    }

    public long getLastFrameUptimeMs() {
        return lastFrameUptimeMs;
    }

    public boolean isValid() {
        return !released && surfaceControl != null && surfaceControl.isValid()
            && surface != null && surface.isValid();
    }

    public void startFrameLoop() {
        if (released || frameLoopActive) return;
        frameLoopActive = true;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    public void stopFrameLoop() {
        if (!frameLoopActive) return;
        frameLoopActive = false;
        try {
            Choreographer.getInstance().removeFrameCallback(frameCallback);
        } catch (Throwable ignored) {}
    }

    public void requestRender() {
        if (!released) {
            renderFrameSafe();
        }
    }

    public void setVisible(boolean show) {
        if (released || surfaceControl == null || !surfaceControl.isValid()) return;
        if (visible == show) return;
        visible = show;
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.setVisibility(surfaceControl, show).apply();
        } catch (Throwable t) {
            Log.w(TAG, "DisplayOverlaySurface.setVisible failed: " + t.getMessage());
        }
    }

    public void setAlpha(float a) {
        if (released || surfaceControl == null || !surfaceControl.isValid()) return;
        float clamped = Math.max(0f, Math.min(1f, a));
        if (Math.abs(alpha - clamped) < 0.001f) return;
        alpha = clamped;
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.setAlpha(surfaceControl, clamped).apply();
        } catch (Throwable t) {
            Log.w(TAG, "DisplayOverlaySurface.setAlpha failed: " + t.getMessage());
        }
    }

    private void renderFrameOrThrow() {
        if (released || surface == null || !surface.isValid()) {
            throw new IllegalStateException("Surface invalid or released");
        }
        Canvas canvas = surface.lockHardwareCanvas();
        if (canvas == null) {
            throw new IllegalStateException("lockHardwareCanvas returned null");
        }
        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            view.draw(canvas);
        } finally {
            surface.unlockCanvasAndPost(canvas);
        }
        renderedFrames++;
        lastFrameUptimeMs = SystemClock.uptimeMillis();
    }

    private boolean renderFrameSafe() {
        try {
            renderFrameOrThrow();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "DisplayOverlaySurface render failed, releasing surface: " + t.getMessage());
            // Never leave a frozen frame on screen: release immediately and notify caller to fall back.
            release();
            if (errorListener != null) {
                try {
                    errorListener.onSurfaceError(t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(), t);
                } catch (Throwable ignored) {}
            }
            return false;
        }
    }

    public void release() {
        if (released) return;
        released = true;
        stopFrameLoop();
        if (surface != null) {
            try { surface.release(); } catch (Throwable ignored) {}
            surface = null;
        }
        if (surfaceControl != null) {
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                tx.reparent(surfaceControl, null).apply();
            } catch (Throwable ignored) {}
            try { surfaceControl.release(); } catch (Throwable ignored) {}
            surfaceControl = null;
        }
    }
}
