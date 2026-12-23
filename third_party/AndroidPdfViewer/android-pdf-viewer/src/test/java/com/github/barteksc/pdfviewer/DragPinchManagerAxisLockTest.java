// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import static com.github.barteksc.pdfviewer.GestureTestSupport.event;

import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import org.junit.Test;

public class DragPinchManagerAxisLockTest extends GestureTestSupport.GestureTest {

    private void enableSwiping(boolean freeScrollMode) {
        pdfView.pdfFile = mock(PdfFile.class);
        when(pdfView.isSwipeEnabled()).thenReturn(true);
        when(pdfView.isSwipeVertical()).thenReturn(true);
        when(pdfView.isFreeScrollMode()).thenReturn(freeScrollMode);
    }

    private void pageIsAt(float offsetX, float offsetY) {
        when(pdfView.getCurrentXOffset()).thenReturn(offsetX);
        when(pdfView.getCurrentYOffset()).thenReturn(offsetY);
    }

    @Test
    public void aHorizontalDragDoesNotMoveTheViewUpOrDown() {
        enableSwiping(true);
        pageIsAt(-100f, -300f);

        manager.onScroll(event(0f, 0f), event(-40f, -10f), 40f, 10f);

        verify(pdfView).moveTo(-140f, -300f);
    }

    @Test
    public void aVerticalDragDoesNotMoveTheViewSideways() {
        enableSwiping(true);
        pageIsAt(-100f, -300f);

        manager.onScroll(event(0f, 0f), event(-10f, -40f), 10f, 40f);

        verify(pdfView).moveTo(-100f, -340f);
    }

    @Test
    public void aSidewaysDragThatStartsWithAVerticalRollReturnsTheViewToItsStartingHeight() {
        enableSwiping(true);
        MotionEvent down = event(0f, 0f);
        pageIsAt(-100f, -300f);
        manager.onScroll(down, event(-5f, -7f), 5f, 7f);
        verify(pdfView).moveTo(-100f, -307f);
        pageIsAt(-100f, -307f);

        manager.onScroll(down, event(-15f, -8f), 10f, 1f);

        verify(pdfView).moveTo(-110f, -300f);
    }

    @Test
    public void aPinchStopsALaterAxisSwitchFromReturningTheView() {
        enableSwiping(true);
        MotionEvent down = event(0f, 0f);
        pageIsAt(-100f, -300f);
        manager.onScroll(down, event(-5f, -7f), 5f, 7f);
        pageIsAt(-100f, -307f);
        manager.onScaleBegin(mock(ScaleGestureDetector.class));

        manager.onScroll(down, event(-15f, -8f), 10f, 1f);

        verify(pdfView).moveTo(-110f, -307f);
    }

    @Test
    public void withoutFreeScrollModeADragMovesBothAxes() {
        enableSwiping(false);

        manager.onScroll(event(0f, 0f), event(-40f, -10f), 40f, 10f);

        verify(pdfView).moveRelativeTo(-40f, -10f);
        verify(pdfView, never()).moveTo(anyFloat(), anyFloat());
    }

    @Test
    public void cancelResetsTheLockBeforeTheNextGesture() {
        enableSwiping(true);
        MotionEvent down = event(0f, 0f);
        manager.onScroll(down, event(-40f, 0f), 40f, 0f);
        verify(pdfView).moveTo(-40f, 0f);
        MotionEvent cancel = event(-40f, 0f);
        when(cancel.getActionMasked()).thenReturn(MotionEvent.ACTION_CANCEL);

        manager.onTouch(pdfView, cancel);
        manager.onScroll(down, event(-10f, -40f), 10f, 40f);

        verify(pdfView).moveTo(0f, -40f);
    }

    @Test
    public void aHorizontalFlingKeepsOnlyItsHorizontalVelocity() {
        enableSwiping(true);
        MotionEvent down = event(0f, 0f);
        MotionEvent up = event(-40f, 10f);
        manager.onScroll(down, up, 40f, -10f);

        manager.onFling(down, up, -900f, 200f);

        verify(animationManager).startFlingAnimation(0, 0, -900, 0, 0, 0, 0, 0);
    }

    @Test
    public void aVerticalFlingKeepsOnlyItsVerticalVelocity() {
        enableSwiping(true);
        MotionEvent down = event(0f, 0f);
        MotionEvent up = event(10f, -40f);
        manager.onScroll(down, up, -10f, 40f);

        manager.onFling(down, up, 200f, -900f);

        verify(animationManager).startFlingAnimation(0, 0, 0, -900, 0, 0, 0, 0);
    }
}
