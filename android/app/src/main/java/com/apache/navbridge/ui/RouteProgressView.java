package com.apache.navbridge.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.R;

/**
 * 3dp route progress bar with red fill, motorbike icon at the progress tip,
 * and destination flag at the right end.
 */
public class RouteProgressView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Drawable bikeIcon;
    private Drawable flagIcon;
    private int viewHeightPx;
    private int bikeSizePx;
    private int flagSizePx;
    private float trackStrokePx;
    private float progress = 0f; // 0.0 .. 1.0

    public RouteProgressView(Context context) {
        super(context);
        init(context);
    }

    public RouteProgressView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public RouteProgressView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        trackStrokePx = dp(ctx, 3f);
        bikeSizePx = Math.round(dp(ctx, 20f));
        flagSizePx = Math.round(dp(ctx, 18f));
        viewHeightPx = Math.round(dp(ctx, 24f));

        trackPaint.setColor(ContextCompat.getColor(ctx, R.color.border_subtle));
        trackPaint.setStrokeWidth(trackStrokePx);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);

        fillPaint.setColor(ContextCompat.getColor(ctx, R.color.accent_red));
        fillPaint.setStrokeWidth(trackStrokePx);
        fillPaint.setStrokeCap(Paint.Cap.ROUND);

        bikeIcon = ContextCompat.getDrawable(ctx, R.drawable.ic_motorbike);
        flagIcon = ContextCompat.getDrawable(ctx, R.drawable.ic_flag);
    }

    public void setProgress(float fraction) {
        float clamped = Math.max(0f, Math.min(1f, fraction));
        if (Math.abs(clamped - progress) > 0.001f) {
            progress = clamped;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(viewHeightPx, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float startX = bikeSizePx / 2f;
        float endX = getWidth() - flagSizePx - dp(getContext(), 4f);
        if (endX <= startX) return;

        float centerY = getHeight() / 2f;
        canvas.drawLine(startX, centerY, endX, centerY, trackPaint);

        float tipX = startX + (endX - startX) * progress;
        if (tipX > startX) {
            canvas.drawLine(startX, centerY, tipX, centerY, fillPaint);
        }

        if (flagIcon != null) {
            int fLeft = Math.round(endX + dp(getContext(), 2f));
            int fTop = Math.round(centerY - flagSizePx / 2f);
            flagIcon.setBounds(fLeft, fTop, fLeft + flagSizePx, fTop + flagSizePx);
            flagIcon.draw(canvas);
        }

        if (bikeIcon != null) {
            int bLeft = Math.round(tipX - bikeSizePx / 2f);
            int bTop = Math.round(centerY - bikeSizePx / 2f);
            bikeIcon.setBounds(bLeft, bTop, bLeft + bikeSizePx, bTop + bikeSizePx);
            bikeIcon.draw(canvas);
        }
    }

    private static float dp(Context ctx, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }
}
