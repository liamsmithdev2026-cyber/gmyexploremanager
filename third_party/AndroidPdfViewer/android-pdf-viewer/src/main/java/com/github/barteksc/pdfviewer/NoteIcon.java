// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

final class NoteIcon {

    static final float INSET = 0.08f;
    static final float FOLD = 0.3f;
    static final float OUTLINE_WIDTH = 0.06f;
    static final float LINE_WIDTH = 0.05f;
    static final float LINE_MARGIN = 0.14f;
    static final float FIRST_LINE = 0.22f;
    static final float LINE_STEP = 0.17f;
    static final float LAST_LINE_LENGTH = 0.45f;
    static final int LINE_COUNT = 3;
    static final float EDGE_SHADE = 0.55f;
    static final float FOLD_SHADE = 0.8f;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path();
    private final Path fold = new Path();
    private final Path lines = new Path();
    private final Matrix matrix = new Matrix();
    private final float[] source = new float[6];
    private final float[] target = new float[6];
    private final float[] point = new float[2];

    NoteIcon() {
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    static int shade(int color, float factor) {
        return Color.rgb(
                Math.round(Color.red(color) * factor),
                Math.round(Color.green(color) * factor),
                Math.round(Color.blue(color) * factor));
    }

    static float side(RectF userRect) {
        return Math.min(Math.abs(userRect.width()), Math.abs(userRect.height()));
    }

    void draw(Canvas canvas, PdfFile pdfFile, int page, float zoom, RectF userRect, int color, float outsetPx) {
        float size = side(userRect);
        if (pdfFile == null || size <= 0f) {
            return;
        }
        float left = Math.min(userRect.left, userRect.right);
        float bottom = Math.min(userRect.top, userRect.bottom);
        source[0] = left;
        source[1] = bottom;
        source[2] = left + size;
        source[3] = bottom;
        source[4] = left;
        source[5] = bottom + size;
        for (int i = 0; i < 3; i++) {
            if (!pdfFile.pdfPointToDocument(page, zoom, source[i * 2], source[i * 2 + 1], point)) {
                return;
            }
            target[i * 2] = point[0];
            target[i * 2 + 1] = point[1];
        }
        if (!matrix.setPolyToPoly(source, 0, target, 0, 3)) {
            return;
        }
        float pixelsPerUnit = (float) Math.hypot(target[2] - target[0], target[3] - target[1]) / size;
        if (pixelsPerUnit <= 0f) {
            return;
        }
        float outset = outsetPx / pixelsPerUnit;
        buildPaths(left, bottom, size);
        int edge = shade(color, EDGE_SHADE);
        int saved = canvas.save();
        canvas.concat(matrix);
        strokePaint.setColor(edge);
        strokePaint.setStrokeWidth(size * OUTLINE_WIDTH + 2f * outset);
        fillPaint.setColor(0xFF000000 | color);
        canvas.drawPath(body, fillPaint);
        canvas.drawPath(body, strokePaint);
        strokePaint.setStrokeWidth(size * OUTLINE_WIDTH);
        fillPaint.setColor(shade(color, FOLD_SHADE));
        canvas.drawPath(fold, fillPaint);
        canvas.drawPath(fold, strokePaint);
        strokePaint.setStrokeWidth(size * LINE_WIDTH);
        canvas.drawPath(lines, strokePaint);
        canvas.restoreToCount(saved);
    }

    private void buildPaths(float left, float bottom, float size) {
        float right = left + size;
        float top = bottom + size;
        float inset = size * INSET;
        float foldSize = size * FOLD;
        body.rewind();
        body.moveTo(left + inset, top - inset);
        body.lineTo(right - inset, top - inset);
        body.lineTo(right - inset, bottom + inset + foldSize);
        body.lineTo(right - inset - foldSize, bottom + inset);
        body.lineTo(left + inset, bottom + inset);
        body.close();
        fold.rewind();
        fold.moveTo(right - inset, bottom + inset + foldSize);
        fold.lineTo(right - inset - foldSize, bottom + inset + foldSize);
        fold.lineTo(right - inset - foldSize, bottom + inset);
        fold.close();
        lines.rewind();
        float lineLeft = left + inset + size * LINE_MARGIN;
        float lineRight = right - inset - size * LINE_MARGIN;
        for (int i = 0; i < LINE_COUNT; i++) {
            float y = top - inset - size * (FIRST_LINE + LINE_STEP * i);
            float end = i == LINE_COUNT - 1 ? lineLeft + (lineRight - lineLeft) * LAST_LINE_LENGTH : lineRight;
            lines.moveTo(lineLeft, y);
            lines.lineTo(end, y);
        }
    }
}
