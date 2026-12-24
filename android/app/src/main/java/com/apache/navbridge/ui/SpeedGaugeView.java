package com.apache.navbridge.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.R;

/**
 * Semicircle speed gauge (0-120 km/h), 10dp rounded arc, 13 inner ticks,
 * 200ms DecelerateInterpolator animation.
 */
public class SpeedGaugeView extends View {

    public static final int MAX_SPEED_KMH = 120;
    private static final int TICK_COUNT = 13;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint speedTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private float strokePx;
    private float tickLenPx;
    private float tickInsetPx;
    private float padPx;
    private float bottomInsetPx;
    private float speedOffsetPx;
    private float unitOffsetPx;

    private final float[] tickLines = new float[TICK_COUNT * 4];
    private float centerX;
    private float speedY;
    private float unitY;

    private int targetSpeed = 0;
    private float animatedSpeed = 0f;
    private int cachedRoundedSpeed = 0;
    private String cachedSpeedStr = "0";
    private ValueAnimator animator;

    public SpeedGaugeView(Context context) {
        super(context);
        init(context);
    }

    public SpeedGaugeView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SpeedGaugeView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        strokePx = dp(ctx, 10f);
        tickLenPx = dp(ctx, 6f);
        tickInsetPx = dp(ctx, 10f);
        padPx = strokePx / 2f + dp(ctx, 6f);
        bottomInsetPx = dp(ctx, 12f);
        speedOffsetPx = dp(ctx, 22f);
        unitOffsetPx = dp(ctx, 16f);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokePx);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(ContextCompat.getColor(ctx, R.color.border_subtle));

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(strokePx);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setColor(ContextCompat.getColor(ctx, R.color.accent_red));

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeWidth(dp(ctx, 1f));
        tickPaint.setColor(ContextCompat.getColor(ctx, R.color.text_muted));

        speedTextPaint.setTextAlign(Paint.Align.CENTER);
        speedTextPaint.setTextSize(sp(ctx, 36f));
        speedTextPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        speedTextPaint.setColor(ContextCompat.getColor(ctx, R.color.text_primary));

        unitTextPaint.setTextAlign(Paint.Align.CENTER);
        unitTextPaint.setTextSize(sp(ctx, 11f));
        unitTextPaint.setColor(ContextCompat.getColor(ctx, R.color.text_muted));
    }

    public void setSpeed(int speedKmh) {
        int clamped = Math.max(0, Math.min(MAX_SPEED_KMH, speedKmh));
        if (clamped == targetSpeed) {
            return;
        }
        targetSpeed = clamped;
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(animatedSpeed, clamped);
        animator.setDuration(200L);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            animatedSpeed = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int desiredH = Math.round(w * 0.54f + strokePx);
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float diameter = Math.min(w - padPx * 2f, (h - padPx) * 2f);
        float radius = diameter / 2f;
        centerX = w / 2f;
        float cy = h - bottomInsetPx;

        arcBounds.set(centerX - radius, cy - radius, centerX + radius, cy + radius);

        float outerR = radius - strokePx / 2f - tickInsetPx;
        float innerR = outerR - tickLenPx;
        for (int i = 0; i < TICK_COUNT; i++) {
            double angleRad = Math.toRadians(180.0 + (i * 180.0 / (TICK_COUNT - 1)));
            float cos = (float) Math.cos(angleRad);
            float sin = (float) Math.sin(angleRad);
            int base = i * 4;
            tickLines[base] = centerX + outerR * cos;
            tickLines[base + 1] = cy + outerR * sin;
            tickLines[base + 2] = centerX + innerR * cos;
            tickLines[base + 3] = cy + innerR * sin;
        }

        speedY = cy - speedOffsetPx;
        unitY = speedY + unitOffsetPx;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawArc(arcBounds, 180f, 180f, false, trackPaint);
        float sweep = (animatedSpeed / MAX_SPEED_KMH) * 180f;
        if (sweep > 0.5f) {
            canvas.drawArc(arcBounds, 180f, sweep, false, progressPaint);
        }

        canvas.drawLines(tickLines, tickPaint);

        int rounded = Math.round(animatedSpeed);
        if (rounded != cachedRoundedSpeed) {
            cachedRoundedSpeed = rounded;
            cachedSpeedStr = String.valueOf(rounded);
        }
        canvas.drawText(cachedSpeedStr, centerX, speedY, speedTextPaint);
        canvas.drawText("km/h", centerX, unitY, unitTextPaint);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
        }
        super.onDetachedFromWindow();
    }

    private static float dp(Context ctx, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    private static float sp(Context ctx, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, ctx.getResources().getDisplayMetrics());
    }
}
