package com.winkturner;

/**
 * Turns per-frame eye-open values into wink events.
 * A wink = one eye closed AND the other eye open, held for holdMs.
 * Normal blinks close both eyes, so they never match.
 */
public final class WinkDetector {
    public enum Side { NONE, LEFT, RIGHT }

    private Side current = Side.NONE;
    private long since = 0;
    private boolean fired = false;
    private long lastFire = -100_000;

    /** Returns LEFT or RIGHT exactly once per wink, otherwise NONE. */
    public Side update(float leftOpen, float rightOpen, long nowMs, Prefs p) {
        Side candidate = Side.NONE;
        if (leftOpen < p.closedThreshold && rightOpen > p.openThreshold) {
            candidate = Side.LEFT;
        } else if (rightOpen < p.closedThreshold && leftOpen > p.openThreshold) {
            candidate = Side.RIGHT;
        }

        if (candidate != current) {
            current = candidate;
            since = nowMs;
            fired = false;
            return Side.NONE;
        }

        if (candidate != Side.NONE && !fired
                && nowMs - since >= p.holdMs
                && nowMs - lastFire >= p.cooldownMs) {
            fired = true; // holding the wink longer won't turn more pages
            lastFire = nowMs;
            return candidate;
        }
        return Side.NONE;
    }

    public void reset() {
        current = Side.NONE;
        fired = false;
    }
}
