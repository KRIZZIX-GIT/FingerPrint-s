package com.custom.glassfp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java local ring buffer for lockscreen AccessibilityWindowInfo & trigger diagnostics.
 * 100% offline: captures window layering (title, type, layer, bounds) while locked so testers
 * without adb/logcat can view and copy the report from the in-app Diagnostics dialog.
 */
public final class LockscreenDiagnosticsBuffer {

    public static final int MAX_EVENTS = 36;
    public static final int MAX_REPORT_CHARS = 14_000;

    public static final class WindowSnap {
        public final String title;
        public final String pkg;
        public final int type;
        public final int layer;
        public final int left;
        public final int top;
        public final int right;
        public final int bottom;
        public final boolean ownApp;
        public final boolean aboveOurs;
        public final String fodTag;

        public WindowSnap(String title, String pkg, int type, int layer,
                          int left, int top, int right, int bottom,
                          boolean ownApp, boolean aboveOurs, String fodTag) {
            this.title = title == null ? "" : title;
            this.pkg = pkg == null ? "" : pkg;
            this.type = type;
            this.layer = layer;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.ownApp = ownApp;
            this.aboveOurs = aboveOurs;
            this.fodTag = fodTag == null ? "" : fodTag;
        }

        public String formatLine() {
            StringBuilder sb = new StringBuilder();
            sb.append("L").append(layer)
              .append(" ").append(windowTypeName(type)).append("(").append(type).append(")")
              .append(" [").append(left).append(",").append(top)
              .append("-").append(right).append(",").append(bottom)
              .append(" ").append(Math.max(0, right - left)).append("x").append(Math.max(0, bottom - top)).append("]");
            if (!title.isEmpty()) sb.append(" title=\"").append(title).append("\"");
            if (!pkg.isEmpty()) sb.append(" pkg=").append(pkg);
            if (ownApp) sb.append(" [OURS]");
            if (aboveOurs) sb.append(" [ABOVE_OURS]");
            if (!fodTag.isEmpty() && !"NONE".equals(fodTag)) sb.append(" [").append(fodTag).append("]");
            return sb.toString();
        }
    }

    private static final class EventEntry {
        final long uptimeMs;
        final String category;
        final String detail;
        EventEntry(long uptimeMs, String category, String detail) {
            this.uptimeMs = uptimeMs;
            this.category = category;
            this.detail = detail;
        }
    }

    private final List<EventEntry> events = new ArrayList<>();
    private List<WindowSnap> lastWindows = Collections.emptyList();
    private String lastSnapshotReason = "";
    private int lastOurMaxLayer = -1;
    private long sessionStartMs = 0L;
    private String activeRenderPath = "none";

    public static boolean isWindowAboveOurs(int winLayer, int ourMaxLayer, boolean isOwnApp) {
        return !isOwnApp && ourMaxLayer >= 0 && winLayer > ourMaxLayer;
    }

    public static String windowTypeName(int type) {
        switch (type) {
            case 1: return "APPLICATION";
            case 2: return "INPUT_METHOD";
            case 3: return "SYSTEM";
            case 4: return "A11Y_OVERLAY";
            case 5: return "SPLIT_DIVIDER";
            case 6: return "MAGNIFICATION";
            default: return "TYPE_" + type;
        }
    }

    public synchronized void onSessionStart(long uptimeMs) {
        sessionStartMs = uptimeMs;
        recordEvent(uptimeMs, "SESSION", "lockscreen session start");
    }

    public synchronized void setActiveRenderPath(String path, long uptimeMs) {
        String p = path == null ? "none" : path;
        if (!p.equals(activeRenderPath)) {
            activeRenderPath = p;
            recordEvent(uptimeMs, "RENDER", "activePath=" + p);
        }
    }

    public synchronized String activeRenderPath() {
        return activeRenderPath;
    }

    public synchronized void recordEvent(long uptimeMs, String category, String detail) {
        if (sessionStartMs == 0L) sessionStartMs = uptimeMs;
        events.add(new EventEntry(uptimeMs, category == null ? "INFO" : category,
            detail == null ? "" : detail));
        while (events.size() > MAX_EVENTS) {
            events.remove(0);
        }
    }

