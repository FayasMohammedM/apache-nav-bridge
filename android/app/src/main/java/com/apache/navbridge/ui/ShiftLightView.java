package com.apache.navbridge.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.R;

/**
 * 10-segment RPM shift-light bar:
 * 1-5 green (success), 6-7 amber (warning), 8-10 red (accent).
 */
public class ShiftLightView extends View {

    public static final int MAX_RPM = 9500;
    private static final int SEGMENTS = 10;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float gapPx;
    private float cornerPx;
    private int barHeightPx;
    private int colorGreen;
    private int colorAmber;
    private int colorRed;
    private int colorUnlit;

    private int litCount = 0;

    public ShiftLightView(Context context) {
        super(context);
        init(context);
    }

    public ShiftLightView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public ShiftLightView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        gapPx = dp(ctx, 3f);
        cornerPx = dp(ctx, 4f);
        barHeightPx = Math.round(dp(ctx, 8f));
        colorGreen = ContextCompat.getColor(ctx, R.color.accent_green);
        colorAmber = ContextCompat.getColor(ctx, R.color.accent_amber);
        colorRed = ContextCompat.getColor(ctx, R.color.accent_red);
        colorUnlit = ContextCompat.getColor(ctx, R.color.border_subtle);
        setRpm(0);
    }

    public void setRpm(int rpm) {
        int clamped = Math.max(0, Math.min(MAX_RPM, rpm));
        int nextLit = Math.round((clamped * (float) SEGMENTS) / MAX_RPM);
        if (nextLit != litCount || getContentDescription() == null) {
            litCount = nextLit;
            setContentDescription("Shift light, " + litCount + " of 10 lit");
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = resolveSize(barHeightPx + getPaddingTop() + getPaddingBottom(), heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float availW = getWidth() - getPaddingLeft() - getPaddingRight();
        if (availW <= 0) return;

        float segW = (availW - gapPx * (SEGMENTS - 1)) / SEGMENTS;
        float top = getPaddingTop();
        float bottom = top + barHeightPx;

        for (int i = 0; i < SEGMENTS; i++) {
            float left = getPaddingLeft() + i * (segW + gapPx);
            rect.set(left, top, left + segW, bottom);
            if (i < litCount) {
                if (i < 5) {
                    paint.setColor(colorGreen);
                } else if (i < 7) {
                    paint.setColor(colorAmber);
                } else {
                    paint.setColor(colorRed);
                }
            } else {
                paint.setColor(colorUnlit);
            }
            canvas.drawRoundRect(rect, cornerPx, cornerPx, paint);
        }
    }

    private static float dp(Context ctx, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }
}
