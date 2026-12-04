// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ScrollAxisLockTest {

    private static final float TOUCH_SLOP = 8f;

    private final ScrollAxisLock lock = new ScrollAxisLock(TOUCH_SLOP);
    private float fingerX;
    private float fingerY;
    private float pageX;
    private float pageY;

    private void drag(float dx, float dy) {
        fingerX += dx;
        fingerY += dy;
        lock.track(fingerX, fingerY, -dx, -dy, pageX, pageY);
        pageX = lock.heldOffsetX(pageX) - lock.lockedX(-dx);
        pageY = lock.heldOffsetY(pageY) - lock.lockedY(-dy);
    }

    private void drag(int times, float dx, float dy) {
        for (int step = 0; step < times; step++) {
            drag(dx, dy);
        }
    }

    private void liftAndTouchAgain() {
        lock.reset();
        fingerX = 0f;
        fingerY = 0f;
    }

    private void assertPageAt(float x, float y) {
        assertEquals("page x", x, pageX, 0.001f);
        assertEquals("page y", y, pageY, 0.001f);
    }

    @Test
    public void movementBelowTheTouchSlopMovesOnlyUpAndDown() {
        drag(5f, 3f);

        assertPageAt(0f, 3f);
    }

    @Test
    public void aVerticalDragIgnoresSidewaysDrift() {
        drag(2f, 8f);
        drag(20, 3f, 10f);

        assertPageAt(0f, 208f);
    }

    @Test
    public void aLevelDragIgnoresUpAndDownDrift() {
        drag(9f, 1f);
        drag(20, 10f, 2f);

        assertPageAt(209f, 0f);
    }

    @Test
    public void anEvenDiagonalStartsOnTheVerticalAxis() {
        drag(8f, 8f);

        assertPageAt(0f, 8f);
    }

    @Test
    public void aSidewaysDragThatStartsWithAVerticalRollReturnsThePageAndLocksHorizontal() {
        drag(5f, 7f);
        assertPageAt(0f, 7f);

        drag(10f, 1f);
        assertPageAt(10f, 0f);

        drag(10, 10f, 2f);
        assertPageAt(110f, 0f);
    }

    @Test
    public void aVerticalDragThatStartsWithASidewaysRollReturnsThePageAndLocksVertical() {
        drag(9f, 2f);
        assertPageAt(9f, 0f);

        drag(1f, 12f);
        assertPageAt(0f, 12f);

        drag(5, 2f, 10f);
        assertPageAt(0f, 62f);
    }

    @Test
    public void aSteadySidewaysSwipeAtThirtyFiveDegreesLocksHorizontal() {
        drag(8.2f, 5.7f);
        assertPageAt(0f, 5.7f);

        drag(11, 8.2f, 5.7f);

        assertPageAt(11 * 8.2f, 0f);
    }

    @Test
    public void aFastSidewaysSwipeIsCorrectedBeforeThePageMoves() {
        drag(30f, 21f);

        assertPageAt(30f, 0f);
    }

    @Test
    public void aSteepDragStaysVerticalThroughTheCorrection() {
        drag(12, 6f, 8f);

        assertPageAt(0f, 96f);
    }

    @Test
    public void theCorrectionIsClosedJustAfterFourSlopsOfTravel() {
        drag(0f, 8f);
        drag(0f, 10f);
        drag(0f, -15f);

        drag(12f, 0f);

        assertPageAt(0f, 3f);
    }

    @Test
    public void turningSidewaysDuringAVerticalDragReleasesBothAxes() {
        drag(0f, 40f);
        drag(2, 8f, 0f);
        assertPageAt(0f, 40f);

        drag(8f, 0f);
        assertPageAt(8f, 40f);

        drag(5, 10f, 6f);
        assertPageAt(58f, 70f);
    }

    @Test
    public void turningUpOrDownDuringASidewaysDragReleasesBothAxes() {
        drag(40f, 0f);
        drag(2, 0f, 8f);
        assertPageAt(40f, 0f);

        drag(0f, 8f);
        assertPageAt(40f, 8f);

        drag(5, 6f, 10f);
        assertPageAt(70f, 58f);
    }

    @Test
    public void releasingTheLockLeavesThePageWhereItIs() {
        drag(0f, 40f);
        drag(3, 8f, 2f);
        assertPageAt(0f, 46f);

        drag(8f, 2f);

        assertPageAt(8f, 48f);
    }

    @Test
    public void aReleasedDragFollowsEveryLaterTurn() {
        drag(0f, 40f);
        drag(3, 8f, 0f);
        assertPageAt(8f, 40f);

        drag(4, 0f, 10f);
        drag(4, -10f, 0f);
        drag(4, 7f, -7f);

        assertPageAt(-4f, 52f);
    }

    @Test
    public void sidewaysWobbleDuringAVerticalDragNeverReleasesTheLock() {
        drag(0f, 40f);

        drag(50, 7f, 10f);

        assertPageAt(0f, 540f);
    }

    @Test
    public void upAndDownWobbleDuringASidewaysDragNeverReleasesTheLock() {
        drag(40f, 0f);

        drag(50, 10f, 7f);

        assertPageAt(540f, 0f);
    }

    @Test
    public void aSustainedDiagonalReleasesBothAxes() {
        drag(0f, 40f);
        drag(9, 10f, 10f);
        assertPageAt(0f, 130f);

        drag(10f, 10f);
        assertPageAt(10f, 140f);

        drag(3, 10f, -10f);
        assertPageAt(40f, 110f);
    }

    @Test
    public void aStartJustFlatterThanTheHorizontalRatioLocksHorizontal() {
        drag(8.8f, 5f);

        assertPageAt(8.8f, 0f);
    }

    @Test
    public void aStartJustSteeperThanTheHorizontalRatioLocksVertical() {
        drag(8.7f, 5f);

        assertPageAt(0f, 5f);
    }

    @Test
    public void theCorrectionWaitsForTwoSlopsOfTravel() {
        drag(9f, 6f);
        drag(4f, 2.6f);
        assertPageAt(0f, 8.6f);

        drag(1f, 0.6f);

        assertPageAt(1f, 0f);
    }

    @Test
    public void theCorrectionSwitchesJustAboveItsRatio() {
        drag(0f, 8f);

        drag(10.1f, 0f);

        assertPageAt(10.1f, 0f);
    }

    @Test
    public void theCorrectionHoldsJustBelowItsRatio() {
        drag(0f, 8f);

        drag(9.9f, 0f);

        assertPageAt(0f, 8f);
    }

    @Test
    public void theCorrectionIsStillOpenJustBeforeFourSlopsOfTravel() {
        drag(0f, 8f);
        drag(0f, 9f);
        drag(0f, -14f);

        drag(12f, 0f);

        assertPageAt(12f, 0f);
    }

    @Test
    public void aVerticalLockReleasesAtExactlyThreeSlopsOfSidewaysMovement() {
        drag(0f, 40f);
        drag(23.9f, 0f);
        assertPageAt(0f, 40f);

        drag(0.2f, 0f);

        assertPageAt(0.2f, 40f);
    }

    @Test
    public void aHorizontalLockReleasesAtExactlyThreeSlopsOfVerticalMovement() {
        drag(40f, 0f);
        drag(0f, 23.9f);
        assertPageAt(40f, 0f);

        drag(0f, 0.2f);

        assertPageAt(40f, 0.2f);
    }

    @Test
    public void movementAlongTheLockedAxisDrainsThreeQuartersOfItsLengthFromTheRelease() {
        drag(0f, 40f);
        drag(47, 8f, 10f);
        assertPageAt(0f, 510f);

        drag(8f, 10f);

        assertPageAt(8f, 520f);
    }

    @Test
    public void aReleasedDragKeepsBothFlingVelocities() {
        drag(0f, 40f);
        drag(3, 8f, 0f);

        assertEquals(200f, lock.lockedX(200f), 0f);
        assertEquals(-900f, lock.lockedY(-900f), 0f);
    }

    @Test
    public void aNewTouchStartsUndecided() {
        drag(40f, 0f);
        liftAndTouchAgain();

        drag(2f, 8f);
        drag(3f, 10f);

        assertPageAt(40f, 18f);
    }

    @Test
    public void aForgottenAnchorLeavesThePageWhereTheSwitchFoundIt() {
        drag(5f, 7f);
        lock.forgetAnchor();

        drag(10f, 1f);

        assertPageAt(10f, 7f);
    }

    @Test
    public void aLockedAxisKeepsOnlyItsOwnFlingVelocity() {
        drag(40f, 0f);
        assertEquals(-900f, lock.lockedX(-900f), 0f);
        assertEquals(0f, lock.lockedY(200f), 0f);

        liftAndTouchAgain();
        drag(0f, 40f);
        assertEquals(0f, lock.lockedX(200f), 0f);
        assertEquals(-900f, lock.lockedY(-900f), 0f);
    }
}
