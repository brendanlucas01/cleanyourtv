package com.lionlev.tv.capacity;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** A speedometer: a half circle that fills to a percentage, a needle, and the figure underneath. */
final class DialView extends View {
    private static final int TRACK = 0xFF303136, INK = 0xFFF4EFE9, MUTED = 0xFFA5A7AD;
    private static final int CALM = 0xFF5DCAA5, WARM = 0xFFEF9F27, HOT = 0xFFE24B4A;
    private static final int WARM_FROM = 60, HOT_FROM = 85;
    private static final float ARC_DEGREES = 180f;
    private static final float MAX_RADIUS_DP = 52, STROKE_DP = 10, NEEDLE_DP = 3, HUB_DP = 5, TEXT_DP = 14;
    private static final float LABEL_GAP_DP = 22, TOP_DP = 6;
    private static final long SWEEP_MS = 700;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final String name;
    private final float density;
    private ValueAnimator sweep;
    private float shown;
    private int target = CpuLoad.UNKNOWN;

    DialView(Context context, String name) {
        super(context);
        this.name = name;
        density = context.getResources().getDisplayMetrics().density;
        setContentDescription(name);
    }

    /** Moves the needle to percent (0 to 100), or blanks the figure for CpuLoad.UNKNOWN. */
    void set(int percent) {
        if (percent == target) return;
        target = percent;
        if (sweep != null) sweep.cancel();
        float to = Math.max(0, Math.min(100, percent));
        setContentDescription(label());
        if (!ValueAnimator.areAnimatorsEnabled()) {
            shown = to;
            invalidate();
            return;
        }
        sweep = ValueAnimator.ofFloat(shown, to).setDuration(SWEEP_MS);
        sweep.addUpdateListener(animation -> {
            shown = (float) animation.getAnimatedValue();
            invalidate();
        });
        sweep.start();
    }

    private String label() {
        return name + " " + (target == CpuLoad.UNKNOWN ? "—" : target + "%");
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int height = Math.round((TOP_DP + MAX_RADIUS_DP + LABEL_GAP_DP + TEXT_DP / 2) * density);
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), height);
    }

    @Override protected void onDraw(Canvas canvas) {
        float radius = Math.min(MAX_RADIUS_DP * density, getWidth() / 2f - STROKE_DP * density);
        float x = getWidth() / 2f, y = TOP_DP * density + radius;
        arc.set(x - radius, y - radius, x + radius, y + radius);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(STROKE_DP * density);
        paint.setColor(TRACK);
        canvas.drawArc(arc, ARC_DEGREES, ARC_DEGREES, false, paint);
        if (target != CpuLoad.UNKNOWN) drawValue(canvas, x, y, radius);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(INK);
        canvas.drawCircle(x, y, HUB_DP * density, paint);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(TEXT_DP * density);
        paint.setColor(MUTED);
        canvas.drawText(label(), x, y + LABEL_GAP_DP * density, paint);
    }

    /** The filled part of the arc and the needle pointing at its end. */
    private void drawValue(Canvas canvas, float x, float y, float radius) {
        float degrees = ARC_DEGREES * shown / 100f;
        paint.setColor(target < WARM_FROM ? CALM : target < HOT_FROM ? WARM : HOT);
        canvas.drawArc(arc, ARC_DEGREES, degrees, false, paint);
        double angle = Math.toRadians(ARC_DEGREES + degrees);
        float length = radius - STROKE_DP * density;
        paint.setColor(INK);
        paint.setStrokeWidth(NEEDLE_DP * density);
        canvas.drawLine(x, y, x + (float) Math.cos(angle) * length, y + (float) Math.sin(angle) * length, paint);
    }
}
