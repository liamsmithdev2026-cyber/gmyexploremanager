// Written by Mudlej. License is GPLv3.
package com.shockwave.pdfium;

import org.junit.Test;
import static org.junit.Assert.*;

public class UnderlineInkTest {
    @Test
    public void inkIsAnOpaqueDarkerShadeOfEachChannel() {
        assertEquals(0xFF8C8440, UnderlineInk.of(0xFFFFF176));
    }

    @Test
    public void transparencyIsDroppedAndBlackStaysBlack() {
        assertEquals(0xFF000000, UnderlineInk.of(0x00000000));
        assertEquals(0xFF8C8C8C, UnderlineInk.of(0x00FFFFFF));
    }
}
