package com.example.verifyid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;

public class IdentityIllustrationView extends View {

    private Paint glowPaint;
    private Paint arcPaint;
    private Paint shieldPaint;
    private Paint shieldBevelPaint;
    private Paint shieldInnerPaint;
    private Paint cardBgPaint;
    private Paint cardBorderPaint;
    private Paint photoBoxPaint;
    private Paint photoBoxBorderPaint;
    private Paint avatarPaint;
    private Paint linePaint;
    private Paint dotPatternPaint;
    private Paint emblemOuterPaint;
    private Paint emblemInnerPaint;
    private Paint chipPaint;

    private final Path shieldPath = new Path();
    private final Path shieldInnerPath = new Path();
    private final Path avatarShoulderPath = new Path();

    private final RectF cardRect = new RectF();
    private final RectF photoRect = new RectF();
    private final RectF chipRect = new RectF();

    public IdentityIllustrationView(Context context) {
        super(context);
        init();
    }

    public IdentityIllustrationView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public IdentityIllustrationView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        arcPaint.setStyle(Paint.Style.STROKE);

        shieldPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        shieldPaint.setStyle(Paint.Style.FILL);

        shieldBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        shieldBevelPaint.setStyle(Paint.Style.STROKE);

        shieldInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        shieldInnerPaint.setStyle(Paint.Style.FILL);

        cardBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardBgPaint.setStyle(Paint.Style.FILL);

        cardBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardBorderPaint.setStyle(Paint.Style.STROKE);

        photoBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        photoBoxPaint.setStyle(Paint.Style.FILL);

        photoBoxBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        photoBoxBorderPaint.setStyle(Paint.Style.STROKE);

        avatarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        avatarPaint.setStyle(Paint.Style.FILL);

        linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setStyle(Paint.Style.FILL);

        dotPatternPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotPatternPaint.setStyle(Paint.Style.FILL);

        emblemOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        emblemOuterPaint.setStyle(Paint.Style.STROKE);

        emblemInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        emblemInnerPaint.setStyle(Paint.Style.STROKE);

        chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        chipPaint.setStyle(Paint.Style.FILL);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;

        float cx = w / 2f;
        float cy = h / 2f;
        float density = getResources().getDisplayMetrics().density;

