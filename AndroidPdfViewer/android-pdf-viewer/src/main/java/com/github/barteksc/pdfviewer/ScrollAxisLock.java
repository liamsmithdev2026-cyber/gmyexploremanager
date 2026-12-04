// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

final class ScrollAxisLock {

    private static final float HORIZONTAL_START_RATIO = 1.75f;
    private static final float CORRECTION_RATIO = 1.25f;
    private static final float CORRECTION_START_SLOPS = 2f;
    private static final float CORRECTION_END_SLOPS = 4f;
    private static final float CHALLENGE_DRAIN = 0.75f;
    private static final float CHALLENGE_SLOPS = 3f;

    private enum Axis { UNDECIDED, VERTICAL, HORIZONTAL, FREE }

    private final float touchSlop;
    private Axis axis = Axis.UNDECIDED;
    private float travelled;
    private boolean confirmed;
    private float challenge;
    private boolean anchored;
    private boolean anchorUsable = true;
    private float anchorX;
    private float anchorY;
    private boolean returnsX;
    private boolean returnsY;

    ScrollAxisLock(float touchSlop) {
        this.touchSlop = touchSlop;
    }

    void reset() {
        axis = Axis.UNDECIDED;
        travelled = 0f;
        confirmed = false;
        challenge = 0f;
        anchored = false;
        anchorUsable = true;
        returnsX = false;
        returnsY = false;
    }

    void forgetAnchor() {
        anchorUsable = false;
    }

    void track(float totalX, float totalY, float distanceX, float distanceY, float offsetX, float offsetY) {
        returnsX = false;
        returnsY = false;
        if (!anchored) {
            anchored = true;
            anchorX = offsetX;
            anchorY = offsetY;
        }
        if (axis == Axis.UNDECIDED) {
            if (Math.hypot(totalX, totalY) < touchSlop) {
                return;
            }
            axis = Math.abs(totalX) > HORIZONTAL_START_RATIO * Math.abs(totalY) ? Axis.HORIZONTAL : Axis.VERTICAL;
        }
        if (axis == Axis.FREE) {
            return;
        }
        travelled += (float) Math.hypot(distanceX, distanceY);
        if (!confirmed && travelled >= CORRECTION_START_SLOPS * touchSlop) {
            correct(totalX, totalY);
            confirmed = travelled >= CORRECTION_END_SLOPS * touchSlop;
        }
        if (axis == Axis.VERTICAL) {
            challenge(distanceX, distanceY);
        } else {
            challenge(distanceY, distanceX);
        }
    }

    private void correct(float totalX, float totalY) {
        if (axis == Axis.VERTICAL && Math.abs(totalX) > CORRECTION_RATIO * Math.abs(totalY)) {
            switchTo(Axis.HORIZONTAL);
        } else if (axis == Axis.HORIZONTAL && Math.abs(totalY) > CORRECTION_RATIO * Math.abs(totalX)) {
            switchTo(Axis.VERTICAL);
        }
    }

    private void challenge(float crossDistance, float lockedDistance) {
        challenge = Math.max(0f, challenge + Math.abs(crossDistance) - CHALLENGE_DRAIN * Math.abs(lockedDistance));
        if (challenge >= CHALLENGE_SLOPS * touchSlop) {
            axis = Axis.FREE;
            challenge = 0f;
        }
    }

    private void switchTo(Axis next) {
        axis = next;
        challenge = 0f;
        returnsX = anchorUsable && next == Axis.VERTICAL;
        returnsY = anchorUsable && next == Axis.HORIZONTAL;
    }

    float lockedX(float distanceX) {
        return axis == Axis.HORIZONTAL || axis == Axis.FREE ? distanceX : 0f;
    }

    float lockedY(float distanceY) {
        return axis == Axis.HORIZONTAL ? 0f : distanceY;
    }

    float heldOffsetX(float offsetX) {
        return returnsX ? anchorX : offsetX;
    }

    float heldOffsetY(float offsetY) {
        return returnsY ? anchorY : offsetY;
    }
}
