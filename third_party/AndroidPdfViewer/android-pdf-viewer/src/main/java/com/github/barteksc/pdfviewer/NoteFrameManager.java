// Written by Mudlej. License is GPLv3.
package com.github.barteksc.pdfviewer;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

import com.shockwave.pdfium.util.SizeF;

final class NoteFrameManager {

    private static final int ACCENT_COLOR = 0xFF3F51B5;
    private static final float HANDLE_RADIUS_DP = 6f;
    private static final float MIN_HANDLE_RADIUS_DP = 2f;
    private static final float HANDLE_SIZE_FRACTION = 0.1f;
    private static final float FRAME_MARGIN_FRACTION = 0.2f;
    private static final float HANDLE_TOUCH_RADIUS_DP = 22f;
    private static final float BODY_TOUCH_SLOP_DP = 12f;
    private static final float BORDER_STROKE_WIDTH_DP = 1.5f;
    private static final float BORDER_DASH_LENGTH_DP = 6f;
    private static final float BORDER_GAP_LENGTH_DP = 4f;
    private static final float MIN_NOTE_SIZE = 12f;
    private static final float MAX_NOTE_SIZE = 144f;

    private final PDFView pdfView;
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float handleRadius;
    private final float minHandleRadius;
    private final float handleTouchRadius;
    private final float bodyTouchSlop;

    private PDFView.PageNote note;
    private final StampFrame frame = new StampFrame();
    private final RectF startFrame = new RectF();
    private float aspect = 1f;
    private StampPlacementManager.DragMode dragMode = StampPlacementManager.DragMode.NONE;
    private float lastDocX;
    private float lastDocY;
    private PDFView.PageNote hiddenNote;

    NoteFrameManager(PDFView pdfView) {
        this.pdfView = pdfView;
        float density = pdfView.getResources().getDisplayMetrics().density;
        handleRadius = HANDLE_RADIUS_DP * density;
        minHandleRadius = MIN_HANDLE_RADIUS_DP * density;
        handleTouchRadius = HANDLE_TOUCH_RADIUS_DP * density;
        bodyTouchSlop = BODY_TOUCH_SLOP_DP * density;
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(BORDER_STROKE_WIDTH_DP * density);
        borderPaint.setColor(ACCENT_COLOR);
        borderPaint.setPathEffect(new DashPathEffect(
                new float[]{BORDER_DASH_LENGTH_DP * density, BORDER_GAP_LENGTH_DP * density}, 0));
        handlePaint.setStyle(Paint.Style.FILL);
        handlePaint.setColor(ACCENT_COLOR);
    }

    boolean select(PDFView.PageNote selected) {
        PdfFile pdfFile = pdfView.pdfFile;
        if (pdfFile == null || selected == null || selected.pdfBounds == null) {
            return false;
        }
        RectF bounds = selected.pdfBounds;
        RectF frameRect = pdfFile.userRectToFrame(selected.pageIndex, bounds.left, bounds.bottom,
                bounds.right, bounds.top);
        if (frameRect.width() <= 0 || frameRect.height() <= 0) {
            return false;
        }
        if (hiddenNote != null && !hiddenNote.sameAnnotation(selected)) {
            showHiddenNote();
        }
        note = selected;
        frame.left = frameRect.left;
        frame.top = frameRect.top;
        frame.right = frameRect.right;
        frame.bottom = frameRect.bottom;
        aspect = selected.editable ? frameRect.height() / frameRect.width() : 1f;
        dragMode = StampPlacementManager.DragMode.NONE;
        return true;
    }

    void clear() {
        showHiddenNote();
        note = null;
        dragMode = StampPlacementManager.DragMode.NONE;
    }

    private void hideNoteWhileDragging() {
        if (hiddenNote == null && note != null && note.appDrawn && pdfView.setNoteHidden(note, true)) {
            hiddenNote = note;
        }
    }

