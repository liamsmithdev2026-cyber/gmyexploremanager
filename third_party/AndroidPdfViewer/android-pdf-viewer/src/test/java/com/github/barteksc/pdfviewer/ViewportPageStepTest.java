// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import com.github.barteksc.pdfviewer.support.PdfiumTestSupport;
import com.shockwave.pdfium.util.Size;
import org.junit.Test;
import static org.junit.Assert.*;

public class ViewportPageStepTest extends PdfiumTestSupport.InitializedTest {
    @Test
    public void handleDragsMoveInWholePagesAndKeepTheSpotInThePage() {
        PdfFile file = PdfFileTestSupport.uniform(5, 100, 400)
                .view(100, 400).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        float fraction = ViewportMath.pageStepFraction(file, 100, 400, 1, true, 0, -450);
        assertEquals(0.625f, fraction, 0f);
        assertEquals(-850f, ViewportMath.pageStepOffset(file, 100, 400, 1, true, 0.5f, fraction), 0f);
        assertEquals(-850f, ViewportMath.pageStepOffset(file, 100, 400, 1, true, 0.6f, fraction), 0f);
        assertEquals(-1250f, ViewportMath.pageStepOffset(file, 100, 400, 1, true, 0.7f, fraction), 0f);
    }

    @Test
    public void touchingTheHandleAtTheCurrentPositionDoesNotMoveTheDocument() {
        PdfFile file = PdfFileTestSupport.uniform(5, 100, 400)
                .view(100, 400).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        float fraction = ViewportMath.pageStepFraction(file, 100, 400, 1, true, 0, -450);
        float progress = ViewportMath.getPositionOffset(file, 100, 400, 1, true, 0, -450);
        assertEquals(-450f, ViewportMath.pageStepOffset(file, 100, 400, 1, true, progress, fraction), 0.01f);
    }

    @Test
    public void handleEndsReachTheDocumentEdges() {
        PdfFile file = PdfFileTestSupport.uniform(5, 100, 400)
                .view(100, 400).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        assertEquals(0f, ViewportMath.pageStepOffset(file, 100, 400, 1, true, 0, 0.125f), 0f);
        assertEquals(-1600f, ViewportMath.pageStepOffset(file, 100, 400, 1, true, 1, 0.125f), 0f);
    }

    @Test
    public void forwardDragsOverMixedPageHeightsKeepMovingForward() {
        PdfFile file = new PdfFileTestSupport(
                new Size(100, 1000), new Size(100, 200), new Size(100, 1000), new Size(100, 1000))
                .view(100, 800).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        float fraction = ViewportMath.pageStepFraction(file, 100, 800, 1, true, 0, -750);
        assertEquals(0.75f, fraction, 0f);
        assertEquals(-1550f, ViewportMath.pageStepOffset(file, 100, 800, 1, true, 0.42f, fraction), 0f);
    }

    @Test
    public void forwardDragsFromACenterInPageSpacingNeverMoveBackward() {
        PdfFile file = new PdfFileTestSupport(
                new Size(100, 1000), new Size(100, 10), new Size(100, 1000), new Size(100, 10), new Size(100, 10000))
                .view(100, 800).vertical(true).rtl(false).pagesPerRow(1).spacing(10).build();
        float startOffset = -622;
        float fraction = ViewportMath.pageStepFraction(file, 100, 800, 1, true, 0, startOffset);
        assertTrue("the saved spot must stay inside its page slot, read " + fraction, fraction >= 0 && fraction <= 1);

        float startProgress = ViewportMath.getPositionOffset(file, 100, 800, 1, true, 0, startOffset);
        assertEquals(startOffset, ViewportMath.pageStepOffset(file, 100, 800, 1, true, startProgress, fraction), 0.5f);

        float previous = startOffset;
        for (float progress = startProgress; progress < 1; progress += 0.0005f) {
            float offset = ViewportMath.pageStepOffset(file, 100, 800, 1, true, progress, fraction);
            assertTrue("a forward drag moved backward at progress " + progress + ", from " + previous + " to " + offset,
                    offset <= previous + 0.01f);
            previous = offset;
        }
    }

    @Test
    public void twoUpLayoutsStepByRow() {
        PdfFile file = PdfFileTestSupport.uniform(6, 100, 200)
                .view(200, 200).vertical(true).rtl(false).pagesPerRow(2).spacing(0).build();
        float fraction = ViewportMath.pageStepFraction(file, 200, 100, 1, true, 0, -250);
        assertEquals(0.5f, fraction, 0f);
        assertEquals(-250f, ViewportMath.pageStepOffset(file, 200, 100, 1, true, 0.55f, fraction), 0f);
        assertEquals(-450f, ViewportMath.pageStepOffset(file, 200, 100, 1, true, 0.8f, fraction), 0f);
    }

    @Test
    public void reversedHorizontalLayoutsStepInLayoutOrder() {
        PdfFile file = PdfFileTestSupport.uniform(3, 100, 200)
                .view(100, 200).vertical(false).rtl(true).pagesPerRow(1).spacing(0).build();
        float fraction = ViewportMath.pageStepFraction(file, 100, 200, 1, false, -140, 0);
        assertEquals(0.9f, fraction, 0.0001f);
        assertEquals(-40f, ViewportMath.pageStepOffset(file, 100, 200, 1, false, 0.1f, fraction), 0.01f);
        assertEquals(-140f, ViewportMath.pageStepOffset(file, 100, 200, 1, false, 0.3f, fraction), 0.01f);
        assertEquals(-140f, ViewportMath.pageStepOffset(file, 100, 200, 1, false, 0.45f, fraction), 0.01f);
    }
}
