package com.custom.glassfp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java local ring buffer for lockscreen AccessibilityWindowInfo, MotionEvent, A11y event,
 * scanner-zone node, OpticalHbmDetector, and trigger diagnostics.
 * 100% offline: captures lockscreen signals in ALL detection modes so testers without adb/logcat
 * can view and copy the full report from the in-app Diagnostics dialog.
 */
public final class LockscreenDiagnosticsBuffer {

    public static final int MAX_EVENTS = 150;
    public static final int MAX_A11Y_BUCKETS = 48;
    public static final int MAX_NODE_DUMPS = 4;
    public static final int MAX_NODES_PER_DUMP = 12;
    public static final int MAX_REPORT_CHARS = 24_000;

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
            if (!fodTag.isEmpty() && !"NONE".equals(fodTag) && !(ownApp && "OURS".equals(fodTag))) {
                sb.append(" [").append(fodTag).append("]");
            }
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

    private static final class NodeDump {
        final long uptimeMs;
        final String why;
        final List<String> lines;
        NodeDump(long uptimeMs, String why, List<String> lines) {
            this.uptimeMs = uptimeMs;
            this.why = why;
            this.lines = lines;
        }
    }

    private final List<EventEntry> events = new ArrayList<>();
    private final Map<String, Integer> a11yCounts = new LinkedHashMap<>();
    private final List<NodeDump> nodeDumps = new ArrayList<>();
    private List<WindowSnap> lastWindows = Collections.emptyList();
    private String lastSnapshotReason = "";
    private int lastOurMaxLayer = -1;
    private long sessionStartMs = 0L;
    private String activeRenderPath = "none";

    // Pre-unlock signal counters for the current (or most recent) lockscreen session
    private int sessionWatcherTouches = 0;
    private int sessionWatcherAccepted = 0;
    private int sessionWatcherRejected = 0;
    private int sessionCanceled = 0;
    private int sessionTouchAreaDowns = 0;
    private int totalWatcherAccepted = 0;
    private int totalWatcherRejected = 0;
    private int totalCanceled = 0;
    private int totalTouchAreaDowns = 0;
    private int sessionA11yEvents = 0;
    private int sessionScannerNodes = 0;
    private int sessionHbmReadings = 0;
    private long firstPreUnlockSignalMs = -1L;
    private String firstPreUnlockSignalKind = "";
    private long lastPreUnlockDeltaMs = -1L;
    private String lastPreUnlockSignalKind = "";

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

    public static String a11yEventTypeName(int type) {
        switch (type) {
            case 1: return "VIEW_CLICKED";
            case 2: return "VIEW_LONG_CLICKED";
            case 4: return "VIEW_SELECTED";
            case 8: return "VIEW_FOCUSED";
            case 16: return "VIEW_TEXT_CHANGED";
            case 32: return "WINDOW_STATE_CHANGED";
            case 64: return "NOTIFICATION_STATE_CHANGED";
            case 128: return "VIEW_HOVER_ENTER";
            case 256: return "VIEW_HOVER_EXIT";
            case 512: return "TOUCH_EXPLORATION_START";
            case 1024: return "TOUCH_EXPLORATION_END";
            case 2048: return "WINDOW_CONTENT_CHANGED";
            case 4096: return "VIEW_SCROLLED";
            case 16384: return "ANNOUNCEMENT";
            case 32768: return "VIEW_A11Y_FOCUSED";
            case 4194304: return "WINDOWS_CHANGED";
            default: return "TYPE_" + type;
        }
    }

