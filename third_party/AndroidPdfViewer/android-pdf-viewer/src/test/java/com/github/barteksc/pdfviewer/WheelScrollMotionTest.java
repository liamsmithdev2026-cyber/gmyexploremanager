// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WheelScrollMotionTest {

    private static final float DELTA = 0.001f;

    @Test
    public void idleUntilDistanceIsAdded() {
        WheelScrollMotion motion = new WheelScrollMotion();
        assertFalse(motion.isActive());
        motion.add(0f, 0f);
        assertFalse(motion.isActive());
        motion.add(0f, 120f);
        assertTrue(motion.isActive());
    }

    @Test
    public void firstFrameMovesPartOfTheDistance() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(0f, 120f);
        motion.step(16);
        float expected = (float) (120 * (1 - Math.exp(-16 / WheelScrollMotion.TIME_CONSTANT_MS)));
        assertEquals(expected, motion.stepY(), DELTA);
        assertEquals(0f, motion.stepX(), DELTA);
        assertTrue(motion.stepY() > 0f && motion.stepY() < 120f);
        assertTrue(motion.isActive());
    }

    @Test
    public void framesAddUpToTheWholeDistanceAndStop() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(-30f, 168f);
        float movedX = 0f;
        float movedY = 0f;
        int frames = 0;
        while (motion.isActive() && frames < 200) {
            motion.step(16);
            movedX += motion.stepX();
            movedY += motion.stepY();
            frames++;
        }
        assertFalse(motion.isActive());
        assertEquals(-30f, movedX, DELTA);
        assertEquals(168f, movedY, DELTA);
        assertTrue("finished in " + frames + " frames", frames <= 20);
    }

    @Test
    public void zeroElapsedTimeMovesNothing() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(0f, 100f);
        motion.step(0);
        assertEquals(0f, motion.stepY(), DELTA);
        assertTrue(motion.isActive());
    }

    @Test
    public void longFrameGapFinishesTheScroll() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(0f, 100f);
        motion.step(2_000);
        assertEquals(100f, motion.stepY(), DELTA);
        assertFalse(motion.isActive());
    }

    @Test
    public void moreDistanceInTheSameDirectionAddsUp() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(0f, 100f);
        motion.step(16);
        float first = motion.stepY();
        motion.add(0f, 100f);
        motion.step(2_000);
        assertEquals(200f - first, motion.stepY(), DELTA);
    }

    @Test
    public void reversingDirectionDropsTheRestOfTheOldScroll() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(40f, 100f);
        motion.step(16);
        motion.add(0f, -50f);
        motion.step(2_000);
        assertEquals(-50f, motion.stepY(), DELTA);
        assertTrue(motion.stepX() > 0f);
        assertFalse(motion.isActive());
    }

    @Test
    public void clampedAxisStopsWhileTheOtherContinues() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(60f, 100f);
        motion.step(16);
        motion.applied(0f, motion.stepX(), 0f, 0f);
        motion.step(2_000);
        assertEquals(0f, motion.stepY(), DELTA);
        assertTrue(motion.stepX() > 0f);
        assertFalse(motion.isActive());
    }

    @Test
    public void roundedMoveFarIntoTheDocumentKeepsScrolling() {
        WheelScrollMotion motion = new WheelScrollMotion();
        float from = -1_000_000f;
        motion.add(0f, -120f);
        motion.step(16);
        motion.step(16);
        float landed = from + motion.stepY();
        assertTrue(landed - from != motion.stepY());
        motion.applied(0f, 0f, from, landed);
        assertTrue(motion.isActive());
    }

    @Test
    public void fullyAppliedStepKeepsScrolling() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(0f, -100f);
        motion.step(16);
        motion.applied(0f, 0f, 0f, motion.stepY());
        assertTrue(motion.isActive());
    }

    @Test
    public void cancelStopsTheScroll() {
        WheelScrollMotion motion = new WheelScrollMotion();
        motion.add(10f, 100f);
        motion.step(16);
        motion.cancel();
        assertFalse(motion.isActive());
        assertEquals(0f, motion.stepX(), DELTA);
        assertEquals(0f, motion.stepY(), DELTA);
    }
}