    private void showHiddenNote() {
        if (hiddenNote != null && pdfView.setNoteHidden(hiddenNote, false)) {
            hiddenNote = null;
        }
    }

    void recycle() {
        clear();
        hiddenNote = null;
    }

    PDFView.PageNote getNote() {
        return note;
    }

    boolean isDragging() {
        return dragMode != StampPlacementManager.DragMode.NONE;
    }

    void draw(Canvas canvas) {
        if (note == null) {
            return;
        }
        RectF docRect = displayRect();
        if (docRect == null || docRect.width() <= 0) {
            return;
        }
        drawNote(canvas);
        canvas.drawRect(docRect, borderPaint);
        if (!note.editable) {
            return;
        }
        float radius = Math.max(minHandleRadius,
                Math.min(handleRadius, HANDLE_SIZE_FRACTION * Math.min(docRect.width(), docRect.height())));
        canvas.drawCircle(docRect.left, docRect.top, radius, handlePaint);
        canvas.drawCircle(docRect.right, docRect.top, radius, handlePaint);
        canvas.drawCircle(docRect.left, docRect.bottom, radius, handlePaint);
        canvas.drawCircle(docRect.right, docRect.bottom, radius, handlePaint);
    }

    private void drawNote(Canvas canvas) {
        PdfFile pdfFile = pdfView.pdfFile;
        if (pdfFile == null || !note.appDrawn) {
            return;
        }
        RectF userRect = pdfFile.frameRectToUser(note.pageIndex, frame.left, frame.top, frame.right, frame.bottom);
        pdfView.getNoteIcon().draw(canvas, pdfFile, note.pageIndex, pdfView.getZoom(), userRect, note.color,
                pdfView.noteOutsetPx());
    }