    /**
     * Returns actionable configuration warnings for HyperOS / detection misconfigurations.
     */
    public static List<String> buildConfigWarnings(boolean isHyperOs, boolean isOpticalScanner,
                                                   int detectionMode, boolean ru) {
        List<String> warnings = new ArrayList<>();
        if (isHyperOs && !isOpticalScanner) {
            warnings.add(ru
                ? "⚠ HyperOS: тип сканера стоит «Ультразвук», выберите «Оптика» (иначе отключена подсветка HBM)."
                : "WARNING: HyperOS device has scanner_type=ultrasonic; set to Optical (HBM detector disabled).");
        }
        if (isHyperOs && DetectionMode.normalize(detectionMode) == DetectionMode.TOUCH_STRICT) {
            warnings.add(ru
                ? "⚠ HyperOS: режим «Зона сканера» не получает координаты касания (0,0) — выберите «Авто»."
                : "WARNING: HyperOS hides touch coordinates (0,0); 'Scanner zone' cannot trigger — set Auto.");
        }
        if (DetectionMode.normalize(detectionMode) == DetectionMode.UNLOCK_ONLY) {
            warnings.add(ru
                ? "⚠ Режим распознавания «Только при разблокировке» отключает запуск до разблокировки — выберите «Авто»."
                : "WARNING: Detection mode is 'On unlock only' — pre-unlock triggers disabled; set to Auto.");
        }
        return warnings;
    }

    private void notePreUnlockSignal(long uptimeMs, String kind) {
        if (firstPreUnlockSignalMs < 0L) {
            firstPreUnlockSignalMs = uptimeMs;
            firstPreUnlockSignalKind = kind;
        }
    }

    private static String shortPkg(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "?";
        if ("com.android.systemui".equals(pkg)) return "systemui";
        if ("com.custom.glassfp".equals(pkg)) return "glassfp";
        int dot = pkg.lastIndexOf('.');
        return dot >= 0 && dot + 1 < pkg.length() ? pkg.substring(dot + 1) : pkg;
    }

    private static String shortClass(String cls) {
        if (cls == null || cls.isEmpty()) return "";
        int dot = cls.lastIndexOf('.');
        return dot >= 0 && dot + 1 < cls.length() ? cls.substring(dot + 1) : cls;
    }

