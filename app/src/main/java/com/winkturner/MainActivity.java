package com.winkturner;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Setup screen: permissions, starting the camera service, and detection settings. */
public class MainActivity extends Activity {
    private TextView statusView;
    private EditText closedField, openField, holdField, cooldownField;
    private CheckBox swapBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);

        TextView title = text("WinkTurner", 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        statusView = text("", 16);
        root.addView(statusView);

        root.addView(button("1. Grant camera & notification permissions", v ->
                requestPermissions(new String[] {
                        Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS }, 1)));
        root.addView(button("2. Open Accessibility settings", v ->
                startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        root.addView(button("3. Start camera service", v -> startCameraService()));
        root.addView(button("Stop camera service", v -> {
            stopService(new Intent(this, CameraService.class));
            statusView.postDelayed(this::updateStatus, 300);
        }));

        root.addView(heading("Detection settings"));
        Prefs p = Prefs.load(this);
        closedField = field(root, "Eye counts as closed below (0–1)", fmt(p.closedThreshold), true);
        openField = field(root, "Other eye must be open above (0–1)", fmt(p.openThreshold), true);
        holdField = field(root, "Hold wink for (ms)", String.valueOf(p.holdMs), false);
        cooldownField = field(root, "Pause between page turns (ms)", String.valueOf(p.cooldownMs), false);
        swapBox = new CheckBox(this);
        swapBox.setText("Swap left / right eye");
        swapBox.setChecked(p.swapEyes);
        root.addView(swapBox);
        root.addView(button("Save settings", v -> saveSettings()));

        root.addView(heading("How to use"));
        root.addView(text(
                "• Do steps 1–3 once each session (step 2 only once ever).\n"
              + "• Then open your music app. The floating panel stays on top.\n"
              + "• Drag the panel by its status line.\n"
              + "• Run / Standby turns eye detection on and off.\n"
              + "• Tap points: drag the L and R circles to where your music app "
              + "turns pages, then press Save points.\n"
              + "• In Running mode the panel shows L/R values: 1.00 = eye open, 0.00 = closed. "
              + "Use them to tune the settings above.\n"
              + "• Changed settings apply the next time you press Run.", 14));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        updateStatus();
    }

    private void startCameraService() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            toast("Grant the camera permission first (step 1)");
            return;
        }
        startForegroundService(new Intent(this, CameraService.class));
        statusView.postDelayed(this::updateStatus, 300);
    }

    private void updateStatus() {
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean acc = WinkAccessibilityService.instance != null;
        boolean svc = AppState.isCameraServiceRunning();
        statusView.setText("Camera permission: " + (cam ? "✓" : "✗")
                + "\nAccessibility service: " + (acc ? "✓" : "✗ (step 2)")
                + "\nCamera service: " + (svc ? "running ✓" : "stopped"));
    }

    private void saveSettings() {
        try {
            Prefs p = Prefs.load(this);
            float closed = parseFloat(closedField);
            float open = parseFloat(openField);
            int hold = Integer.parseInt(holdField.getText().toString().trim());
            int cooldown = Integer.parseInt(cooldownField.getText().toString().trim());
            if (closed < 0 || closed > 1 || open < 0 || open > 1 || closed >= open) {
                toast("Thresholds must be 0–1, and 'closed' must be lower than 'open'");
                return;
            }
            if (hold < 0 || cooldown < 0) {
                toast("Times can't be negative");
                return;
            }
            p.closedThreshold = closed;
            p.openThreshold = open;
            p.holdMs = hold;
            p.cooldownMs = cooldown;
            p.swapEyes = swapBox.isChecked();
            p.save(this);
            toast("Saved. Applies the next time you press Run.");
        } catch (NumberFormatException e) {
            toast("Please enter valid numbers");
        }
    }

    // ---------- small UI helpers ----------

    private static float parseFloat(EditText e) {
        return Float.parseFloat(e.getText().toString().trim().replace(',', '.'));
    }

    private static String fmt(float v) {
        return String.format(Locale.US, "%.2f", v);
    }

    private TextView text(String s, float size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private TextView heading(String s) {
        TextView t = text(s, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(20), 0, dp(4));
        return t;
    }

    private Button button(String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(onClick);
        return b;
    }

    private EditText field(LinearLayout root, String label, String value, boolean decimal) {
        root.addView(text(label, 14));
        EditText e = new EditText(this);
        e.setText(value);
        e.setInputType(decimal
                ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_NUMBER);
        root.addView(e);
        return e;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
