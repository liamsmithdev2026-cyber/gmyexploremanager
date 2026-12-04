// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import android.graphics.Path;

import java.util.Arrays;

final class NightModeImageRegions {
    static final int NATIVE_VALUES_PER_REGION = 12;
    static final int VALUES_PER_REGION = 12;
    static final float SCANNED_PAGE_COVERAGE = 0.8f;
    private static final float AXIS_TOLERANCE = 0.0005f;
    static final int COVERAGE_GRID = 64;

    private NightModeImageRegions() {
    }

    static float[] fromNative(PdfFile.PageGeometry geometry, float[] nativeValues) {
        float frameWidth = geometry.frameWidth();
        float frameHeight = geometry.frameHeight();
        if (nativeValues == null || frameWidth <= 0 || frameHeight <= 0) {
            return new float[0];
        }
        int count = nativeValues.length / NATIVE_VALUES_PER_REGION;
        float[] regions = new float[count * VALUES_PER_REGION];
        float[] point = new float[2];
        float[] clipA = new float[2];
        float[] clipB = new float[2];
        int written = 0;
        for (int i = 0; i < count; i++) {
            int in = i * NATIVE_VALUES_PER_REGION;
            PdfFile.userToFrameTopDown(geometry, nativeValues[in + 8], nativeValues[in + 9], clipA);
            PdfFile.userToFrameTopDown(geometry, nativeValues[in + 10], nativeValues[in + 11], clipB);
            float left = clamp(Math.min(clipA[0], clipB[0]) / frameWidth);
            float top = clamp(Math.min(clipA[1], clipB[1]) / frameHeight);
            float right = clamp(Math.max(clipA[0], clipB[0]) / frameWidth);
            float bottom = clamp(Math.max(clipA[1], clipB[1]) / frameHeight);
            if (!(right > left) || !(bottom > top)) {
                continue;
            }
            int out = written * VALUES_PER_REGION;
            for (int c = 0; c < 4; c++) {
                PdfFile.userToFrameTopDown(geometry, nativeValues[in + c * 2], nativeValues[in + c * 2 + 1], point);
                regions[out + c * 2] = point[0] / frameWidth;
                regions[out + c * 2 + 1] = point[1] / frameHeight;
            }
            regions[out + 8] = left;
            regions[out + 9] = top;
            regions[out + 10] = right;
            regions[out + 11] = bottom;
            written++;
        }
        float[] kept = written == count ? regions : Arrays.copyOf(regions, written * VALUES_PER_REGION);
        if (coverage(kept) >= SCANNED_PAGE_COVERAGE) {
            return new float[0];
        }
        return kept;
    }

    static float coverage(float[] regions) {
        int count = regions.length / VALUES_PER_REGION;
        if (count == 0) {
            return 0f;
        }
        boolean[] covered = new boolean[COVERAGE_GRID * COVERAGE_GRID];
        int coveredCells = 0;
        for (int i = 0; i < count; i++) {
            int at = i * VALUES_PER_REGION;
            int firstColumn = Math.max(0, (int) Math.floor(regions[at + 8] * COVERAGE_GRID));
            int firstRow = Math.max(0, (int) Math.floor(regions[at + 9] * COVERAGE_GRID));
            int lastColumn = Math.min(COVERAGE_GRID - 1, (int) Math.ceil(regions[at + 10] * COVERAGE_GRID));
            int lastRow = Math.min(COVERAGE_GRID - 1, (int) Math.ceil(regions[at + 11] * COVERAGE_GRID));
            for (int row = firstRow; row <= lastRow; row++) {
                float y = (row + 0.5f) / COVERAGE_GRID;
                for (int column = firstColumn; column <= lastColumn; column++) {
                    int cell = row * COVERAGE_GRID + column;
                    if (covered[cell]) {
                        continue;
                    }
                    float x = (column + 0.5f) / COVERAGE_GRID;
                    if (contains(regions, at, x, y)) {
                        covered[cell] = true;
                        coveredCells++;
                    }
                }
            }
        }
        return coveredCells / (float) (COVERAGE_GRID * COVERAGE_GRID);
    }

    static boolean contains(float[] regions, int at, float x, float y) {
        if (x < regions[at + 8] || x > regions[at + 10] || y < regions[at + 9] || y > regions[at + 11]) {
            return false;
        }
        float sign = 0f;
        for (int c = 0; c < 4; c++) {
            int next = (c + 1) % 4;
            float ax = regions[at + c * 2];
            float ay = regions[at + c * 2 + 1];
            float cross = (regions[at + next * 2] - ax) * (y - ay) - (regions[at + next * 2 + 1] - ay) * (x - ax);
            if (cross == 0f) {
                continue;
            }
            if (sign == 0f) {
                sign = Math.signum(cross);
            } else if (Math.signum(cross) != sign) {
                return false;
            }
        }
        return true;
    }

    static Path toPath(float[] regions) {
        Path shape = new Path();
        Path rotated = new Path();
        boolean hasRotated = false;
        Path quad = new Path();
        Path clip = new Path();
        int count = regions.length / VALUES_PER_REGION;
        for (int i = 0; i < count; i++) {
            int at = i * VALUES_PER_REGION;
            float left = regions[at + 8];
            float top = regions[at + 9];
            float right = regions[at + 10];
            float bottom = regions[at + 11];
            if (isAxisAligned(regions, at)) {
                shape.addRect(left, top, right, bottom, Path.Direction.CW);
                continue;
            }
            quad.rewind();
            quad.moveTo(regions[at], regions[at + 1]);
            for (int c = 1; c < 4; c++) {
                quad.lineTo(regions[at + c * 2], regions[at + c * 2 + 1]);
            }
            quad.close();
            clip.rewind();
            clip.addRect(left, top, right, bottom, Path.Direction.CW);
            quad.op(clip, Path.Op.INTERSECT);
            rotated.op(quad, Path.Op.UNION);
            hasRotated = true;
        }
        if (hasRotated) {
            shape.op(rotated, Path.Op.UNION);
        }
        return shape;
    }

    static boolean isAxisAligned(float[] regions, int at) {
        for (int c = 0; c < 4; c++) {
            int next = (c + 1) % 4;
            float dx = Math.abs(regions[at + c * 2] - regions[at + next * 2]);
            float dy = Math.abs(regions[at + c * 2 + 1] - regions[at + next * 2 + 1]);
            if (Math.min(dx, dy) > AXIS_TOLERANCE) {
                return false;
            }
        }
        return true;
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
