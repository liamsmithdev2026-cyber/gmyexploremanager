// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import android.os.ParcelFileDescriptor;
import java.io.File;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class PdfFileHiddenNoteSaveTest extends PdfFileTestSupport.PageLifetimeTest {
    private final ParcelFileDescriptor descriptor = mock(ParcelFileDescriptor.class);

    private boolean save(boolean decrypted) throws Exception {
        try (MockedStatic<ParcelFileDescriptor> files = mockStatic(ParcelFileDescriptor.class)) {
            files.when(() -> ParcelFileDescriptor.open(any(File.class), anyInt())).thenReturn(descriptor);
            File output = new File("saved.pdf");
            return decrypted ? fixture.file.saveDecryptedCopy(output) : fixture.file.saveAsCopy(output);
        }
    }

    private void theCoreChangesHiddenNotes() {
        when(fixture.core.setNoteAnnotationHidden(eq(fixture.document), anyInt(), anyInt(), anyString(), anyBoolean()))
                .thenReturn(true);
        when(fixture.core.saveAsCopy(fixture.document, descriptor)).thenReturn(true);
        when(fixture.core.saveDecryptedCopy(fixture.document, descriptor)).thenReturn(true);
    }

    @Test
    public void aNoteHiddenForADragIsShownWhileTheFileIsSavedAndHiddenAgainAfter() throws Exception {
        theCoreChangesHiddenNotes();
        assertTrue(fixture.file.setNoteAnnotationHidden(2, 4, "group", true));

        assertTrue(save(false));

        InOrder order = inOrder(fixture.core);
        order.verify(fixture.core).setNoteAnnotationHidden(fixture.document, 2, 4, "group", true);
        order.verify(fixture.core).setNoteAnnotationHidden(fixture.document, 2, 4, "group", false);
        order.verify(fixture.core).saveAsCopy(fixture.document, descriptor);
        order.verify(fixture.core).setNoteAnnotationHidden(fixture.document, 2, 4, "group", true);
        verify(descriptor).close();
    }

    @Test
    public void aDecryptedCopyIsSavedWithTheNoteShownToo() throws Exception {
        theCoreChangesHiddenNotes();
        fixture.file.setNoteAnnotationHidden(2, 4, "group", true);

        assertTrue(save(true));

        InOrder order = inOrder(fixture.core);
        order.verify(fixture.core).setNoteAnnotationHidden(fixture.document, 2, 4, "group", false);
        order.verify(fixture.core).saveDecryptedCopy(fixture.document, descriptor);
        order.verify(fixture.core).setNoteAnnotationHidden(fixture.document, 2, 4, "group", true);
    }

    @Test
    public void aNoteShownAgainBeforeTheSaveIsLeftAlone() throws Exception {
        theCoreChangesHiddenNotes();
        fixture.file.setNoteAnnotationHidden(2, 4, "group", true);
        fixture.file.setNoteAnnotationHidden(2, 4, "group", false);

        assertTrue(save(false));

        verify(fixture.core, times(1)).setNoteAnnotationHidden(fixture.document, 2, 4, "group", true);
        verify(fixture.core, times(1)).setNoteAnnotationHidden(fixture.document, 2, 4, "group", false);
    }

    @Test
    public void aNoteTheCoreCouldNotHideIsNotTouchedByTheSave() throws Exception {
        when(fixture.core.saveAsCopy(fixture.document, descriptor)).thenReturn(true);
        assertFalse(fixture.file.setNoteAnnotationHidden(2, 4, "group", true));

        assertTrue(save(false));

        verify(fixture.core, times(1))
                .setNoteAnnotationHidden(eq(fixture.document), anyInt(), anyInt(), anyString(), anyBoolean());
    }

    @Test
    public void aNoteThatCannotBeShownStopsTheSaveBeforeAnythingIsWritten() throws Exception {
        when(fixture.core.setNoteAnnotationHidden(fixture.document, 2, 4, "group", true)).thenReturn(true);
        when(fixture.core.saveAsCopy(fixture.document, descriptor)).thenReturn(true);
        fixture.file.setNoteAnnotationHidden(2, 4, "group", true);

        try (MockedStatic<ParcelFileDescriptor> files = mockStatic(ParcelFileDescriptor.class)) {
            assertFalse(fixture.file.saveAsCopy(new File("saved.pdf")));
            files.verifyNoInteractions();
        }

        verify(fixture.core, never()).saveAsCopy(any(), any());
        verify(fixture.core).setNoteAnnotationHidden(fixture.document, 2, 4, "group", false);
    }

    @Test
    public void aHiddenNoteThatWasRemovedDoesNotHoldTheSaveBack() throws Exception {
        when(fixture.core.setNoteAnnotationHidden(fixture.document, 2, 4, "group", true)).thenReturn(true);
        when(fixture.core.removeNoteAnnotation(fixture.document, 2, 9, "group")).thenReturn(true);
        when(fixture.core.saveAsCopy(fixture.document, descriptor)).thenReturn(true);
        fixture.file.setNoteAnnotationHidden(2, 4, "group", true);
        assertTrue(fixture.file.removeNoteAnnotation(2, 9, "group"));

        assertTrue(save(false));

        verify(fixture.core, never()).setNoteAnnotationHidden(fixture.document, 2, 4, "group", false);
    }

    @Test
    public void removingAnotherNoteLeavesTheHiddenOneTracked() throws Exception {
        theCoreChangesHiddenNotes();
        when(fixture.core.removeNoteAnnotation(eq(fixture.document), anyInt(), anyInt(), anyString())).thenReturn(true);
        fixture.file.setNoteAnnotationHidden(2, 4, "group", true);
        fixture.file.removeNoteAnnotation(2, 4, "other");
        fixture.file.removeNoteAnnotation(3, 4, "group");

        assertTrue(save(false));

        verify(fixture.core).setNoteAnnotationHidden(fixture.document, 2, 4, "group", false);
        verify(fixture.core, times(2)).setNoteAnnotationHidden(fixture.document, 2, 4, "group", true);
    }

    @Test
    public void theNoteIsHiddenAgainWhenTheSaveFails() throws Exception {
        theCoreChangesHiddenNotes();
        when(fixture.core.saveAsCopy(fixture.document, descriptor)).thenThrow(new IllegalStateException("disk full"));
        fixture.file.setNoteAnnotationHidden(2, 4, "group", true);

        assertThrows(IllegalStateException.class, () -> save(false));

        verify(fixture.core, times(2)).setNoteAnnotationHidden(fixture.document, 2, 4, "group", true);
        verify(descriptor).close();
    }
}
