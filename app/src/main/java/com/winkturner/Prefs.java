package com.winkturner;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * All user-adjustable settings, stored on the device.
 * Tap points are stored as fractions of the screen (0.0 = left/top edge, 1.0 = right/bottom edge),
 * so they stay correct if the screen is rotated.
 */
public final class Prefs {
    private static final String FILE = "winkturner";

    public float leftX = 0.08f, leftY = 0.5f;
    public float rightX = 0.92f, rightY = 0.5f;

    /** An eye counts as closed below this value (0 = closed, 1 = open). */
    public float closedThreshold = 0.25f;
    /** The other eye must be above this value, so normal two-eye blinks are ignored. */
    public float openThreshold = 0.60f;
    /** How long the wink must be held before it counts. */
    public int holdMs = 200;
    /** Minimum time between two page turns. */
    public int cooldownMs = 1000;
    /** Swap if the camera reports left and right the other way round. */
    public boolean swapEyes = false;

    public static Prefs load(Context c) {
        SharedPreferences p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        Prefs s = new Prefs();
        s.leftX = p.getFloat("leftX", s.leftX);
        s.leftY = p.getFloat("leftY", s.leftY);
        s.rightX = p.getFloat("rightX", s.rightX);
        s.rightY = p.getFloat("rightY", s.rightY);
        s.closedThreshold = p.getFloat("closedThreshold", s.closedThreshold);
        s.openThreshold = p.getFloat("openThreshold", s.openThreshold);
        s.holdMs = p.getInt("holdMs", s.holdMs);
        s.cooldownMs = p.getInt("cooldownMs", s.cooldownMs);
        s.swapEyes = p.getBoolean("swapEyes", s.swapEyes);
        return s;
    }

    public void save(Context c) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putFloat("leftX", leftX)
                .putFloat("leftY", leftY)
                .putFloat("rightX", rightX)
                .putFloat("rightY", rightY)
                .putFloat("closedThreshold", closedThreshold)
                .putFloat("openThreshold", openThreshold)
                .putInt("holdMs", holdMs)
                .putInt("cooldownMs", cooldownMs)
                .putBoolean("swapEyes", swapEyes)
                .apply();
    }
}
