package com.winkturner;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Draws the floating control panel above all apps and performs the simulated taps.
 * Also handles "Tap points" mode: two draggable L/R circles that set where taps land.
 */
public class WinkAccessibilityService extends AccessibilityService implements AppState.Listener {
    static WinkAccessibilityService instance;

    private static final int COLOR_PANEL = 0xDD222222;
    private static final int COLOR_FLASH = 0xDD1E88E5;
    private static final int COLOR_SAVED = 0xDD2E7D32;
    private static final int COLOR_RUNNING = 0xFF66BB6A;
    private static final int COLOR_STANDBY = 0xFFBDBDBD;
    private static final int COLOR_OFF = 0xFFEF5350;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private float density;

    private LinearLayout panel;
    private WindowManager.LayoutParams panelParams;
    private GradientDrawable panelBackground;
    private TextView statusText;
    private TextView debugText;
    private Button modeButton;
    private Button pointsButton;

    private TextView leftMarker, rightMarker;
    private WindowManager.LayoutParams leftParams, rightParams;

    @Override
    protected void onServiceConnected() {
        instance = this;
        windowManager = getSystemService(WindowManager.class);
        density = getResources().getDisplayMetrics().density;
        createPanel();
        AppState.addListener(this);
        refresh();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}

    @Override
    public void onDestroy() {
        AppState.removeListener(this);
        removeMarkers();
        if (panel != null) {
            try { windowManager.removeView(panel); } catch (Exception ignored) {}
            panel = null;
        }
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onModeChanged(AppState.Mode mode) {
        refresh();
    }

    // ---------- Panel ----------

    private void createPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(10);
        panel.setPadding(pad, pad, pad, pad);
        panelBackground = new GradientDrawable();
        panelBackground.setColor(COLOR_PANEL);
        panelBackground.setCornerRadius(dp(12));
        panel.setBackground(panelBackground);

        statusText = new TextView(this);
        statusText.setTypeface(Typeface.DEFAULT_BOLD);
        statusText.setTextSize(16);
        statusText.setPadding(0, 0, 0, dp(4));
        panel.addView(statusText);

        debugText = new TextView(this);
        debugText.setTextColor(Color.WHITE);
        debugText.setTextSize(13);
        debugText.setTypeface(Typeface.MONOSPACE);
        panel.addView(debugText);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        modeButton = new Button(this);
        modeButton.setOnClickListener(v -> toggleMode());
        pointsButton = new Button(this);
        pointsButton.setText("Tap points");
        pointsButton.setOnClickListener(v -> toggleCalibration());
        row.addView(modeButton);
        row.addView(pointsButton);
        panel.addView(row);

        panelParams = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT);
        panelParams.x = dp(16);
        panelParams.y = dp(120);

