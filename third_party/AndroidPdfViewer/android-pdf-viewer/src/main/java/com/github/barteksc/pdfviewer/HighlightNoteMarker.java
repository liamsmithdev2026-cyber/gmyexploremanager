// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import com.shockwave.pdfium.PdfDocument;
import com.shockwave.pdfium.UnderlineInk;
import java.util.List;

final class HighlightNoteMarker {
    private HighlightNoteMarker() {}

    static boolean groupHasNote(List<PdfDocument.HighlightAnnotation> members) {
        for (PdfDocument.HighlightAnnotation member : members) {
            String note = member.getNote();
            if (note != null && !note.trim().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    static int underlineColor(int highlightColor, boolean nightMode) {
        if (nightMode) {
            return 0xFF000000 | (highlightColor & 0x00FFFFFF);
        }
        return UnderlineInk.of(highlightColor);
    }
}
