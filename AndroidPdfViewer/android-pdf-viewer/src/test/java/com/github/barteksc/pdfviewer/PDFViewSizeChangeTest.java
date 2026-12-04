// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import org.junit.Test;
import static org.junit.Assert.*;

public class PDFViewSizeChangeTest {
    @Test
    public void aLoadedDocumentRelaysOutBeforeItsFirstTileIsDrawn() {
        assertTrue("a resize between load and first draw must recompute page sizes",
                PDFView.acceptsSizeChange(PDFView.State.LOADED, true));
    }

    @Test
    public void aShownDocumentRelaysOut() {
        assertTrue("a resize after the first draw must recompute page sizes",
                PDFView.acceptsSizeChange(PDFView.State.SHOWN, true));
    }

    @Test
    public void nothingRelaysOutWithoutALoadedDocument() {
        for (PDFView.State state : PDFView.State.values()) {
            assertFalse("no document means no page sizes to recompute in " + state,
                    PDFView.acceptsSizeChange(state, false));
        }
        assertFalse("a document still decoding has no page sizes yet",
                PDFView.acceptsSizeChange(PDFView.State.DEFAULT, true));
        assertFalse("a failed document has no page sizes",
                PDFView.acceptsSizeChange(PDFView.State.ERROR, true));
    }
}