        // Drag the whole panel by its status line
        statusText.setOnTouchListener(new DragListener(panel, panelParams));
        windowManager.addView(panel, panelParams);
    }

    void refresh() {
        if (panel == null) return;
        if (!AppState.isCameraServiceRunning()) {
            statusText.setText("● CAMERA OFF");
            statusText.setTextColor(COLOR_OFF);
            debugText.setText("Start it in the WinkTurner app");
            modeButton.setText("Run");
        } else if (AppState.getMode() == AppState.Mode.RUNNING) {
            statusText.setText("● RUNNING");
            statusText.setTextColor(COLOR_RUNNING);
            modeButton.setText("Standby");
        } else {
            statusText.setText("● STANDBY");
            statusText.setTextColor(COLOR_STANDBY);
            debugText.setText("Camera paused");
            modeButton.setText("Run");
        }
    }

    void showDebug(String text) {
        if (panel != null && AppState.getMode() == AppState.Mode.RUNNING) debugText.setText(text);
    }

    private void toggleMode() {
        if (leftMarker != null) finishCalibration();
        if (!AppState.isCameraServiceRunning()) {
            flash(COLOR_OFF);
            return;
        }
        AppState.setMode(AppState.getMode() == AppState.Mode.RUNNING
                ? AppState.Mode.STANDBY : AppState.Mode.RUNNING);
    }

    private void flash(int color) {
        panelBackground.setColor(color);
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(() -> panelBackground.setColor(COLOR_PANEL), 300);
    }

    // ---------- Tapping ----------

    void tap(WinkDetector.Side side) {
        Prefs p = Prefs.load(this);
        Point size = screenSize();
        boolean left = side == WinkDetector.Side.LEFT;
        float x = (left ? p.leftX : p.rightX) * size.x;
        float y = (left ? p.leftY : p.rightY) * size.y;

        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50))
                .build();
        dispatchGesture(gesture, null, null);
        flash(COLOR_FLASH);
    }

    // ---------- Tap point setup ----------

    private void toggleCalibration() {
        if (leftMarker == null) startCalibration();
        else finishCalibration();
    }

    private void startCalibration() {
        AppState.setMode(AppState.Mode.STANDBY); // no taps while setting points
        Prefs p = Prefs.load(this);
        Point size = screenSize();
        int m = dp(56);

        leftMarker = makeMarker("L");
        leftParams = overlayParams(m, m);
        leftMarker.setOnTouchListener(new DragListener(leftMarker, leftParams));
        windowManager.addView(leftMarker, leftParams);
        placeAt(leftMarker, leftParams, p.leftX * size.x, p.leftY * size.y);

        rightMarker = makeMarker("R");
        rightParams = overlayParams(m, m);
        rightMarker.setOnTouchListener(new DragListener(rightMarker, rightParams));
        windowManager.addView(rightMarker, rightParams);
        placeAt(rightMarker, rightParams, p.rightX * size.x, p.rightY * size.y);

        pointsButton.setText("Save points");
        debugText.setText("Drag L and R, then Save");
    }

    private void finishCalibration() {
        Prefs p = Prefs.load(this);
        Point size = screenSize();
        float[] l = centerOf(leftMarker, size);
        float[] r = centerOf(rightMarker, size);
        p.leftX = l[0];
        p.leftY = l[1];
        p.rightX = r[0];
        p.rightY = r[1];
        p.save(this);

        removeMarkers();
        pointsButton.setText("Tap points");
        refresh();
        flash(COLOR_SAVED);
    }

    /** Moves a marker so its centre sits exactly on (cx, cy) in screen pixels. */
    private void placeAt(View marker, WindowManager.LayoutParams lp, float cx, float cy) {
        lp.x = Math.round(cx - lp.width / 2f);
        lp.y = Math.round(cy - lp.height / 2f);
        windowManager.updateViewLayout(marker, lp);
        // Correct for any system offset (status bar etc.) once the window is on screen
        marker.post(() -> {
            if (marker.getParent() == null) return;
            int[] loc = new int[2];
            marker.getLocationOnScreen(loc);
            lp.x += Math.round(cx - (loc[0] + lp.width / 2f));
            lp.y += Math.round(cy - (loc[1] + lp.height / 2f));
            windowManager.updateViewLayout(marker, lp);
        });
    }

    private float[] centerOf(View v, Point size) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        float cx = loc[0] + v.getWidth() / 2f;
        float cy = loc[1] + v.getHeight() / 2f;
        return new float[] { clamp(cx / size.x), clamp(cy / size.y) };
    }

    private void removeMarkers() {
        if (leftMarker != null) {
            try { windowManager.removeView(leftMarker); } catch (Exception ignored) {}
        }
        if (rightMarker != null) {
            try { windowManager.removeView(rightMarker); } catch (Exception ignored) {}
        }
        leftMarker = null;
        rightMarker = null;
    }

    private TextView makeMarker(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(20);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x991E88E5);
        bg.setStroke(dp(3), Color.WHITE);
        t.setBackground(bg);
        return t;
    }

    // ---------- Helpers ----------

    private WindowManager.LayoutParams overlayParams(int width, int height) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        return lp;
    }

    @SuppressWarnings("deprecation")
    private Point screenSize() {
        Display d = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        Point p = new Point();
        d.getRealSize(p); // full screen in the current orientation, same coordinates as taps
        return p;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /** Lets the user drag an overlay window with a finger. */
    private class DragListener implements View.OnTouchListener {
        private final View view;
        private final WindowManager.LayoutParams lp;
        private float downX, downY;
        private int startX, startY;

        DragListener(View view, WindowManager.LayoutParams lp) {
            this.view = view;
            this.lp = lp;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = lp.x;
                    startY = lp.y;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    lp.x = startX + Math.round(e.getRawX() - downX);
                    lp.y = startY + Math.round(e.getRawY() - downY);
                    windowManager.updateViewLayout(view, lp);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.performClick();
                    return true;
                default:
                    return false;
            }
        }
    }
}