        float glowRadius = 110f * density;
        glowPaint.setShader(new RadialGradient(
                cx, cy + 90f * density, glowRadius,
                new int[]{0x4D2563EB, 0x1A38BDF8, 0x00000000},
                new float[]{0.0f, 0.5f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        float shieldW = 190f * density;
        float shieldH = 220f * density;
        float sTop = cy - shieldH / 2f - 10f * density;
        float sBottom = sTop + shieldH;

        shieldPaint.setShader(new LinearGradient(
                cx, sTop, cx, sBottom,
                new int[]{0xFF3B82F6, 0xFF1D4ED8, 0xFF1E3A8A, 0xFF0F172A},
                new float[]{0.0f, 0.35f, 0.75f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        shieldBevelPaint.setShader(new LinearGradient(
                cx, sTop, cx, sBottom,
                new int[]{0xFF93C5FD, 0xFF3B82F6, 0xFF1E40AF},
                new float[]{0.0f, 0.4f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        float inset = 12f * density;
        shieldInnerPaint.setShader(new LinearGradient(
                cx, sTop + inset, cx, sBottom - inset,
                new int[]{0xFF1E40AF, 0xFF1E3A8A, 0xFF0F2350},
                new float[]{0.0f, 0.5f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        float cardW = 210f * density;
        float cardH = 125f * density;
        float cardLeft = cx - cardW / 2f;
        float cardTop = cy - cardH / 2f + 5f * density;

        cardBgPaint.setShader(new LinearGradient(
                cardLeft, cardTop, cardLeft + cardW, cardTop + cardH,
                new int[]{0xF2F0F7FF, 0xE6E2EEFF, 0xD9D2E4FC},
                new float[]{0.0f, 0.5f, 1.0f},
                Shader.TileMode.CLAMP
        ));

        cardBorderPaint.setShader(new LinearGradient(
                cardLeft, cardTop, cardLeft + cardW, cardTop + cardH,
                new int[]{0xFFFFFFFF, 0x99FFFFFF, 0x663B82F6},
                new float[]{0.0f, 0.6f, 1.0f},
                Shader.TileMode.CLAMP
        ));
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

        // 1. Bottom Glow Shadow
        float glowRadius = 110f * density;
        canvas.drawCircle(cx, cy + 90f * density, glowRadius, glowPaint);

        // 2. Glowing Concentric Arcs behind Shield
        arcPaint.setStrokeWidth(2.5f * density);

        // Arc 1 - Inner cyan arc
        RectF arcRect1 = new RectF(cx - 105f * density, cy - 105f * density, cx + 105f * density, cy + 105f * density);
        arcPaint.setColor(0xCC00D5FF);
        canvas.drawArc(arcRect1, 190, 160, false, arcPaint);

        // Arc 2 - Outer blue arc
        RectF arcRect2 = new RectF(cx - 120f * density, cy - 120f * density, cx + 120f * density, cy + 120f * density);
        arcPaint.setColor(0xB32563EB);
        canvas.drawArc(arcRect2, 15, 150, false, arcPaint);

        // Arc 3 - Left glowing accent
        RectF arcRect3 = new RectF(cx - 110f * density, cy - 80f * density, cx + 110f * density, cy + 80f * density);
        arcPaint.setStrokeWidth(1.8f * density);
        arcPaint.setColor(0x8038BDF8);
        canvas.drawArc(arcRect3, 140, 70, false, arcPaint);

        // 3. Metallic 3D Blue Shield
        float shieldW = 190f * density;
        float shieldH = 220f * density;
        float sLeft = cx - shieldW / 2f;
        float sRight = cx + shieldW / 2f;
        float sTop = cy - shieldH / 2f - 10f * density;
        float sBottom = sTop + shieldH;

        shieldPath.reset();
        shieldPath.moveTo(cx, sTop + 14f * density);
        shieldPath.cubicTo(
                cx - shieldW * 0.28f, sTop - 2f * density,
                sLeft, sTop + 18f * density,
                sLeft, sTop + shieldH * 0.42f
        );
        shieldPath.cubicTo(
                sLeft, sTop + shieldH * 0.72f,
                cx - shieldW * 0.15f, sBottom - 6f * density,
                cx, sBottom
        );
        shieldPath.cubicTo(
                cx + shieldW * 0.15f, sBottom - 6f * density,
                sRight, sTop + shieldH * 0.72f,
                sRight, sTop + shieldH * 0.42f
        );
        shieldPath.cubicTo(
                sRight, sTop + 18f * density,
                cx + shieldW * 0.28f, sTop - 2f * density,
                cx, sTop + 14f * density
        );
        shieldPath.close();

        canvas.drawPath(shieldPath, shieldPaint);

        // Shield Bevel Highlight Outline
        shieldBevelPaint.setStrokeWidth(3f * density);
        canvas.drawPath(shieldPath, shieldBevelPaint);

        // Inner Shield Layer
        float inset = 12f * density;
        shieldInnerPath.reset();
        shieldInnerPath.moveTo(cx, sTop + 14f * density + inset * 0.8f);
        shieldInnerPath.cubicTo(
                cx - (shieldW - inset * 2) * 0.28f, sTop + inset,
                sLeft + inset, sTop + 18f * density + inset,
                sLeft + inset, sTop + shieldH * 0.42f
        );
        shieldInnerPath.cubicTo(
                sLeft + inset, sTop + shieldH * 0.70f,
                cx - (shieldW - inset * 2) * 0.15f, sBottom - inset,
                cx, sBottom - inset * 1.2f
        );
        shieldInnerPath.cubicTo(
                cx + (shieldW - inset * 2) * 0.15f, sBottom - inset,
                sRight - inset, sTop + shieldH * 0.70f,
                sRight - inset, sTop + shieldH * 0.42f
        );
        shieldInnerPath.cubicTo(
                sRight - inset, sTop + 18f * density + inset,
                cx + (shieldW - inset * 2) * 0.28f, sTop + inset,
                cx, sTop + 14f * density + inset * 0.8f
        );
        shieldInnerPath.close();

        canvas.drawPath(shieldInnerPath, shieldInnerPaint);

        // 4. Glassmorphic ID Card
        float cardW = 210f * density;
        float cardH = 125f * density;
        float cardLeft = cx - cardW / 2f;
        float cardTop = cy - cardH / 2f + 5f * density;

        cardRect.set(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH);

        // Translucent Glass Fill & Border
        canvas.drawRoundRect(cardRect, 14f * density, 14f * density, cardBgPaint);

        cardBorderPaint.setStrokeWidth(1.8f * density);
        canvas.drawRoundRect(cardRect, 14f * density, 14f * density, cardBorderPaint);

        // Photo Frame (Left side of card)
        float photoW = 46f * density;
        float photoH = 58f * density;
        float photoLeft = cardLeft + 16f * density;
        float photoTop = cardTop + 18f * density;
        photoRect.set(photoLeft, photoTop, photoLeft + photoW, photoTop + photoH);

        photoBoxPaint.setColor(0x203B82F6);
        canvas.drawRoundRect(photoRect, 8f * density, 8f * density, photoBoxPaint);

        photoBoxBorderPaint.setStrokeWidth(density);
        photoBoxBorderPaint.setColor(0x6093C5FD);
        canvas.drawRoundRect(photoRect, 8f * density, 8f * density, photoBoxBorderPaint);

        // Silhouette User Icon inside photo frame
        float pCx = photoLeft + photoW / 2f;
        float pCy = photoTop + photoH / 2f;

        avatarPaint.setColor(0x805B81B8);

        // Head circle
        canvas.drawCircle(pCx, pCy - 8f * density, 10f * density, avatarPaint);

        // Shoulder curve
        avatarShoulderPath.reset();
        RectF shoulderBounds = new RectF(pCx - 16f * density, pCy + 4f * density, pCx + 16f * density, pCy + 26f * density);
        avatarShoulderPath.addArc(shoulderBounds, 180, 180);
        canvas.drawPath(avatarShoulderPath, avatarPaint);

        // Information Lines (Middle of card)
        float lineLeft = cardLeft + 72f * density;

        // Line 1 - Primary name bar
        linePaint.setColor(0x993B82F6);
        RectF line1 = new RectF(lineLeft, cardTop + 22f * density, lineLeft + 60f * density, cardTop + 28f * density);
        canvas.drawRoundRect(line1, 3f * density, 3f * density, linePaint);

        // Line 2 - Secondary detail bar
        linePaint.setColor(0x6664748B);
        RectF line2 = new RectF(lineLeft, cardTop + 34f * density, lineLeft + 80f * density, cardTop + 39f * density);
        canvas.drawRoundRect(line2, 2.5f * density, 2.5f * density, linePaint);

        // Line 3 - Tertiary detail bar
        RectF line3 = new RectF(lineLeft, cardTop + 45f * density, lineLeft + 50f * density, cardTop + 50f * density);
        canvas.drawRoundRect(line3, 2.5f * density, 2.5f * density, linePaint);

        // Micro Security Dot Grid Pattern (Under lines)
        dotPatternPaint.setColor(0x403B82F6);
        float dotStartTop = cardTop + 58f * density;
        float dotRadius = density;
        float dotGap = 5f * density;

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 12; col++) {
                canvas.drawCircle(lineLeft + col * dotGap, dotStartTop + row * dotGap, dotRadius, dotPatternPaint);
            }
        }

        // Circular Hologram Security Emblem (Right side of card)
        float emblemCx = cardLeft + cardW - 35f * density;
        float emblemCy = cardTop + 42f * density;

        emblemOuterPaint.setStrokeWidth(1.5f * density);
        emblemOuterPaint.setColor(0x8000D5FF);
        canvas.drawCircle(emblemCx, emblemCy, 16f * density, emblemOuterPaint);

        emblemInnerPaint.setStrokeWidth(density);
        emblemInnerPaint.setColor(0x6038BDF8);
        canvas.drawCircle(emblemCx, emblemCy, 10f * density, emblemInnerPaint);
        canvas.drawCircle(emblemCx, emblemCy, 5f * density, emblemInnerPaint);

        // Globe / Mesh lines on emblem
        canvas.drawLine(emblemCx - 16f * density, emblemCy, emblemCx + 16f * density, emblemCy, emblemInnerPaint);
        canvas.drawLine(emblemCx, emblemCy - 16f * density, emblemCx, emblemCy + 16f * density, emblemInnerPaint);

        // Microchip / Security Feature (Bottom Right)
        float chipW = 24f * density;
        float chipH = 18f * density;
        float chipLeft = cardLeft + cardW - 40f * density;
        float chipTop = cardTop + cardH - 30f * density;

        chipRect.set(chipLeft, chipTop, chipLeft + chipW, chipTop + chipH);
        chipPaint.setColor(0x403B82F6);
        canvas.drawRoundRect(chipRect, 4f * density, 4f * density, chipPaint);

        // Chip grid lines
        emblemInnerPaint.setColor(0x6060A5FA);
        canvas.drawLine(chipLeft + chipW / 2f, chipTop, chipLeft + chipW / 2f, chipTop + chipH, emblemInnerPaint);
        canvas.drawLine(chipLeft, chipTop + chipH / 2f, chipLeft + chipW, chipTop + chipH / 2f, emblemInnerPaint);
    }
}
