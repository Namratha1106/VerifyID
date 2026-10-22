package com.example.verifyid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;

public class FaceScanIllustrationView extends View {

    private Paint bgPaint;
    private Paint studioPaint;
    private Paint hairPaint;
    private Paint skinPaint;
    private Paint shadowPaint;
    private Paint featurePaint;
    private Paint browPaint;
    private Paint lipPaint;
    private Paint clothesPaint;
    private Paint ovalPaint;

    private final RectF studioRect = new RectF();
    private final RectF ovalRect = new RectF();
    private final Path hairPath = new Path();
    private final Path clothesPath = new Path();
    private final Path facePath = new Path();
    private final Path neckPath = new Path();

    public FaceScanIllustrationView(Context context) {
        super(context);
        init();
    }

    public FaceScanIllustrationView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public FaceScanIllustrationView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        studioPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        hairPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        hairPaint.setStyle(Paint.Style.FILL);

        skinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        skinPaint.setStyle(Paint.Style.FILL);

        shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadowPaint.setStyle(Paint.Style.FILL);

        featurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        featurePaint.setStyle(Paint.Style.FILL);

        browPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        browPaint.setStyle(Paint.Style.STROKE);

        lipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        lipPaint.setStyle(Paint.Style.FILL);

        clothesPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        clothesPaint.setStyle(Paint.Style.FILL);

        ovalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ovalPaint.setStyle(Paint.Style.STROKE);
        ovalPaint.setColor(0xFF10B981); // Emerald Green
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;

        float density = getResources().getDisplayMetrics().density;

        bgPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                new int[]{0xFFF3F7FD, 0xFFEDF3FC},
                new float[]{0.0f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        studioPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                new int[]{0xFF90A4AE, 0xFF78909C, 0xFF607D8B},
                new float[]{0.0f, 0.5f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        skinPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                new int[]{0xFFFAD7C0, 0xFFE8B89B},
                new float[]{0.0f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        hairPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                new int[]{0xFF212121, 0xFF121212},
                new float[]{0.0f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        browPaint.setStrokeWidth(2f * density);
        browPaint.setColor(0xFF1E1E1E);

        ovalPaint.setStrokeWidth(2.8f * density);
        ovalPaint.setPathEffect(new DashPathEffect(new float[]{10f * density, 8f * density}, 0));
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w / 2f;
        float cy = h / 2f;
        float density = getResources().getDisplayMetrics().density;

        // 1. Studio Backdrop Rect
        float studioW = w * 0.65f;
        float studioH = h * 0.92f;
        float sLeft = cx - studioW / 2f;
        float sTop = cy - studioH / 2f;
        studioRect.set(sLeft, sTop, sLeft + studioW, sTop + studioH);

        canvas.drawRoundRect(studioRect, 16f * density, 16f * density, studioPaint);

        // 2. Person Portrait Inside Studio Rect
        // Clothes (White sweater)
        float bodyTop = cy + 30f * density;
        clothesPath.reset();
        clothesPath.moveTo(sLeft + 10f * density, sTop + studioH);
        clothesPath.cubicTo(
                sLeft + 20f * density, bodyTop + 15f * density,
                cx - 30f * density, bodyTop + 10f * density,
                cx - 18f * density, bodyTop + 22f * density
        );
        clothesPath.cubicTo(
                cx, bodyTop + 32f * density,
                cx + 18f * density, bodyTop + 22f * density,
                cx + 30f * density, bodyTop + 10f * density
        );
        clothesPath.cubicTo(
                sLeft + studioW - 20f * density, bodyTop + 15f * density,
                sLeft + studioW - 10f * density, sTop + studioH,
                sLeft + studioW - 10f * density, sTop + studioH
        );
        clothesPath.close();

        clothesPaint.setColor(0xFFF5F5F5);
        canvas.drawPath(clothesPath, clothesPaint);

        // Neck
        neckPath.reset();
        neckPath.moveTo(cx - 18f * density, bodyTop - 10f * density);
        neckPath.lineTo(cx - 18f * density, bodyTop + 22f * density);
        neckPath.quadTo(cx, bodyTop + 30f * density, cx + 18f * density, bodyTop + 22f * density);
        neckPath.lineTo(cx + 18f * density, bodyTop - 10f * density);
        neckPath.close();

        shadowPaint.setColor(0xFFD49E82);
        canvas.drawPath(neckPath, shadowPaint);

        // Hair Background (Voluminous wavy dark hair)
        hairPath.reset();
        float hairTop = cy - 85f * density;
        hairPath.moveTo(cx - 45f * density, hairTop + 30f * density);
        hairPath.cubicTo(
                cx - 55f * density, hairTop - 10f * density,
                cx + 55f * density, hairTop - 10f * density,
                cx + 45f * density, hairTop + 30f * density
        );
        hairPath.cubicTo(
                sLeft + studioW - 5f * density, cy - 20f * density,
                sLeft + studioW - 15f * density, sTop + studioH,
                cx + 25f * density, sTop + studioH
        );
        hairPath.lineTo(cx - 25f * density, sTop + studioH);
        hairPath.cubicTo(
                sLeft + 15f * density, sTop + studioH,
                sLeft + 5f * density, cy - 20f * density,
                cx - 45f * density, hairTop + 30f * density
        );
        hairPath.close();

        canvas.drawPath(hairPath, hairPaint);

        // Face Structure
        float faceW = 60f * density;
        float faceH = 75f * density;
        float faceTop = cy - 55f * density;

        facePath.reset();
        facePath.moveTo(cx - faceW / 2f, faceTop + 15f * density);
        facePath.cubicTo(
                cx - faceW / 2f, faceTop - 5f * density,
                cx + faceW / 2f, faceTop - 5f * density,
                cx + faceW / 2f, faceTop + 15f * density
        );
        facePath.cubicTo(
                cx + faceW / 2f, faceTop + 45f * density,
                cx + faceW * 0.3f, faceTop + faceH,
                cx, faceTop + faceH
        );
        facePath.cubicTo(
                cx - faceW * 0.3f, faceTop + faceH,
                cx - faceW / 2f, faceTop + 45f * density,
                cx - faceW / 2f, faceTop + 15f * density
        );
        facePath.close();

        canvas.drawPath(facePath, skinPaint);

        // Eyes & Eyebrows
        featurePaint.setColor(0xFF2C2C2C);

        // Left Eye & Right Eye
        float eyeY = faceTop + 28f * density;
        canvas.drawCircle(cx - 15f * density, eyeY, 3.5f * density, featurePaint);
        canvas.drawCircle(cx + 15f * density, eyeY, 3.5f * density, featurePaint);

        // Eyebrows
        canvas.drawLine(cx - 23f * density, eyeY - 8f * density, cx - 8f * density, eyeY - 7f * density, browPaint);
        canvas.drawLine(cx + 8f * density, eyeY - 7f * density, cx + 23f * density, eyeY - 8f * density, browPaint);

        // Nose line
        canvas.drawLine(cx, eyeY + 2f * density, cx - 2f * density, eyeY + 18f * density, browPaint);
        canvas.drawLine(cx - 2f * density, eyeY + 18f * density, cx + 2f * density, eyeY + 18f * density, browPaint);

        // Lips
        lipPaint.setColor(0xFFC86D74);
        RectF mouthRect = new RectF(cx - 10f * density, eyeY + 26f * density, cx + 10f * density, eyeY + 34f * density);
        canvas.drawOval(mouthRect, lipPaint);

        // 3. Green Dotted/Dashed Liveness Scan Oval
        float ovalW = studioW * 0.82f;
        float ovalH = studioH * 0.78f;
        ovalRect.set(cx - ovalW / 2f, cy - ovalH / 2f - 10f * density, cx + ovalW / 2f, cy + ovalH / 2f - 10f * density);

        canvas.drawOval(ovalRect, ovalPaint);
    }
}
