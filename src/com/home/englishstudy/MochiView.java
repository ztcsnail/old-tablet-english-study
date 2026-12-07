package com.home.englishstudy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Ultra-lightweight Mochi companion view.
 * Uses a single deduplicated Handler loop: ~0% CPU when idle (blinks every ~4s),
 * gentle 10fps animation only while listening/thinking/speaking.
 */
public class MochiView extends View {
    public enum State {
        IDLE, LISTENING, THINKING, SPEAKING, HAPPY
    }

    private State state = State.IDLE;
    private float amplitude = 0f;
    private boolean isBlinking = false;
    private boolean attached = false;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cheekPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final RectF leftArc = new RectF();
    private final RectF rightArc = new RectF();
    private final Path mouthPath = new Path();

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!attached || getWindowVisibility() != VISIBLE) return;
            if (state == State.IDLE || state == State.HAPPY) {
                if (!isBlinking) {
                    isBlinking = true;
                    invalidate();
                    postDelayed(this, 140);
                } else {
                    isBlinking = false;
                    invalidate();
                    postDelayed(this, 4200);
                }
            } else {
                isBlinking = false;
                invalidate();
                postDelayed(this, 100); // 10fps smooth & ultra low CPU
            }
        }
    };

    public MochiView(Context context) {
        super(context);
        bodyPaint.setStyle(Paint.Style.FILL);
        bodyPaint.setColor(Color.parseColor("#88C4A3"));

        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(Color.parseColor("#18000000"));

        facePaint.setColor(Color.parseColor("#25362E"));
        facePaint.setStyle(Paint.Style.FILL);
        facePaint.setStrokeCap(Paint.Cap.ROUND);
        facePaint.setStrokeWidth(6f);

        cheekPaint.setStyle(Paint.Style.FILL);
        cheekPaint.setColor(Color.parseColor("#44E88B8B"));

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(4f);
        ringPaint.setColor(Color.parseColor("#554F8A6E"));
    }

    public void setState(State newState) {
        if (this.state == newState) return;
        this.state = newState;
        this.isBlinking = false;
        reschedule();
        invalidate();
    }

    public void setAmplitude(float amp) {
        this.amplitude = Math.max(0f, Math.min(1f, amp));
    }

    private void reschedule() {
        removeCallbacks(tickRunnable);
        if (!attached || getWindowVisibility() != VISIBLE) return;
        if (state == State.IDLE || state == State.HAPPY) {
            postDelayed(tickRunnable, 4000);
        } else {
            postDelayed(tickRunnable, 100);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        reschedule();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        removeCallbacks(tickRunnable);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            reschedule();
        } else {
            removeCallbacks(tickRunnable);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = System.currentTimeMillis();
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float baseR = Math.min(w, h) * 0.34f;
        float cy = h * 0.52f;

        float scaleX = 1f;
        float scaleY = 1f;
        float swayX = 0f;

        if (state == State.LISTENING) {
            float pulse = 0.04f + amplitude * 0.11f;
            scaleX += pulse;
            scaleY += pulse * 0.6f;
            bodyPaint.setColor(Color.parseColor("#7BC9A6"));
            float ringR = baseR * (1.16f + amplitude * 0.32f);
            ringPaint.setAlpha((int) (85 + amplitude * 120));
            canvas.drawCircle(cx, cy, ringR, ringPaint);
        } else if (state == State.THINKING) {
            swayX = (float) Math.sin(now / 360.0) * (baseR * 0.06f);
            bodyPaint.setColor(Color.parseColor("#93C5B7"));
        } else if (state == State.SPEAKING) {
            float bounce = (float) Math.abs(Math.sin(now / 180.0)) * 0.05f;
            scaleY += bounce;
            scaleX -= bounce * 0.4f;
            bodyPaint.setColor(Color.parseColor("#78BE98"));
        } else {
            bodyPaint.setColor(Color.parseColor("#88C4A3"));
        }

        // Ground shadow
        oval.set(cx - baseR * 0.85f, cy + baseR * 0.88f, cx + baseR * 0.85f, cy + baseR * 1.12f);
        canvas.drawOval(oval, shadowPaint);

        // Soft body
        float rx = baseR * 1.08f * scaleX;
        float ry = baseR * 0.96f * scaleY;
        float bx = cx + swayX;
        float by = cy + (baseR - ry) * 0.45f;
        oval.set(bx - rx, by - ry, bx + rx, by + ry);
        canvas.drawOval(oval, bodyPaint);

        // Face
        float eyeOffsetX = rx * 0.30f;
        float eyeY = by - ry * 0.08f;
        float eyeR = Math.max(5f, baseR * 0.095f);

        float cheekR = baseR * 0.13f;
        canvas.drawCircle(bx - eyeOffsetX * 1.35f, eyeY + eyeR * 2.0f, cheekR, cheekPaint);
        canvas.drawCircle(bx + eyeOffsetX * 1.35f, eyeY + eyeR * 2.0f, cheekR, cheekPaint);

        if (isBlinking || state == State.HAPPY) {
            facePaint.setStyle(Paint.Style.STROKE);
            facePaint.setStrokeWidth(Math.max(4f, baseR * 0.065f));
            leftArc.set(bx - eyeOffsetX - eyeR, eyeY - eyeR * 0.5f, bx - eyeOffsetX + eyeR, eyeY + eyeR);
            rightArc.set(bx + eyeOffsetX - eyeR, eyeY - eyeR * 0.5f, bx + eyeOffsetX + eyeR, eyeY + eyeR);
            canvas.drawArc(leftArc, 190, 160, false, facePaint);
            canvas.drawArc(rightArc, 190, 160, false, facePaint);
        } else {
            facePaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(bx - eyeOffsetX, eyeY, eyeR, facePaint);
            canvas.drawCircle(bx + eyeOffsetX, eyeY, eyeR, facePaint);
        }

        float mouthY = eyeY + baseR * 0.24f;
        facePaint.setStyle(Paint.Style.STROKE);
        facePaint.setStrokeWidth(Math.max(4f, baseR * 0.06f));
        if (state == State.SPEAKING) {
            float openH = baseR * (0.07f + (float) Math.abs(Math.sin(now / 150.0)) * 0.10f);
            facePaint.setStyle(Paint.Style.FILL);
            oval.set(bx - baseR * 0.12f, mouthY - openH * 0.4f, bx + baseR * 0.12f, mouthY + openH);
            canvas.drawOval(oval, facePaint);
        } else if (state == State.THINKING) {
            canvas.drawLine(bx - baseR * 0.11f, mouthY, bx + baseR * 0.11f, mouthY, facePaint);
        } else if (state == State.LISTENING) {
            oval.set(bx - baseR * 0.08f, mouthY - baseR * 0.07f, bx + baseR * 0.08f, mouthY + baseR * 0.09f);
            canvas.drawOval(oval, facePaint);
        } else {
            mouthPath.reset();
            mouthPath.moveTo(bx - baseR * 0.13f, mouthY - baseR * 0.02f);
            mouthPath.quadTo(bx, mouthY + baseR * 0.11f, bx + baseR * 0.13f, mouthY - baseR * 0.02f);
            canvas.drawPath(mouthPath, facePaint);
        }
    }
}
