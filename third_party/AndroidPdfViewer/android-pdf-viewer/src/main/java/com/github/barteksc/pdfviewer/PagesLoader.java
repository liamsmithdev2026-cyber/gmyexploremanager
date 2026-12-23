/**
 * Copyright 2017 Bartosz Schiller
 * <p/>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p/>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p/>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.github.barteksc.pdfviewer;

import static com.github.barteksc.pdfviewer.util.Constants.Cache.CACHE_SIZE;
import static com.github.barteksc.pdfviewer.util.Constants.PRELOAD_OFFSET;

import android.graphics.RectF;

import com.github.barteksc.pdfviewer.model.PagePart;
import com.github.barteksc.pdfviewer.util.Constants;
import com.github.barteksc.pdfviewer.util.MathUtils;
import com.github.barteksc.pdfviewer.util.Util;
import com.shockwave.pdfium.util.SizeF;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

class PagesLoader {

    private PDFView pdfView;
    private int cacheOrder;
    private float xOffset;
    private float yOffset;
    private float pageRelativePartWidth;
    private float pageRelativePartHeight;
    private final int preloadOffset;

    static class Holder {
        int row;
        int col;

        @Override
        public String toString() {
            return "Holder{" +
                    "row=" + row +
                    ", col=" + col +
                    '}';
        }
    }

    static class RenderRange {
        int page;
        GridSize gridSize;
        Holder leftTop;
        Holder rightBottom;

        RenderRange() {
            this.page = 0;
            this.gridSize = new GridSize();
            this.leftTop = new Holder();
            this.rightBottom = new Holder();
        }

        @Override
        public String toString() {
            return "RenderRange{" +
                    "page=" + page +
                    ", gridSize=" + gridSize +
                    ", leftTop=" + leftTop +
                    ", rightBottom=" + rightBottom +
                    '}';
        }
    }

    private static class DebugCell {
        final int page;
        final RectF bounds;

        DebugCell(int page, RectF bounds) {
            this.page = page;
            this.bounds = bounds;
        }
    }

    private final List<DebugCell> debugCells = new ArrayList<>();

    private void debugBeginPass() {
        if (PDFView.isDebugStateEnabled()) {
            debugCells.clear();
        }
    }

    private void debugRecordCell(int page, RectF pageRelativeBounds) {
        if (PDFView.isDebugStateEnabled()) {
            debugCells.add(new DebugCell(page, new RectF(pageRelativeBounds)));
        }
    }

    String debugQuality() {
        if (debugCells.isEmpty()) {
            return "none";
        }
        boolean snapshot = false;
        for (DebugCell cell : debugCells) {
            PagePart part = pdfView.cacheManager.debugActivePart(cell.page, cell.bounds);
            if (part == null || part.isStale() || part.getGeneration() != pdfView.getPageGeneration(cell.page)) {
                return "preview";
            }
            if (part.isSnapshot()) {
                snapshot = true;
            }
        }
        return snapshot ? "snapshot" : "full";
    }

    static class GridSize {
        int rows;
        int cols;

        @Override
        public String toString() {
            return "GridSize{" +
                    "rows=" + rows +
                    ", cols=" + cols +
                    '}';
        }
    }

    PagesLoader(PDFView pdfView) {
        this.pdfView = pdfView;
        this.preloadOffset = Util.getDP(pdfView.getContext(), PRELOAD_OFFSET);
    }

    static void getPageColsRows(ViewportMath.Layout layout, float zoom, GridSize grid, int pageIndex) {
        SizeF size = layout.getPageSize(pageIndex);
        float ratioX = 1f / size.getWidth();
        float ratioY = 1f / size.getHeight();
        final float partHeight = (Constants.PART_SIZE * ratioY) / zoom;
        final float partWidth = (Constants.PART_SIZE * ratioX) / zoom;
        grid.rows = MathUtils.ceil(1f / partHeight);
        grid.cols = MathUtils.ceil(1f / partWidth);
    }

    private void calculatePartSize(GridSize grid) {
        pageRelativePartWidth = 1f / (float) grid.cols;
        pageRelativePartHeight = 1f / (float) grid.rows;
    }

    static int tilePixelEdge(float pageRelativeEdge, float pageLength, float zoom) {
        return (int) (pageRelativeEdge * pageLength * zoom);
    }

    static int tilePixelSpan(float pageRelativeStart, float pageRelativeEnd, float pageLength, float zoom) {
        return tilePixelEdge(pageRelativeEnd, pageLength, zoom) - tilePixelEdge(pageRelativeStart, pageLength, zoom);
    }

    static void visiblePageBounds(RectF pageRelativeBounds, float pageLeft, float pageTop, float pageWidth, float pageHeight,
                                  float viewWidth, float viewHeight,
                                  float marginLeft, float marginTop, float marginRight, float marginBottom) {
        pageRelativeBounds.left = visibleEdge(-pageLeft - marginLeft, pageWidth, false);
        pageRelativeBounds.top = visibleEdge(-pageTop - marginTop, pageHeight, false);
        pageRelativeBounds.right = visibleEdge(viewWidth - pageLeft + marginRight, pageWidth, true);
        pageRelativeBounds.bottom = visibleEdge(viewHeight - pageTop + marginBottom, pageHeight, true);
    }

    private static float visibleEdge(float pagePixel, float pageLength, boolean end) {
        float pixel = (float) (end ? Math.ceil(pagePixel) : Math.floor(pagePixel));
        return Math.max(0f, Math.min(1f, pixel / pageLength));
    }

    static float devicePixelSnap(float translation) {
        return Math.round(translation) - translation;
    }

    static void tileDestination(RectF destination, RectF pageRelativeBounds, SizeF pageSize, float zoom,
                                float translationX, float translationY) {
        float snapX = devicePixelSnap(translationX);
        float snapY = devicePixelSnap(translationY);
        destination.left = tilePixelEdge(pageRelativeBounds.left, pageSize.getWidth(), zoom) + snapX;
        destination.top = tilePixelEdge(pageRelativeBounds.top, pageSize.getHeight(), zoom) + snapY;
        destination.right = tilePixelEdge(pageRelativeBounds.right, pageSize.getWidth(), zoom) + snapX;
        destination.bottom = tilePixelEdge(pageRelativeBounds.bottom, pageSize.getHeight(), zoom) + snapY;
    }


    /**
     * calculate the render range of each page
     */
    private List<RenderRange> getRenderRangeList(float firstXOffset, float firstYOffset, float lastXOffset, float lastYOffset) {
        return getRenderRangeList(pdfView.pdfFile, pdfView.getZoom(), pdfView.isSwipeVertical(),
                firstXOffset, firstYOffset, lastXOffset, lastYOffset);
    }

    static List<RenderRange> getRenderRangeList(ViewportMath.Layout layout, float zoom, boolean swipeVertical, float firstXOffset, float firstYOffset, float lastXOffset, float lastYOffset) {

        float fixedFirstXOffset = -MathUtils.max(firstXOffset, 0);
        float fixedFirstYOffset = -MathUtils.max(firstYOffset, 0);

        float fixedLastXOffset = -MathUtils.max(lastXOffset, 0);
        float fixedLastYOffset = -MathUtils.max(lastYOffset, 0);

        float offsetFirst = swipeVertical ? fixedFirstYOffset : fixedFirstXOffset;
        float offsetLast = swipeVertical ? fixedLastYOffset : fixedLastXOffset;

        int firstLayoutIndex = layout.getRowLayoutIndexAtOffset(offsetFirst, zoom);
        int lastLayoutIndex = layout.getRowLayoutIndexAtOffset(offsetLast, zoom);
        if (lastLayoutIndex < firstLayoutIndex) {
            int swap = firstLayoutIndex;
            firstLayoutIndex = lastLayoutIndex;
            lastLayoutIndex = swap;
        }

        List<RenderRange> renderRanges = new LinkedList<>();

        for (int layoutIndex = firstLayoutIndex; layoutIndex <= lastLayoutIndex; layoutIndex++) {
            int rowIndex = layout.getRowAtLayoutIndex(layoutIndex);
            int rowFirstPage = layout.getRowFirstPage(rowIndex);
            for (int member = 0; member < layout.getPagesInRow(rowIndex); member++) {
                int page = rowFirstPage + member;
                RenderRange range = new RenderRange();
                range.page = page;

                float pageFirstXOffset, pageFirstYOffset, pageLastXOffset, pageLastYOffset;
                if (layoutIndex == firstLayoutIndex) {
                    pageFirstXOffset = fixedFirstXOffset;
                    pageFirstYOffset = fixedFirstYOffset;
                    if (firstLayoutIndex == lastLayoutIndex) {
                        pageLastXOffset = fixedLastXOffset;
                        pageLastYOffset = fixedLastYOffset;
                    } else {
                        float pageOffset = layout.getPageOffset(page, zoom);
                        SizeF pageSize = layout.getScaledPageSize(page, zoom);
                        if (swipeVertical) {
                            pageLastXOffset = fixedLastXOffset;
                            pageLastYOffset = pageOffset + pageSize.getHeight();
                        } else {
                            pageLastYOffset = fixedLastYOffset;
                            pageLastXOffset = pageOffset + pageSize.getWidth();
                        }
                    }
                } else if (layoutIndex == lastLayoutIndex) {
                    float pageOffset = layout.getPageOffset(page, zoom);

                    if (swipeVertical) {
                        pageFirstXOffset = fixedFirstXOffset;
                        pageFirstYOffset = pageOffset;
                    } else {
                        pageFirstYOffset = fixedFirstYOffset;
                        pageFirstXOffset = pageOffset;
                    }

                    pageLastXOffset = fixedLastXOffset;
                    pageLastYOffset = fixedLastYOffset;

                } else {
                    float pageOffset = layout.getPageOffset(page, zoom);
                    SizeF pageSize = layout.getScaledPageSize(page, zoom);
                    if (swipeVertical) {
                        pageFirstXOffset = fixedFirstXOffset;
                        pageFirstYOffset = pageOffset;

                        pageLastXOffset = fixedLastXOffset;
                        pageLastYOffset = pageOffset + pageSize.getHeight();
                    } else {
                        pageFirstXOffset = pageOffset;
                        pageFirstYOffset = fixedFirstYOffset;

                        pageLastXOffset = pageOffset + pageSize.getWidth();
                        pageLastYOffset = fixedLastYOffset;
                    }
                }

                getPageColsRows(layout, zoom, range.gridSize, range.page);
                SizeF scaledPageSize = layout.getScaledPageSize(range.page, zoom);
                float rowHeight = scaledPageSize.getHeight() / range.gridSize.rows;
                float colWidth = scaledPageSize.getWidth() / range.gridSize.cols;

                float secondaryOffset = layout.getSecondaryPageOffset(page, zoom);

                if (swipeVertical) {
                    range.leftTop.row = MathUtils.floor(Math.abs(pageFirstYOffset - layout.getPageOffset(range.page, zoom)) / rowHeight);
                    range.leftTop.col = MathUtils.floor(MathUtils.min(pageFirstXOffset - secondaryOffset, 0) / colWidth);

                    range.rightBottom.row = MathUtils.ceil(Math.abs(pageLastYOffset - layout.getPageOffset(range.page, zoom)) / rowHeight);
                    range.rightBottom.col = MathUtils.floor(MathUtils.min(pageLastXOffset - secondaryOffset, 0) / colWidth);
                } else {
                    range.leftTop.col = MathUtils.floor(Math.abs(pageFirstXOffset - layout.getPageOffset(range.page, zoom)) / colWidth);
                    range.leftTop.row = MathUtils.floor(MathUtils.min(pageFirstYOffset - secondaryOffset, 0) / rowHeight);

                    range.rightBottom.col = MathUtils.floor(Math.abs(pageLastXOffset - layout.getPageOffset(range.page, zoom)) / colWidth);
                    range.rightBottom.row = MathUtils.floor(MathUtils.min(pageLastYOffset - secondaryOffset, 0) / rowHeight);
                }

                renderRanges.add(range);
            }
        }

        return renderRanges;
    }

    private void loadVisible() {
        debugBeginPass();
        int parts = 0;
        float scaledPreloadOffset = preloadOffset;
        float firstXOffset = -xOffset + scaledPreloadOffset;
        float lastXOffset = -xOffset - pdfView.getWidth() - scaledPreloadOffset;
        float firstYOffset = -yOffset + scaledPreloadOffset;
        float lastYOffset = -yOffset - pdfView.getHeight() - scaledPreloadOffset;

        List<RenderRange> rangeList = getRenderRangeList(firstXOffset, firstYOffset, lastXOffset, lastYOffset);

        for (RenderRange range : rangeList) {
            loadPreview(range.page);
        }

        for (RenderRange range : rangeList) {
            calculatePartSize(range.gridSize);
            parts += loadPage(range.page, range.leftTop.row, range.rightBottom.row, range.leftTop.col, range.rightBottom.col, CACHE_SIZE - parts);
            if (parts >= CACHE_SIZE) {
                break;
            }
        }

    }

    private int loadPage(int page, int firstRow, int lastRow, int firstCol, int lastCol,
                         int nbOfPartsLoadable) {
        int loaded = 0;
        for (int row = firstRow; row <= lastRow; row++) {
            for (int col = firstCol; col <= lastCol; col++) {
                if (loadCell(page, row, col, pageRelativePartWidth, pageRelativePartHeight)) {
                    loaded++;
                }
                if (loaded >= nbOfPartsLoadable) {
                    return loaded;
                }
            }
        }
        return loaded;
    }

    private boolean loadCell(int page, int row, int col, float pageRelativePartWidth, float pageRelativePartHeight) {

        float relX = pageRelativePartWidth * col;
        float relY = pageRelativePartHeight * row;
        float relWidth = pageRelativePartWidth;
        float relHeight = pageRelativePartHeight;

        if (relX + relWidth > 1) {
            relWidth = 1 - relX;
        }
        if (relY + relHeight > 1) {
            relHeight = 1 - relY;
        }
        float relRight = relX + relWidth;
        float relBottom = relY + relHeight;
        SizeF pageSize = pdfView.pdfFile.getPageSize(page);
        float zoom = pdfView.getZoom();
        float renderWidth = tilePixelSpan(relX, relRight, pageSize.getWidth(), zoom);
        float renderHeight = tilePixelSpan(relY, relBottom, pageSize.getHeight(), zoom);
        RectF pageRelativeBounds = new RectF();
        pageRelativeBounds.left = relX;
        pageRelativeBounds.top = relY;
        pageRelativeBounds.right = relRight;
        pageRelativeBounds.bottom = relBottom;

        if (renderWidth > 0 && renderHeight > 0) {
            debugRecordCell(page, pageRelativeBounds);
            if (!pdfView.cacheManager.upPartIfContained(page, pageRelativeBounds, cacheOrder,
                    Math.round(renderWidth), Math.round(renderHeight))) {
                pdfView.renderScheduler.submit(RenderTask.tile(page,
                        relX, relY, relRight, relBottom,
                        renderWidth, renderHeight, false, cacheOrder,
                        pdfView.isBestQuality(), pdfView.isAnnotationRendering()));
            }

            cacheOrder++;
            return true;
        }
        return false;
    }

    private void loadPreview(int page) {
        if (pdfView.peekPreview(page) == null) {
            pdfView.requestPreview(page);
        }
    }

    void loadPages() {
        xOffset = -MathUtils.max(pdfView.getCurrentXOffset(), 0);
        yOffset = -MathUtils.max(pdfView.getCurrentYOffset(), 0);

        loadVisible();
    }

    void loadViewportSnapshot(boolean zoomingIn, float focusX, float focusY) {
        debugBeginPass();
        xOffset = -MathUtils.max(pdfView.getCurrentXOffset(), 0);
        yOffset = -MathUtils.max(pdfView.getCurrentYOffset(), 0);
        float firstXOffset = -xOffset + preloadOffset;
        float lastXOffset = -xOffset - pdfView.getWidth() - preloadOffset;
        float firstYOffset = -yOffset + preloadOffset;
        float lastYOffset = -yOffset - pdfView.getHeight() - preloadOffset;

        RectF reveal = new RectF();
        if (!zoomingIn) {
            nextZoomOutReveal(reveal, focusX, focusY);
        }

        for (RenderRange range : getRenderRangeList(firstXOffset, firstYOffset, lastXOffset, lastYOffset)) {
            loadPreview(range.page);
            loadSnapshotPart(range, zoomingIn, reveal);
        }
    }

    private void nextZoomOutReveal(RectF reveal, float focusX, float focusY) {
        float step = Constants.Pinch.RENDER_DURING_SCALE_STEP;
        int viewWidth = pdfView.getWidth();
        int viewHeight = pdfView.getHeight();
        float nextZoom = pdfView.getZoom() / step;
        boolean vertical = pdfView.isSwipeVertical();
        float xOffset = pdfView.getCurrentXOffset();
        float yOffset = pdfView.getCurrentYOffset();
        float pivotX = Math.max(0f, Math.min(viewWidth, focusX));
        float pivotY = Math.max(0f, Math.min(viewHeight, focusY));
        float nextXOffset = ViewportMath.clampTargetXOffset(pdfView.pdfFile, viewWidth, viewHeight, nextZoom, vertical,
                zoomOutOffset(xOffset, pivotX, step));
        float nextYOffset = ViewportMath.clampTargetYOffset(pdfView.pdfFile, viewWidth, viewHeight, nextZoom, vertical,
                zoomOutOffset(yOffset, pivotY, step));
        reveal.left = revealBefore(xOffset, nextXOffset, step);
        reveal.top = revealBefore(yOffset, nextYOffset, step);
        reveal.right = revealAfter(xOffset, nextXOffset, viewWidth, step);
        reveal.bottom = revealAfter(yOffset, nextYOffset, viewHeight, step);
    }

    static float zoomOutOffset(float offset, float pivot, float step) {
        return pivot + (offset - pivot) / step;
    }

    static float revealBefore(float offset, float nextOffset, float step) {
        return Math.max(0f, step * nextOffset - offset);
    }

    static float revealAfter(float offset, float nextOffset, float viewLength, float step) {
        return Math.max(0f, offset + step * (viewLength - nextOffset) - viewLength);
    }

    private void loadSnapshotPart(RenderRange range, boolean zoomingIn, RectF reveal) {
        SizeF pageSize = pdfView.pdfFile.getPageSize(range.page);
        float zoom = pdfView.getZoom();
        RectF pageRelativeBounds = new RectF();
        float pageOffset = pdfView.pdfFile.getPageOffset(range.page, zoom);
        float secondaryOffset = pdfView.pdfFile.getSecondaryPageOffset(range.page, zoom);
        boolean vertical = pdfView.isSwipeVertical();
        float viewWidth = pdfView.getWidth();
        float viewHeight = pdfView.getHeight();
        visiblePageBounds(pageRelativeBounds,
                pdfView.getCurrentXOffset() + (vertical ? secondaryOffset : pageOffset),
                pdfView.getCurrentYOffset() + (vertical ? pageOffset : secondaryOffset),
                pageSize.getWidth() * zoom, pageSize.getHeight() * zoom,
                viewWidth, viewHeight,
                preloadOffset + reveal.left, preloadOffset + reveal.top,
                preloadOffset + reveal.right, preloadOffset + reveal.bottom);
        float renderScale = zoomingIn ? Constants.Pinch.SCALE_IN_HEADROOM : 1f;
        float renderWidth = tilePixelSpan(pageRelativeBounds.left, pageRelativeBounds.right, pageSize.getWidth(), zoom * renderScale);
        float renderHeight = tilePixelSpan(pageRelativeBounds.top, pageRelativeBounds.bottom, pageSize.getHeight(), zoom * renderScale);
        if (renderWidth <= 0 || renderHeight <= 0) {
            return;
        }
        if (!zoomingIn && pdfView.cacheManager.coversAtScale(range.page, pageRelativeBounds,
                pageSize.getWidth() * zoom, pageSize.getHeight() * zoom)) {
            return;
        }

        debugRecordCell(range.page, pageRelativeBounds);
        if (!pdfView.cacheManager.upPartIfContained(range.page, pageRelativeBounds, cacheOrder,
                Math.round(renderWidth), Math.round(renderHeight))) {
            pdfView.renderScheduler.submit(RenderTask.tile(range.page,
                    pageRelativeBounds.left, pageRelativeBounds.top, pageRelativeBounds.right, pageRelativeBounds.bottom,
                    renderWidth, renderHeight, true, cacheOrder,
                    pdfView.isBestQuality(), pdfView.isAnnotationRendering()));
        }
        cacheOrder++;
    }
}
