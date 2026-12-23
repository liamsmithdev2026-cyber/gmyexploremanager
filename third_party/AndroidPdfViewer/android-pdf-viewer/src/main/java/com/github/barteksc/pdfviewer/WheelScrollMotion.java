// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

final class WheelScrollMotion {

    static final float TIME_CONSTANT_MS = 40f;
    static final float SETTLE_DISTANCE_PX = 0.5f;

    private float remainingX;
    private float remainingY;
    private float stepX;
    private float stepY;

    boolean isActive() {
        return remainingX != 0f || remainingY != 0f;
    }

    void add(float dx, float dy) {
        remainingX = combine(remainingX, dx);
        remainingY = combine(remainingY, dy);
    }

    void step(long elapsedMs) {
        float fraction = elapsedMs <= 0 ? 0f : (float) (1 - Math.exp(-elapsedMs / TIME_CONSTANT_MS));
        stepX = take(remainingX, fraction);
        stepY = take(remainingY, fraction);
        remainingX -= stepX;
        remainingY -= stepY;
    }

    float stepX() {
        return stepX;
    }

    float stepY() {
        return stepY;
    }

    void applied(float fromX, float toX, float fromY, float toY) {
        if (toX != fromX + stepX) {
            remainingX = 0f;
        }
        if (toY != fromY + stepY) {
            remainingY = 0f;
        }
    }

    void cancel() {
        remainingX = 0f;
        remainingY = 0f;
        stepX = 0f;
        stepY = 0f;
    }

    private static float combine(float remaining, float delta) {
        if (delta == 0f) {
            return remaining;
        }
        if (remaining != 0f && Math.signum(remaining) != Math.signum(delta)) {
            return delta;
        }
        return remaining + delta;
    }

    private static float take(float remaining, float fraction) {
        float step = remaining * fraction;
        return Math.abs(remaining - step) < SETTLE_DISTANCE_PX ? remaining : step;
    }
}
