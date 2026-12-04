// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import com.github.barteksc.pdfviewer.support.PdfiumTestSupport;
import com.shockwave.pdfium.util.Size;
import org.junit.Test;
import static org.junit.Assert.*;

public class PdfFileViewSizeTest extends PdfiumTestSupport.InitializedTest {
    @Test
    public void aViewResizedDuringDecodingNeedsANewLayout() {
        PdfFile file = PdfFileTestSupport.uniform(3, 100, 200).view(1080, 2282).build();
        assertTrue("a portrait layout shown in a landscape view must be redone",
                file.needsLayoutFor(2460, 1080));
    }

    @Test
    public void theViewTheLayoutWasMadeForNeedsNoNewLayout() {
        PdfFile file = PdfFileTestSupport.uniform(3, 100, 200).view(1080, 2282).build();
        assertFalse(file.needsLayoutFor(1080, 2282));
    }

    @Test
    public void aViewWithoutASizeNeedsNoNewLayout() {
        PdfFile file = PdfFileTestSupport.uniform(3, 100, 200).view(1080, 2282).build();
        assertFalse(file.needsLayoutFor(0, 2282));
        assertFalse(file.needsLayoutFor(1080, 0));
    }

    @Test
    public void aNewLayoutFitsThePagesToTheNewWidth() {
        PdfFile file = PdfFileTestSupport.uniform(3, 100, 200).view(1080, 2282).build();
        assertEquals(1080, file.getMaxPageWidth(), 0.5f);

        file.recalculatePageSizes(new Size(2460, 1080));

        assertEquals(2460, file.getMaxPageWidth(), 0.5f);
        assertFalse(file.needsLayoutFor(2460, 1080));
    }
}
