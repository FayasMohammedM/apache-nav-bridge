package com.apache.navbridge.nav;

import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;

import com.apache.navbridge.protocol.ManeuverType;

/**
 * Classifies Google Maps navigation arrow direction from the notification's large icon bitmap
 * when the notification text contains only the street name.
 */
public final class MapsIconClassifier {

    private static final int SIZE = 32;

    private MapsIconClassifier() {}

    public static ManeuverType classify(Context context, Notification notification) {
        Bitmap bmp = extractBitmap(context, notification);
        if (bmp == null) {
            return null;
        }
        try {
            return classifyBitmap(bmp);
        } finally {
            bmp.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private static Bitmap extractBitmap(Context context, Notification n) {
        try {
            Drawable d = null;
            Icon largeIcon = n.getLargeIcon();
            if (largeIcon != null) {
                d = largeIcon.loadDrawable(context);
            } else if (n.extras != null) {
                Object raw = n.extras.get(Notification.EXTRA_LARGE_ICON);
                if (raw instanceof Bitmap) {
                    d = new BitmapDrawable(context.getResources(), (Bitmap) raw);
                }
            }
            if (d == null) {
                return null;
            }
            Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, SIZE, SIZE);
            d.draw(new Canvas(b));
            return b;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static ManeuverType classifyBitmap(Bitmap b) {
        int w = b.getWidth();
        int h = b.getHeight();
        int[] pixels = new int[w * h];
        b.getPixels(pixels, 0, w, 0, 0, w, h);

        int bg = pixels[0];
        boolean transparentBg = Color.alpha(bg) < 40;
        int bgR = Color.red(bg);
        int bgG = Color.green(bg);
        int bgB = Color.blue(bg);

        boolean[] fg = new boolean[w * h];
        int x0 = w, x1 = -1, y0 = h, y1 = -1, count = 0;

        for (int y = 0; y < h; y++) {
            int rowOffset = y * w;
            for (int x = 0; x < w; x++) {
                int p = pixels[rowOffset + x];
                int a = Color.alpha(p);
                boolean isFg;
                if (transparentBg) {
                    isFg = a > 140;
                } else {
                    int diff = Math.abs(Color.red(p) - bgR)
                            + Math.abs(Color.green(p) - bgG)
                            + Math.abs(Color.blue(p) - bgB);
                    isFg = a > 140 && diff > 120;
                }
                fg[rowOffset + x] = isFg;
                if (isFg) {
                    count++;
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
            }
        }

        if (count < 20 || (x1 - x0) < 3 || (y1 - y0) < 3) {
            return null;
        }

        float bw = (x1 - x0 + 1);
        int third = Math.max(1, (y1 - y0) / 3);

        Float stem = centroidX(fg, w, x0, x1, y1 - third / 2, y1);
        Float top = centroidX(fg, w, x0, x1, y0, y0 + third);
        Float mid = centroidX(fg, w, x0, x1, y0 + third, y1 - third);
        if (stem == null || top == null) {
            return null;
        }
        if (mid == null) {
            mid = stem;
        }

        float dx = (top - stem) / bw;
        float midDx = (mid - stem) / bw;

        if (Math.abs(dx) < 0.08f && Math.abs(midDx) < 0.08f) {
            return ManeuverType.STRAIGHT;
        }
        if (dx <= -0.30f) {
            return ManeuverType.LEFT;
        }
        if (dx >= 0.30f) {
            return ManeuverType.RIGHT;
        }
        if (dx < -0.08f) {
            return ManeuverType.SLIGHT_LEFT;
        }
        if (dx > 0.08f) {
            return ManeuverType.SLIGHT_RIGHT;
        }
        return ManeuverType.STRAIGHT;
    }

    private static Float centroidX(boolean[] fg, int w, int x0, int x1, int ya, int yb) {
        float sx = 0f;
        int n = 0;
        for (int y = ya; y <= yb; y++) {
            int rowOffset = y * w;
            for (int x = x0; x <= x1; x++) {
                if (fg[rowOffset + x]) {
                    sx += x;
                    n++;
                }
            }
        }
        return n == 0 ? null : (sx / n);
    }
}