    public synchronized void onSessionStart(long uptimeMs) {
        sessionStartMs = uptimeMs;
        sessionWatcherTouches = 0;
        sessionA11yEvents = 0;
        sessionScannerNodes = 0;
        sessionHbmReadings = 0;
        firstPreUnlockSignalMs = -1L;
        firstPreUnlockSignalKind = "";
        a11yCounts.clear();
        nodeDumps.clear();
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

    /** Records every lockscreen touch-watcher MotionEvent in ALL detection modes. */
    public synchronized void recordWatcherTouch(long uptimeMs, String actionName, float x, float y,
                                                boolean accepted, String reason) {
        if (sessionStartMs == 0L) sessionStartMs = uptimeMs;
        sessionWatcherTouches++;
        if (accepted) { sessionWatcherAccepted++; totalWatcherAccepted++; }
        else { sessionWatcherRejected++; totalWatcherRejected++; }
        notePreUnlockSignal(uptimeMs, "watcher(" + actionName + ")");
        String detail = String.format(Locale.US, "%s (%.0f,%.0f) %s reason=%s",
            actionName == null ? "?" : actionName, x, y,
            accepted ? "ACCEPT" : "REJECT",
            reason == null ? "" : reason);
        recordEvent(uptimeMs, "TOUCH", detail);
    }

    /** Records per-session AccessibilityEvent counts by package/type/class/contentChangeTypes in ALL modes. */
    public synchronized void recordA11yEvent(long uptimeMs, String pkg, int eventType,
                                             String className, int contentChangeTypes) {
        if (sessionStartMs == 0L) sessionStartMs = uptimeMs;
        sessionA11yEvents++;
        String sp = shortPkg(pkg);
        if (!"glassfp".equals(sp)) {
            notePreUnlockSignal(uptimeMs, "a11y(" + sp + ":" + a11yEventTypeName(eventType) + ")");
        }
        String sc = shortClass(className);
        String key = sp + " " + a11yEventTypeName(eventType)
            + (contentChangeTypes != 0 ? "(cct=" + contentChangeTypes + ")" : "")
            + (sc.isEmpty() ? "" : " " + sc);
        Integer cur = a11yCounts.get(key);
        if (cur != null) {
            a11yCounts.put(key, cur + 1);
        } else if (a11yCounts.size() < MAX_A11Y_BUCKETS) {
            a11yCounts.put(key, 1);
        }
    }

    /** Records a compact dump of SystemUI keyguard nodes intersecting the scanner band. */
    public synchronized void recordScannerNodeDump(long uptimeMs, String why, List<String> nodeLines) {
        if (sessionStartMs == 0L) sessionStartMs = uptimeMs;
        List<String> capped = new ArrayList<>();
        if (nodeLines != null) {
            for (int i = 0; i < nodeLines.size() && i < MAX_NODES_PER_DUMP; i++) {
                capped.add(nodeLines.get(i));
            }
        }
        sessionScannerNodes += capped.size();
        if (!capped.isEmpty()) {
            notePreUnlockSignal(uptimeMs, "scanner-nodes(" + why + ")");
        }
        nodeDumps.add(new NodeDump(uptimeMs, why == null ? "" : why, capped));
        while (nodeDumps.size() > MAX_NODE_DUMPS) {
            nodeDumps.remove(0);
        }
        recordEvent(uptimeMs, "NODES", "why=" + (why == null ? "" : why) + " count=" + capped.size());
    }

    /** Records OpticalHbmDetector brightness or display-change readings in ALL modes. */
    public synchronized void recordHbmReading(long uptimeMs, String kind, String detail, boolean triggered) {
        if (sessionStartMs == 0L) sessionStartMs = uptimeMs;
        sessionHbmReadings++;
        notePreUnlockSignal(uptimeMs, "hbm(" + kind + ")");
        recordEvent(uptimeMs, "HBM", (kind == null ? "" : kind) + " "
            + (detail == null ? "" : detail) + (triggered ? " -> TRIGGER" : ""));
    }

    /** Records unlock and computes time delta from the first non-unlock signal in this session. */
    public synchronized void recordCancel(long uptimeMs, String reason) {
        sessionCanceled++;
        totalCanceled++;
        recordEvent(uptimeMs, "CANCEL", "cancel reason=" + (reason == null ? "" : reason));
    }

    public synchronized void recordTouchArea(long uptimeMs, float rawX, float rawY, TouchAreaSpec area,
                                             boolean accepted, String reason) {
        sessionTouchAreaDowns++;
        totalTouchAreaDowns++;
        notePreUnlockSignal(uptimeMs, "touch-area");
        recordEvent(uptimeMs, "AREA", String.format(Locale.US,
            "DOWN raw=(%.0f,%.0f) area=(%d,%d size=%d) %s reason=%s", rawX, rawY,
            area == null ? -1 : area.cx, area == null ? -1 : area.cy, area == null ? -1 : area.size,
            accepted ? "ACCEPT" : "REJECT", reason == null ? "" : reason));
    }

    public synchronized void recordUnlock(long uptimeMs, String detail) {
        if (sessionStartMs == 0L) sessionStartMs = uptimeMs;
        long deltaMs = (firstPreUnlockSignalMs >= 0L && uptimeMs >= firstPreUnlockSignalMs)
            ? (uptimeMs - firstPreUnlockSignalMs) : -1L;
        lastPreUnlockDeltaMs = deltaMs;
        lastPreUnlockSignalKind = firstPreUnlockSignalKind;
        String suffix = deltaMs >= 0L
            ? String.format(Locale.US, " preUnlockDelta=%.2fs (%s)", deltaMs / 1000f, firstPreUnlockSignalKind)
            : " preUnlockDelta=none";
        recordEvent(uptimeMs, "UNLOCK", (detail == null ? "" : detail) + suffix);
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

    public synchronized int eventCount() { return events.size(); }
    public synchronized int sessionWatcherTouches() { return sessionWatcherTouches; }
    public synchronized int sessionA11yEvents() { return sessionA11yEvents; }
    public synchronized int sessionScannerNodes() { return sessionScannerNodes; }
    public synchronized int sessionHbmReadings() { return sessionHbmReadings; }
    public synchronized long lastPreUnlockDeltaMs() { return lastPreUnlockDeltaMs; }

    public synchronized void clear() {
        events.clear();
        a11yCounts.clear();
        nodeDumps.clear();
        lastWindows = Collections.emptyList();
        lastSnapshotReason = "";
        lastOurMaxLayer = -1;
        sessionStartMs = 0L;
        sessionWatcherTouches = 0;
        sessionA11yEvents = 0;
        sessionScannerNodes = 0;
        sessionHbmReadings = 0;
        firstPreUnlockSignalMs = -1L;
        firstPreUnlockSignalKind = "";
        lastPreUnlockDeltaMs = -1L;
        lastPreUnlockSignalKind = "";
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
        sb.append("Watcher: accepted ").append(totalWatcherAccepted)
          .append(" / rejected ").append(totalWatcherRejected)
          .append(" / canceled ").append(totalCanceled)
          .append(" | touch-area downs ").append(totalTouchAreaDowns)
          .append(" (session: accepted ").append(sessionWatcherAccepted)
          .append(" / rejected ").append(sessionWatcherRejected)
          .append(" / canceled ").append(sessionCanceled).append(")\n");
        sb.append("Сигналы до разблокировки: watcher ").append(sessionWatcherTouches)
          .append(" / a11y-events ").append(sessionA11yEvents)
          .append(" / scanner-nodes ").append(sessionScannerNodes)
          .append(" / hbm ").append(sessionHbmReadings).append("\n");
        if (lastPreUnlockDeltaMs >= 0L) {
            sb.append(String.format(Locale.US, "Первый сигнал до разблокировки: %s (за %.2fs до unlock)\n",
                lastPreUnlockSignalKind, lastPreUnlockDeltaMs / 1000f));
        } else if (firstPreUnlockSignalMs >= 0L) {
            sb.append("Первый сигнал в сессии: ").append(firstPreUnlockSignalKind).append(" (разблокировки ещё не было)\n");
        } else {
            sb.append("Первый сигнал до разблокировки: нет\n");
        }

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

        sb.append("\n--- A11y Events Summary (").append(sessionA11yEvents).append(" total, ")
          .append(a11yCounts.size()).append(" buckets) ---\n");
        if (a11yCounts.isEmpty()) {
            sb.append("(none captured)\n");
        } else {
            List<Map.Entry<String, Integer>> entries = new ArrayList<>(a11yCounts.entrySet());
            Collections.sort(entries, new Comparator<Map.Entry<String, Integer>>() {
                @Override
                public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                    return Integer.compare(b.getValue(), a.getValue());
                }
            });
            int shown = 0;
            for (Map.Entry<String, Integer> en : entries) {
                if (++shown > 24) break;
                sb.append("  ").append(en.getKey()).append(" x").append(en.getValue()).append("\n");
            }
        }

        sb.append("\n--- Scanner-Zone SystemUI Nodes (").append(nodeDumps.size()).append(" dumps) ---\n");
        if (nodeDumps.isEmpty()) {
            sb.append("(none captured)\n");
        } else {
            long base = sessionStartMs;
            for (NodeDump nd : nodeDumps) {
                float relSec = base > 0L ? (nd.uptimeMs - base) / 1000f : 0f;
                sb.append(String.format(Locale.US, "  [+%5.2fs %s] (%d nodes)\n", relSec, nd.why, nd.lines.size()));
                for (String line : nd.lines) {
                    sb.append("    ").append(line).append("\n");
                }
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