    boolean handleTouch(MotionEvent event) {
        if (note == null || !note.editable || pdfView.pdfFile == null) {
            return false;
        }
        float docX = -pdfView.getCurrentXOffset() + event.getX();
        float docY = -pdfView.getCurrentYOffset() + event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return beginDrag(docX, docY);
            case MotionEvent.ACTION_MOVE:
                if (isDragging()) {
                    moveDrag(docX, docY);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
                if (isDragging()) {
                    dragMode = StampPlacementManager.DragMode.NONE;
                    finishDrag();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                if (isDragging()) {
                    dragMode = StampPlacementManager.DragMode.NONE;
                    showHiddenNote();
                    restoreStartFrame();
                    return true;
                }
                return false;
            default:
                return isDragging();
        }
    }

    private boolean beginDrag(float docX, float docY) {
        RectF docRect = displayRect();
        if (docRect == null || docRect.width() <= 0) {
            return false;
        }
        RectF noteRect = docRect();
        boolean smallOnScreen = Math.min(docRect.width(), docRect.height()) < 2f * handleTouchRadius;
        StampPlacementManager.DragMode corner = nearestCorner(docX, docY, docRect);
        if (smallOnScreen && noteRect != null && noteRect.contains(docX, docY)) {
            dragMode = StampPlacementManager.DragMode.MOVE;
        } else if (corner != StampPlacementManager.DragMode.NONE) {
            dragMode = corner;
        } else if (docX >= docRect.left - bodyTouchSlop && docX <= docRect.right + bodyTouchSlop
                && docY >= docRect.top - bodyTouchSlop && docY <= docRect.bottom + bodyTouchSlop) {
            dragMode = StampPlacementManager.DragMode.MOVE;
        } else {
            return false;
        }
        startFrame.set(frame.left, frame.top, frame.right, frame.bottom);
        lastDocX = docX;
        lastDocY = docY;
        return true;
    }

    private StampPlacementManager.DragMode nearestCorner(float docX, float docY, RectF docRect) {
        float[][] corners = {
                {docRect.left, docRect.top},
                {docRect.right, docRect.top},
                {docRect.left, docRect.bottom},
                {docRect.right, docRect.bottom},
        };
        StampPlacementManager.DragMode[] modes = {
                StampPlacementManager.DragMode.RESIZE_TL,
                StampPlacementManager.DragMode.RESIZE_TR,
                StampPlacementManager.DragMode.RESIZE_BL,
                StampPlacementManager.DragMode.RESIZE_BR,
        };
        StampPlacementManager.DragMode nearest = StampPlacementManager.DragMode.NONE;
        float nearestDistance = Float.MAX_VALUE;
        for (int i = 0; i < corners.length; i++) {
            float dx = docX - corners[i][0];
            float dy = docY - corners[i][1];
            float distance = dx * dx + dy * dy;
            if (hitsCorner(docX, docY, corners[i][0], corners[i][1]) && distance < nearestDistance) {
                nearest = modes[i];
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private boolean hitsCorner(float docX, float docY, float cornerX, float cornerY) {
        float dx = docX - cornerX;
        float dy = docY - cornerY;
        return dx * dx + dy * dy <= handleTouchRadius * handleTouchRadius;
    }

    private void moveDrag(float docX, float docY) {
        PdfFile pdfFile = pdfView.pdfFile;
        RectF docRect = docRect();
        if (pdfFile == null || docRect == null || docRect.width() <= 0 || docRect.height() <= 0) {
            return;
        }
        SizeF frameSize = pdfFile.getPageFrameSize(note.pageIndex);
        float frameWidth = frameSize.getWidth();
        float frameHeight = frameSize.getHeight();
        if (frameWidth <= 0 || frameHeight <= 0) {
            return;
        }
        float scaleX = (frame.right - frame.left) / docRect.width();
        float scaleY = (frame.bottom - frame.top) / docRect.height();
        float dxFrame = (docX - lastDocX) * scaleX;
        float dyFrame = (docY - lastDocY) * scaleY;
        if (dragMode == StampPlacementManager.DragMode.MOVE) {
            frame.move(dxFrame, dyFrame, frameWidth, frameHeight);
        } else {
            frame.resize(dragMode, dxFrame / (1f + FRAME_MARGIN_FRACTION), frameWidth, frameHeight, aspect,
                    MIN_NOTE_SIZE, MAX_NOTE_SIZE);
        }
        lastDocX = docX;
        lastDocY = docY;
        if (frameMoved()) {
            hideNoteWhileDragging();
        }
        pdfView.invalidate();
    }

    private boolean frameMoved() {
        return Math.abs(frame.left - startFrame.left) >= 0.01f || Math.abs(frame.top - startFrame.top) >= 0.01f
                || Math.abs(frame.right - startFrame.right) >= 0.01f
                || Math.abs(frame.bottom - startFrame.bottom) >= 0.01f;
    }

    private void finishDrag() {
        PdfFile pdfFile = pdfView.pdfFile;
        showHiddenNote();
        if (pdfFile == null || note == null) {
            return;
        }
        if (!frameMoved()) {
            return;
        }
        RectF userRect = pdfFile.frameRectToUser(note.pageIndex, frame.left, frame.top, frame.right, frame.bottom);
        if (!pdfView.notifyNoteFrameChanged(note, userRect)) {
            restoreStartFrame();
        }
    }

    private void restoreStartFrame() {
        frame.left = startFrame.left;
        frame.top = startFrame.top;
        frame.right = startFrame.right;
        frame.bottom = startFrame.bottom;
        pdfView.invalidate();
    }

    private RectF displayRect() {
        RectF rect = docRect();
        if (rect == null) {
            return null;
        }
        rect.inset(-FRAME_MARGIN_FRACTION * rect.width(), -FRAME_MARGIN_FRACTION * rect.height());
        return rect;
    }

    private RectF docRect() {
        PdfFile pdfFile = pdfView.pdfFile;
        if (pdfFile == null || note == null) {
            return null;
        }
        return pdfFile.frameRectToDocument(note.pageIndex, pdfView.getZoom(),
                frame.left, frame.top, frame.right, frame.bottom, false);
    }
}
