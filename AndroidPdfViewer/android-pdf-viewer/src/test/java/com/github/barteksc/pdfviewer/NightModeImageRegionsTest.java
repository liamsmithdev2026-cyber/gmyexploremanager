// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import android.graphics.Path;
import org.junit.Test;
import org.mockito.MockedConstruction;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class NightModeImageRegionsTest {
    private static final float TOLERANCE = 0.0001f;
    private static final PdfFile.PageGeometry PAGE = new PdfFile.PageGeometry(0, 0, 600, 800, 0);

    private static float[] nativeRegion(float left, float bottom, float right, float top) {
        return new float[]{left, bottom, right, bottom, right, top, left, top, left, bottom, right, top};
    }

    private static float[] concat(float[]... parts) {
        int length = 0;
        for (float[] part : parts) {
            length += part.length;
        }
        float[] out = new float[length];
        int at = 0;
        for (float[] part : parts) {
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        return out;
    }

    @Test
    public void imageOnUnrotatedPageMapsToTopDownPageFractions() {
        float[] regions = NightModeImageRegions.fromNative(PAGE, nativeRegion(60, 100, 300, 400));
        assertArrayEquals(new float[]{
                0.1f, 0.875f, 0.5f, 0.875f, 0.5f, 0.5f, 0.1f, 0.5f,
                0.1f, 0.5f, 0.5f, 0.875f,
        }, regions, TOLERANCE);
    }

    @Test
    public void quarterTurnPageSwapsAxesUsingThePageGeometry() {
        PdfFile.PageGeometry rotated = new PdfFile.PageGeometry(0, 0, 600, 800, 1);
        float[] regions = NightModeImageRegions.fromNative(rotated, nativeRegion(60, 100, 300, 400));
        assertEquals(12, regions.length);
        assertArrayEquals(new float[]{0.125f, 0.1f, 0.5f, 0.5f},
                new float[]{regions[8], regions[9], regions[10], regions[11]}, TOLERANCE);
    }

    @Test
    public void clipBoxIsClampedToThePageAndOffPageImagesAreDropped() {
        float[] regions = NightModeImageRegions.fromNative(PAGE, concat(
                nativeRegion(-100, 700, 120, 900),
                nativeRegion(700, 100, 900, 300)));
        assertEquals(12, regions.length);
        assertArrayEquals(new float[]{0f, 0f, 0.2f, 0.125f},
                new float[]{regions[8], regions[9], regions[10], regions[11]}, TOLERANCE);
    }

    @Test
    public void clipSmallerThanTheImageLimitsTheRegion() {
        float[] values = nativeRegion(0, 0, 600, 400);
        values[8] = 100;
        values[9] = 100;
        values[10] = 200;
        values[11] = 200;
        float[] regions = NightModeImageRegions.fromNative(PAGE, values);
        assertArrayEquals(new float[]{1f / 6f, 0.75f, 1f / 3f, 0.875f},
                new float[]{regions[8], regions[9], regions[10], regions[11]}, TOLERANCE);
    }

    @Test
    public void fullPageScanKeepsTheWholePageInverted() {
        assertEquals(0, NightModeImageRegions.fromNative(PAGE, nativeRegion(0, 0, 600, 800)).length);
    }

    @Test
    public void scanSplitIntoStripsKeepsTheWholePageInverted() {
        float[] strips = concat(
                nativeRegion(0, 0, 600, 200),
                nativeRegion(0, 200, 600, 400),
                nativeRegion(0, 400, 600, 600),
                nativeRegion(0, 600, 600, 800));
        assertEquals(0, NightModeImageRegions.fromNative(PAGE, strips).length);
    }

    @Test
    public void imagesJustBelowTheScanCoverageKeepTheirColors() {
        float[] regions = NightModeImageRegions.fromNative(PAGE, nativeRegion(0, 0, 600, 630));
        assertEquals(12, regions.length);
    }

    @Test
    public void overlappingImagesAreCountedOnceForScanCoverage() {
        float[] regions = NightModeImageRegions.fromNative(PAGE, concat(
                nativeRegion(0, 0, 600, 360),
                nativeRegion(0, 0, 600, 360)));
        assertEquals(24, regions.length);
        assertEquals(0.45f, NightModeImageRegions.coverage(regions), 0.02f);
    }

    @Test
    public void rotatedImageCoverageLeavesOutItsEmptyCorners() {
        float[] diamond = {300, 0, 600, 400, 300, 800, 0, 400, 0, 0, 600, 800};
        float[] regions = NightModeImageRegions.fromNative(PAGE, diamond);
        assertEquals(12, regions.length);
        assertEquals(0.5f, NightModeImageRegions.coverage(regions), 0.03f);
    }

    @Test
    public void invalidInputGivesNoRegions() {
        assertEquals(0, NightModeImageRegions.fromNative(PAGE, null).length);
        assertEquals(0, NightModeImageRegions.fromNative(new PdfFile.PageGeometry(0, 0, 0, 800, 0),
                nativeRegion(0, 0, 10, 10)).length);
        float[] nan = nativeRegion(0, 0, 10, 10);
        nan[10] = Float.NaN;
        assertEquals(0, NightModeImageRegions.fromNative(PAGE, nan).length);
    }

    @Test
    public void axisAlignedCheckAcceptsRectanglesAndRejectsRotatedQuads() {
        float[] rect = {0.1f, 0.2f, 0.4f, 0.2f, 0.4f, 0.6f, 0.1f, 0.6f, 0.1f, 0.2f, 0.4f, 0.6f};
        float[] turned = {0.5f, 0.1f, 0.9f, 0.5f, 0.5f, 0.9f, 0.1f, 0.5f, 0.1f, 0.1f, 0.9f, 0.9f};
        assertTrue(NightModeImageRegions.isAxisAligned(rect, 0));
        assertFalse(NightModeImageRegions.isAxisAligned(turned, 0));
    }

    @Test
    public void axisAlignedRegionsBecomeRectanglesWithoutPathOperations() {
        float[] regions = {0.1f, 0.2f, 0.4f, 0.2f, 0.4f, 0.6f, 0.1f, 0.6f, 0.1f, 0.2f, 0.4f, 0.6f};
        try (MockedConstruction<Path> paths = mockConstruction(Path.class)) {
            NightModeImageRegions.toPath(regions);
            Path shape = paths.constructed().get(0);
            verify(shape).addRect(0.1f, 0.2f, 0.4f, 0.6f, Path.Direction.CW);
            verify(shape, never()).op(any(Path.class), any(Path.Op.class));
        }
    }

    @Test
    public void rotatedRegionIsIntersectedWithItsClipThenJoined() {
        float[] regions = {0.5f, 0.1f, 0.9f, 0.5f, 0.5f, 0.9f, 0.1f, 0.5f, 0.2f, 0.2f, 0.8f, 0.8f};
        try (MockedConstruction<Path> paths = mockConstruction(Path.class)) {
            NightModeImageRegions.toPath(regions);
            Path shape = paths.constructed().get(0);
            Path rotated = paths.constructed().get(1);
            Path quad = paths.constructed().get(2);
            Path clip = paths.constructed().get(3);
            verify(quad).moveTo(0.5f, 0.1f);
            verify(quad).lineTo(0.1f, 0.5f);
            verify(clip).addRect(0.2f, 0.2f, 0.8f, 0.8f, Path.Direction.CW);
            verify(quad).op(clip, Path.Op.INTERSECT);
            verify(rotated).op(quad, Path.Op.UNION);
            verify(shape).op(rotated, Path.Op.UNION);
            verify(shape, never()).addRect(anyFloat(), anyFloat(), anyFloat(), anyFloat(), any(Path.Direction.class));
        }
    }
}