    public synchronized void recordWindowSnapshot(long uptimeMs, String reason,
                                                  int ourMaxLayer, List<WindowSnap> windows) {
        if (sessionStartMs == 0L) sessionStartMs = uptimeMs;
        lastSnapshotReason = reason == null ? "" : reason;
        lastOurMaxLayer = ourMaxLayer;
        lastWindows = windows == null ? Collections.emptyList() : new ArrayList<>(windows);

        int aboveCount = 0;
        StringBuilder aboveSummary = new StringBuilder();
        for (WindowSnap ws : lastWindows) {
            if (ws.aboveOurs) {
                aboveCount++;
                if (aboveSummary.length() > 0) aboveSummary.append(", ");
                aboveSummary.append("L").append(ws.layer).append(":")
                    .append(ws.title.isEmpty() ? (ws.pkg.isEmpty() ? windowTypeName(ws.type) : ws.pkg) : ws.title);
            }
        }
        String summary = "why=" + lastSnapshotReason
            + " total=" + lastWindows.size()
            + " ourLayer=" + ourMaxLayer
            + " above=" + aboveCount
            + (aboveCount > 0 ? " [" + aboveSummary + "]" : "");
        recordEvent(uptimeMs, "WINDOWS", summary);
    }

    public synchronized List<WindowSnap> windowsAboveOurs() {
        List<WindowSnap> out = new ArrayList<>();
        for (WindowSnap ws : lastWindows) {
            if (ws.aboveOurs) out.add(ws);
        }
        return out;
    }

    public synchronized int eventCount() {
        return events.size();
    }

    public synchronized void clear() {
        events.clear();
        lastWindows = Collections.emptyList();
        lastSnapshotReason = "";
        lastOurMaxLayer = -1;
        sessionStartMs = 0L;
    }

    public synchronized String formatReport(String deviceHeader) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== FingerPrint-s Diagnostics ===\n");
        if (deviceHeader != null && !deviceHeader.isEmpty()) {
            sb.append(deviceHeader.trim()).append("\n");
        }
        sb.append("Active render path: ").append(activeRenderPath).append("\n");
        sb.append("Our max window layer: ").append(lastOurMaxLayer)
          .append(" (snapshot: ").append(lastSnapshotReason.isEmpty() ? "none" : lastSnapshotReason).append(")\n");

        List<WindowSnap> above = windowsAboveOurs();
        sb.append("\n--- Windows ABOVE ours (").append(above.size()).append(") ---\n");
        if (above.isEmpty()) {
            sb.append("(none captured)\n");
        } else {
            for (WindowSnap ws : above) {
                sb.append("  ").append(ws.formatLine()).append("\n");
            }
        }

        sb.append("\n--- Last Lockscreen Windows (").append(lastWindows.size()).append(") ---\n");
        if (lastWindows.isEmpty()) {
            sb.append("(lock the screen and touch the scanner first)\n");
        } else {
            List<WindowSnap> sorted = new ArrayList<>(lastWindows);
            Collections.sort(sorted, new Comparator<WindowSnap>() {
                @Override
                public int compare(WindowSnap a, WindowSnap b) {
                    return Integer.compare(b.layer, a.layer);
                }
            });
            for (WindowSnap ws : sorted) {
                sb.append("  ").append(ws.formatLine()).append("\n");
            }
        }

        sb.append("\n--- Recent Events (").append(events.size()).append(") ---\n");
        long base = sessionStartMs;
        for (EventEntry e : events) {
            float relSec = base > 0L ? (e.uptimeMs - base) / 1000f : 0f;
            sb.append(String.format(Locale.US, "+%6.2fs [%s] %s\n", relSec, e.category, e.detail));
        }

        if (sb.length() > MAX_REPORT_CHARS) {
            return sb.substring(0, MAX_REPORT_CHARS) + "\n...(truncated)";
        }
        return sb.toString();
    }
}
