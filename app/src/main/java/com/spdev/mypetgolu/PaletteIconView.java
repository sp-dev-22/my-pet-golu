package com.spdev.mypetgolu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Code-drawn artist-palette icon (no emoji) for the per-chat
 * wallpaper button in the chat header (v0.12.0). Drawn with Canvas:
 * a rounded palette blob with a thumb hole and colour dots.
 */
public class PaletteIconView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int inkColor;

    public PaletteIconView(Context c, int inkColor) {
        super(c);
        this.inkColor = inkColor;
        setContentDescription("Chat wallpaper");
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int size = Ui.dp(getContext(), 40);
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) * 0.36f;

        // palette body: filled circle in panel colour, ink outline
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.CARD);
        canvas.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, r * 0.10f));
        paint.setColor(inkColor);
        canvas.drawCircle(cx, cy, r, paint);

        // colour dots on the palette
        int[] dots = {0xFFEF6C00, 0xFF2E7D32, 0xFF1565C0, 0xFF7B1FA2};
        float[][] pos = {
                {-0.45f, -0.35f}, {0.05f, -0.55f},
                {0.50f, -0.20f}, {-0.55f, 0.25f}
        };
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < dots.length; i++) {
            paint.setColor(dots[i]);
            canvas.drawCircle(cx + pos[i][0] * r, cy + pos[i][1] * r, r * 0.20f, paint);
        }

        // thumb hole
        paint.setColor(Ui.BG);
        canvas.drawOval(new RectF(cx + r * 0.18f, cy + r * 0.30f,
                cx + r * 0.62f, cy + r * 0.68f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, r * 0.07f));
        paint.setColor(inkColor);
        canvas.drawOval(new RectF(cx + r * 0.18f, cy + r * 0.30f,
                cx + r * 0.62f, cy + r * 0.68f), paint);
    }
}
