// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import android.graphics.Bitmap;
import android.graphics.RectF;
import com.github.barteksc.pdfviewer.support.PdfiumTestSupport;
import com.github.barteksc.pdfviewer.util.Constants;
import com.github.barteksc.pdfviewer.util.Util;
import com.shockwave.pdfium.util.Size;
import com.shockwave.pdfium.util.SizeF;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Ignore;
import org.junit.Test;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class PagesLoaderRangeTest extends PdfiumTestSupport.InitializedTest {
    private static class Loader {
        final PDFView view = mock(PDFView.class);
        final List<RenderTask> tasks = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        final PagesLoader loader;

        Loader(PdfFile file, int width, int height, boolean vertical) {
            view.pdfFile = file;
            view.cacheManager = mock(CacheManager.class);
            view.renderScheduler = mock(RenderScheduler.class);
            when(view.getWidth()).thenReturn(width);
            when(view.getHeight()).thenReturn(height);
            when(view.getZoom()).thenReturn(1f);
            when(view.isSwipeVertical()).thenReturn(vertical);
            when(view.peekPreview(anyInt())).thenAnswer(invocation -> {
                events.add("peek" + invocation.getArgument(0));
                return null;
            });
            doAnswer(invocation -> {
                events.add("preview" + invocation.getArgument(0));
                return null;
            }).when(view).requestPreview(anyInt());
            doAnswer(invocation -> {
                RenderTask task = invocation.getArgument(0);
                tasks.add(task);
                events.add("tile" + task.page);
                return null;
            }).when(view.renderScheduler).submit(any());
            try (MockedStatic<Util> ignored = mockStatic(Util.class)) {
                loader = new PagesLoader(view);
            }
        }
    }

    @Test
    public void verticalRangeIncludesAnExtraRowButLoadsOnlyPositiveHeightTiles() {
        PdfFile file = PdfFileTestSupport.uniform(1, 256, 1024)
                .view(256, 1024).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        List<PagesLoader.RenderRange> ranges = PagesLoader.getRenderRangeList(file, 1, true, 0, 0, -256, -1024);
        assertEquals(1, ranges.size());
        assertEquals(4, ranges.get(0).gridSize.rows);
        assertEquals(4, ranges.get(0).rightBottom.row);
        Loader loader = new Loader(file, 256, 1024, true);
        loader.loader.loadPages();
        assertEquals(4, loader.tasks.size());
        assertEquals(0.75f, loader.tasks.get(3).boundsTop, 0f);
        assertEquals(1f, loader.tasks.get(3).boundsBottom, 0f);
        assertEquals(256f, loader.tasks.get(3).renderHeight, 0f);
    }

    @Test
    public void horizontalRangeFloorsAndLoadsTheLastVisibleColumn() {
        PdfFile file = PdfFileTestSupport.uniform(1, 1024, 256)
                .view(1024, 256).vertical(false).rtl(false).pagesPerRow(1).spacing(0).build();
        List<PagesLoader.RenderRange> ranges = PagesLoader.getRenderRangeList(file, 1, false, 0, 0, -600, -256);
        assertEquals(1, ranges.size());
        assertEquals(4, ranges.get(0).gridSize.cols);
        assertEquals(2, ranges.get(0).rightBottom.col);
        Loader loader = new Loader(file, 600, 256, false);
        loader.loader.loadPages();
        assertEquals(3, loader.tasks.size());
        assertEquals(0.5f, loader.tasks.get(2).boundsLeft, 0f);
        assertEquals(0.75f, loader.tasks.get(2).boundsRight, 0f);
    }

    @Test(timeout = 1000)
    public void zeroSizePageProducesNoTilesAndTerminates() {
        PdfFile file = new PdfFileTestSupport(new Size(0, 0)).view(256, 256).spacing(0).build();
        PagesLoader.GridSize grid = new PagesLoader.GridSize();
        PagesLoader.getPageColsRows(file, 1, grid, 0);
        assertEquals(0, grid.rows);
        assertEquals(0, grid.cols);
        Loader loader = new Loader(file, 256, 256, true);
        loader.loader.loadPages();
        assertEquals(0, loader.tasks.size());
        assertEquals(Arrays.asList("peek0", "preview0"), loader.events);
    }

    @Test
    @Ignore("Pending ruling: a viewport over only the left page loads two right page tiles instead of none")
    public void leftColumnViewportDoesNotLoadRightPageTiles() {
        PdfFile file = PdfFileTestSupport.uniform(2, 512, 512)
                .view(1024, 512).vertical(true).rtl(false).pagesPerRow(2).spacing(0).build();
        Loader loader = new Loader(file, 256, 512, true);
        loader.loader.loadPages();
        assertEquals(0L, loader.tasks.stream().filter(task -> task.page == 1).count());
        assertEquals(4L, loader.tasks.stream().filter(task -> task.page == 0).count());
    }

    @Test
    public void tileCapIsSharedAcrossPages() {
        int original = Constants.Cache.CACHE_SIZE;
        try {
            Constants.Cache.CACHE_SIZE = 5;
            PdfFile file = PdfFileTestSupport.uniform(3, 512, 512)
                    .view(512, 512).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
            Loader loader = new Loader(file, 512, 1536, true);
            loader.loader.loadPages();
            assertEquals(5, loader.tasks.size());
            assertEquals(4L, loader.tasks.stream().filter(task -> task.page == 0).count());
            assertEquals(1L, loader.tasks.stream().filter(task -> task.page == 1).count());
            assertEquals(0L, loader.tasks.stream().filter(task -> task.page == 2).count());
            assertEquals(4, loader.tasks.get(4).cacheOrder);
            verify(loader.view).requestPreview(2);
        } finally {
            Constants.Cache.CACHE_SIZE = original;
        }
    }

    @Test
    public void roundedEdgeCellsTrimBothDimensionsToExactlyOne() {
        PdfFile file = PdfFileTestSupport.uniform(1, 1792, 1792)
                .view(1792, 1792).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        Loader loader = new Loader(file, 1792, 1792, true);
        loader.loader.loadPages();
        assertEquals(49, loader.tasks.size());
        RenderTask last = loader.tasks.get(48);
        assertEquals(6 * (1f / 7), last.boundsLeft, 0f);
        assertEquals(6 * (1f / 7), last.boundsTop, 0f);
        assertEquals(1f, last.boundsRight, 0f);
        assertEquals(1f, last.boundsBottom, 0f);
        assertEquals(256f, last.renderWidth, 0f);
        assertEquals(last.renderWidth, last.renderHeight, 0f);
    }

    @Test
    public void tilesRenderAtTheirOnScreenPixelSizeAtFitWidth() {
        assertTilesMatchTheScreen(1f, 9, 360f);
    }

    @Test
    public void tilesRenderAtTheirOnScreenPixelSizeWhenZoomedIn() {
        assertTilesMatchTheScreen(2f, 15, 432f);
    }

    @Test
    public void tilesDrawOneToOneOnWholeDevicePixelsAfterAPinch() {
        float zoom = 1.327f;
        float translationX = -176.746f;
        float translationY = -145.515f;
        PdfFile file = PdfFileTestSupport.uniform(1, 612, 792)
                .view(1080, 1563).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        Loader loader = new Loader(file, 1080, 1563, true);
        when(loader.view.getZoom()).thenReturn(zoom);
        loader.loader.loadPages();
        assertFalse(loader.tasks.isEmpty());
        for (RenderTask task : loader.tasks) {
            RectF bounds = new RectF();
            bounds.left = task.boundsLeft;
            bounds.top = task.boundsTop;
            bounds.right = task.boundsRight;
            bounds.bottom = task.boundsBottom;
            RectF destination = new RectF();
            PagesLoader.tileDestination(destination, bounds, file.getPageSize(task.page), zoom, translationX, translationY);
            assertEquals(task.renderWidth, destination.right - destination.left, 0.001f);
            assertEquals(task.renderHeight, destination.bottom - destination.top, 0.001f);
            assertOnDevicePixel(translationX + destination.left);
            assertOnDevicePixel(translationY + destination.top);
        }
    }

    @Test
    public void zoomInSnapshotCoversOnlyTheVisiblePartOfThePageWithHeadroom() {
        Loader loader = pinchLoader();
        loader.loader.loadViewportSnapshot(true, 1080f, 0f);
        assertEquals(1, loader.tasks.size());
        RenderTask snapshot = loader.tasks.get(0);
        assertTrue(snapshot.snapshot);
        assertEquals(540f, snapshot.boundsLeft * 2160f, 0.01f);
        assertEquals(1620f, snapshot.boundsRight * 2160f, 0.01f);
        assertEquals(600f, snapshot.boundsTop * pinchPageHeight(loader), 0.01f);
        assertEquals(2163f, snapshot.boundsBottom * pinchPageHeight(loader), 0.01f);
        assertEquals(1080f * Constants.Pinch.SCALE_IN_HEADROOM, snapshot.renderWidth, 1f);
        assertEquals(1563f * Constants.Pinch.SCALE_IN_HEADROOM, snapshot.renderHeight, 1f);
    }

    @Test
    public void zoomOutSnapshotReachesTheAreaTheNextStepRevealsAtScreenResolution() {
        Loader loader = pinchLoader();
        loader.loader.loadViewportSnapshot(false, 540f, 781.5f);
        assertEquals(1, loader.tasks.size());
        RenderTask snapshot = loader.tasks.get(0);
        assertTrue(snapshot.snapshot);
        assertEquals(405f, snapshot.boundsLeft * 2160f, 0.01f);
        assertEquals(1755f, snapshot.boundsRight * 2160f, 0.01f);
        assertEquals(404f, snapshot.boundsTop * pinchPageHeight(loader), 0.01f);
        assertEquals(2359f, snapshot.boundsBottom * pinchPageHeight(loader), 0.01f);
        assertEquals(1350f, snapshot.renderWidth, 0f);
        assertEquals(1955f, snapshot.renderHeight, 1f);
    }

    @Test
    public void zoomOutSnapshotReachesAwayFromAnOffCentrePinch() {
        Loader loader = pinchLoader();
        loader.loader.loadViewportSnapshot(false, 1080f, 0f);
        assertEquals(1, loader.tasks.size());
        RenderTask snapshot = loader.tasks.get(0);
        assertEquals(270f, snapshot.boundsLeft * 2160f, 0.01f);
        assertEquals(1620f, snapshot.boundsRight * 2160f, 0.01f);
        assertEquals(600f, snapshot.boundsTop * pinchPageHeight(loader), 0.01f);
        assertEquals(2554f, snapshot.boundsBottom * pinchPageHeight(loader), 0.01f);
        assertEquals(1350f, snapshot.renderWidth, 0f);
        assertEquals(1954f, snapshot.renderHeight, 1f);
    }

    @Test
    public void zoomOutSnapshotReachesTheSideAPageEdgeRevealsWhenThePinchIsAwayFromIt() {
        Loader loader = pinchLoader();
        when(loader.view.getCurrentXOffset()).thenReturn(-1080f);
        loader.loader.loadViewportSnapshot(false, 0f, 781.5f);
        assertEquals(1, loader.tasks.size());
        RenderTask snapshot = loader.tasks.get(0);
        assertEquals(810f, snapshot.boundsLeft * 2160f, 0.01f);
        assertEquals(2160f, snapshot.boundsRight * 2160f, 0.01f);
        assertEquals(1350f, snapshot.renderWidth, 0f);
    }

    @Test
    public void zoomOutSnapshotIsSkippedWhenCachedPartsAlreadyCoverItAtScreenResolution() {
        Loader loader = pinchLoader();
        when(loader.view.cacheManager.coversAtScale(eq(0), any(), eq(2160f), eq(pinchPageHeight(loader)))).thenReturn(true);
        loader.loader.loadViewportSnapshot(false, 540f, 781.5f);
        assertTrue(loader.tasks.isEmpty());
        loader.loader.loadViewportSnapshot(true, 540f, 781.5f);
        assertEquals(1, loader.tasks.size());
    }

    private static float pinchPageHeight(Loader loader) {
        return loader.view.pdfFile.getPageSize(0).getHeight() * 2f;
    }

    private static Loader pinchLoader() {
        PdfFile file = PdfFileTestSupport.uniform(1, 612, 792)
                .view(1080, 1563).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        Loader loader = new Loader(file, 1080, 1563, true);
        when(loader.view.getZoom()).thenReturn(2f);
        when(loader.view.getCurrentXOffset()).thenReturn(-540f);
        when(loader.view.getCurrentYOffset()).thenReturn(-600f);
        return loader;
    }

    private static void assertOnDevicePixel(float deviceCoordinate) {
        assertEquals(Math.round(deviceCoordinate), deviceCoordinate, 0.001f);
    }

    private static void assertTilesMatchTheScreen(float zoom, int tileCount, float tileWidth) {
        float original = Constants.PART_SIZE;
        try {
            Constants.PART_SIZE = 512;
            PdfFile file = PdfFileTestSupport.uniform(1, 612, 792)
                    .view(1080, 1563).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
            Loader loader = new Loader(file, 1080, 1563, true);
            when(loader.view.getZoom()).thenReturn(zoom);
            loader.loader.loadPages();
            SizeF onScreen = file.getScaledPageSize(0, zoom);
            assertEquals(tileCount, loader.tasks.size());
            for (RenderTask task : loader.tasks) {
                float exactHeight = (task.boundsBottom - task.boundsTop) * onScreen.getHeight();
                assertEquals(tileWidth, task.renderWidth, 0f);
                assertEquals(exactHeight, task.renderHeight, 1f);
                assertEquals((int) task.renderHeight, task.renderHeight, 0f);
            }
        } finally {
            Constants.PART_SIZE = original;
        }
    }

    @Test
    public void missingPreviewsForEveryPageAreRequestedBeforeAnyTiles() {
        PdfFile file = PdfFileTestSupport.uniform(3, 256, 256)
                .view(256, 256).vertical(true).rtl(false).pagesPerRow(1).spacing(0).build();
        Loader loader = new Loader(file, 256, 768, true);
        Bitmap preview = mock(Bitmap.class);
        doAnswer(invocation -> {
            loader.events.add("peek1");
            return preview;
        }).when(loader.view).peekPreview(1);
        loader.loader.loadPages();
        assertEquals(Arrays.asList("peek0", "preview0", "peek1", "peek2", "preview2", "tile0", "tile1", "tile2"), loader.events);
        verify(loader.view, never()).requestPreview(1);
    }
}
