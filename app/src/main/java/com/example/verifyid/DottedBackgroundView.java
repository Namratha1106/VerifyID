package com.example.verifyid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;

public class DottedBackgroundView extends View {
    private Paint backgroundPaint;
    private Paint dotPaint;
    private float dotRadius;
    private float gridSpacing;

    public DottedBackgroundView(Context context) {
        super(context);
        init();
    }

    public DottedBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DottedBackgroundView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        backgroundPaint.setColor(0xFFF3F7FD); // Explicit light background fallback color

        dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotPaint.setColor(0x408BB3E2); // Subtle blue dot grid color matching reference
        dotPaint.setStyle(Paint.Style.FILL);

        float density = getResources().getDisplayMetrics().density;
        dotRadius = 1.3f * density;
        gridSpacing = 28f * density;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            backgroundPaint.setShader(new LinearGradient(
                    0, 0, 0, h,
                    new int[]{0xFFF3F7FD, 0xFFEDF3FC, 0xFFE8F0FB},
                    new float[]{0.0f, 0.5f, 1.0f},
                    Shader.TileMode.CLAMP
            ));
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        // Draw background gradient
        canvas.drawRect(0, 0, width, height, backgroundPaint);

        // Draw grid of dots
        for (float xPos = gridSpacing / 2; xPos < width; xPos += gridSpacing) {
            for (float yPos = gridSpacing / 2; yPos < height; yPos += gridSpacing) {
                canvas.drawCircle(xPos, yPos, dotRadius, dotPaint);
            }
        }
    }
}
