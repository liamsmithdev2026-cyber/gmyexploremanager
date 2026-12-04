// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import com.shockwave.pdfium.UnderlineInk;

final class UnderlineMarker {
    static final float LINE_HEIGHT_RATIO = 0.05f;
    static final float MIN_WIDTH_DP = 1f;
    static final float WAVE_LENGTH_FACTOR = 12f;
    static final float WAVE_AMPLITUDE_FACTOR = 0.5f;

    private UnderlineMarker() {}

    static int color(int markColor, boolean nightMode) {
        return nightMode ? 0xFF000000 | (markColor & 0x00FFFFFF) : UnderlineInk.of(markColor);
    }

    static float[] frame(float startX, float startY, float endX, float endY, float aboveX, float aboveY) {
        float dx = endX - startX;
        float dy = endY - startY;
        float length = (float) Math.hypot(dx, dy);
        if (length <= 0f) {
            return null;
        }
        float angle = (float) Math.toDegrees(Math.atan2(dy, dx));
        float lineHeight = Math.abs(dx * (aboveY - startY) - dy * (aboveX - startX)) / length;
        return new float[]{length, angle, lineHeight};
    }

    static float width(float lineHeight, float density) {
        return Math.max(lineHeight * LINE_HEIGHT_RATIO, MIN_WIDTH_DP * density);
    }

    static float[] waveSegments(float left, float right, float centerY, float width) {
        float halfWave = width * WAVE_LENGTH_FACTOR / 2f;
        float reach = 2f * width * WAVE_AMPLITUDE_FACTOR;
        if (halfWave <= 0f || right <= left) {
            return new float[0];
        }
        int count = (int) Math.ceil((right - left) / halfWave);
        float[] segments = new float[count * 4];
        float x = left;
        for (int i = 0; i < count; i++) {
            float end = Math.min(x + halfWave, right);
            float direction = i % 2 == 0 ? -1f : 1f;
            segments[i * 4] = (x + end) / 2f;
            segments[i * 4 + 1] = centerY + direction * reach * ((end - x) / halfWave);
            segments[i * 4 + 2] = end;
            segments[i * 4 + 3] = centerY;
            x = end;
        }
        return segments;
    }
}
