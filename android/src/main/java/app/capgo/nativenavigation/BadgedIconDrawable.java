package app.capgo.nativenavigation;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * An icon with a dot at its top right, or a disc with a mark at its bottom right.
 *
 * Same proportions as `badged` and `symbolBadged` in the Swift plugin: a clear ring around the
 * badge keeps it apart from the glyph.
 */
final class BadgedIconDrawable extends Drawable {

    private static final float DOT_SHARE = 0.36f;
    private static final float DISC_SHARE = 0.5f;
    private static final float MARK_SHARE = 0.62f;

    private final Drawable base;
    private final Drawable mark;
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float ring;

    /** @param mark White glyph inside the disc, or null for the plain dot. */
    BadgedIconDrawable(Drawable base, int badgeColor, Drawable mark, float ringPx) {
        this.base = base;
        this.mark = mark;
        this.ring = ringPx;
        badgePaint.setColor(badgeColor);
        ringPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        float radius = (bounds.width() * (mark == null ? DOT_SHARE : DISC_SHARE)) / 2f;
        float centerX = bounds.right - radius * 0.6f;
        float centerY = mark == null ? bounds.top + radius * 0.6f : bounds.bottom - radius * 0.6f;
        float reach = radius + ring;
        int layer = canvas.saveLayer(bounds.left - reach, bounds.top - reach, bounds.right + reach, bounds.bottom + reach, null);
        base.setBounds(bounds);
        base.draw(canvas);
        canvas.drawCircle(centerX, centerY, reach, ringPaint);
        canvas.drawCircle(centerX, centerY, radius, badgePaint);
        if (mark != null) {
            float half = radius * MARK_SHARE;
            mark.setBounds(
                Math.round(centerX - half),
                Math.round(centerY - half),
                Math.round(centerX + half),
                Math.round(centerY + half)
            );
            mark.draw(canvas);
        }
        canvas.restoreToCount(layer);
    }

    @Override
    public void setAlpha(int alpha) {
        base.setAlpha(alpha);
        badgePaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        base.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
