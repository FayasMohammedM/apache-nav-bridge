package com.apache.navbridge.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.R;

/**
 * 2 rows x 16 columns checkered-flag strip using theme text color and transparent.
 */
public class CheckeredFlagView extends View {

    private static final int ROWS = 2;
    private static final int COLS = 16;

    private final Paint paint = new Paint();
    private int desiredHeightPx;

    public CheckeredFlagView(Context context) {
        super(context);
        init(context);
    }

    public CheckeredFlagView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CheckeredFlagView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        paint.setColor(ContextCompat.getColor(ctx, R.color.text_primary));
        desiredHeightPx = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 16f, ctx.getResources().getDisplayMetrics()));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(desiredHeightPx, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cellW = getWidth() / (float) COLS;
        float cellH = getHeight() / (float) ROWS;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                if ((r + c) % 2 == 0) {
                    canvas.drawRect(c * cellW, r * cellH, (c + 1) * cellW, (r + 1) * cellH, paint);
                }
            }
        }
    }
}
