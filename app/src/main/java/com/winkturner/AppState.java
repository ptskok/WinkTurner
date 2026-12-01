package com.winkturner;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Shared state between the camera service and the accessibility service. Used on the main thread only. */
public final class AppState {
    public enum Mode { STANDBY, RUNNING }

    public interface Listener {
        void onModeChanged(Mode mode);
    }

    private static Mode mode = Mode.STANDBY;
    private static boolean cameraServiceRunning = false;
    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private AppState() {}

    public static Mode getMode() {
        return mode;
    }

    public static void setMode(Mode newMode) {
        if (mode == newMode) return;
        mode = newMode;
        for (Listener l : listeners) l.onModeChanged(newMode);
    }

    public static boolean isCameraServiceRunning() {
        return cameraServiceRunning;
    }

    static void setCameraServiceRunning(boolean running) {
        cameraServiceRunning = running;
        if (!running) setMode(Mode.STANDBY);
        WinkAccessibilityService svc = WinkAccessibilityService.instance;
        if (svc != null) svc.refresh();
    }

    public static void addListener(Listener l) {
        listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }
}
