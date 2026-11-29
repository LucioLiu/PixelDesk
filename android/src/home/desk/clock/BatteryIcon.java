package home.desk.clock;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

final class BatteryIcon extends Drawable {
    private final Paint paint = new Paint();
    private int percent = -1, color = Panel.INK;
    private boolean charging, plugged;

    void update(int percent, boolean charging, boolean plugged, int color) {
        this.percent = percent;
        this.charging = charging;
        this.plugged = plugged;
        this.color = color;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        canvas.save();
        canvas.translate(b.left, b.top);
        canvas.scale(b.width() / 23f, b.height() / 13f);
        paint.setColor(color);
        canvas.drawRect(0, 1, 20, 12, paint);
        canvas.drawRect(20, 4, 22, 9, paint);
        paint.setColor(Panel.BG);
        canvas.drawRect(2, 3, 18, 10, paint);
        paint.setColor(color);
        if (percent > 0) canvas.drawRect(3, 4, 3 + Math.round(14 * percent / 100f), 9, paint);
        if (plugged || charging) {
            paint.setColor(Panel.BG);
            canvas.drawRect(7, 1, 14, 12, paint);
            paint.setColor(color);
            if (charging) {
                canvas.drawRect(11, 1, 14, 5, paint);
                canvas.drawRect(8, 5, 13, 7, paint);
                canvas.drawRect(8, 7, 10, 11, paint);
            } else {
                canvas.drawRect(8, 2, 10, 5, paint);
                canvas.drawRect(12, 2, 14, 5, paint);
                canvas.drawRect(8, 5, 14, 8, paint);
                canvas.drawRect(10, 8, 12, 11, paint);
            }
        }
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
