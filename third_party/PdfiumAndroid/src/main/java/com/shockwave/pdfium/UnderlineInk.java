// Written by Mudlej. License is GPLv3.
package com.shockwave.pdfium;

public final class UnderlineInk {
    private static final float SHADE = 0.55f;

    private UnderlineInk() {}

    public static int of(int color) {
        int red = (int) (((color >> 16) & 0xFF) * SHADE);
        int green = (int) (((color >> 8) & 0xFF) * SHADE);
        int blue = (int) ((color & 0xFF) * SHADE);
        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }
}
