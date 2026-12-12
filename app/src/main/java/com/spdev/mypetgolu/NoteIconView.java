package com.spdev.mypetgolu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * Code-drawn note/text icon for voice-note widgets (v0.11.1).
 *
 * A page with a folded corner and three text lines, drawn with
 * Canvas - no emoji, no image asset. Tapping it toggles the hidden
 * text of a voice note; {@link #setTextShown(boolean)} fills the
 * page lightly while the text is showing, so the state is visible
 * at a glance. The caller owns the click listener and the size
 * (36dp square is the intended touch target).
 */
public class NoteIconView extends View {

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path page = new Path();
    private int iconColor;
    private boolean textShown = false;

    public NoteIconView(Context context, int iconColor) {
        super(context);
        this.iconColor = iconColor;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        setClickable(true);
        setFocusable(true);
        setContentDescription("Show text");
    }

    /** Colour of the page outline and text lines. */
    public void setIconColor(int color) {
        iconColor = color;
        invalidate();
    }

    /** True while the voice note's text is visible under the widget. */
    public void setTextShown(boolean shown) {
        textShown = shown;
        setContentDescription(shown ? "Hide text" : "Show text");
        invalidate();
    }

    public boolean isTextShown() {
        return textShown;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desired = Ui.dp(getContext(), 36);
        setMeasuredDimension(resolveSize(desired, widthMeasureSpec),
                resolveSize(desired, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Page geometry, centred in the view with a folded top-right
        // corner. All proportions of the view size, so any size works.
        float left = w * 0.28f;
        float right = w * 0.72f;
        float top = h * 0.18f;
        float bottom = h * 0.82f;
        float fold = w * 0.16f;

        page.reset();
        page.moveTo(left, top);
        page.lineTo(right - fold, top);
        page.lineTo(right, top + fold);
        page.lineTo(right, bottom);
        page.lineTo(left, bottom);
        page.close();

        if (textShown) {
            // Light fill = text is showing.
            fill.setColor((0x3D << 24) | (iconColor & 0x00FFFFFF));
            canvas.drawPath(page, fill);
        }

        stroke.setColor(iconColor);
        stroke.setStrokeWidth(Math.max(1.5f, w * 0.055f));
        canvas.drawPath(page, stroke);

        // Folded corner.
        canvas.drawLine(right - fold, top, right - fold, top + fold, stroke);
        canvas.drawLine(right - fold, top + fold, right, top + fold, stroke);

        // Three text lines (the last one shorter, like real writing).
        float lineLeft = left + w * 0.09f;
        float lineRight = right - w * 0.09f;
        float[] lineY = {h * 0.42f, h * 0.56f, h * 0.70f};
        for (int i = 0; i < lineY.length; i++) {
            float end = i == lineY.length - 1
                    ? lineLeft + (lineRight - lineLeft) * 0.6f
                    : lineRight;
            canvas.drawLine(lineLeft, lineY[i], end, lineY[i], stroke);
        }
    }
}
