package com.example.textreader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Small custom-drawn animation pieces, adapted natively from the ideas in
 * junaidjamel/threads_logo_animation (logo line-draw) and
 * flutterfx/flutterfx_widgets (Border Beam, Shimmer). No libraries.
 * Beam/shimmer are overlay views with their own hardware layers, so a
 * per-frame redraw never repaints the card content underneath them.
 */
final class AnimViews {

    private AnimViews() {}

    private static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    /** Speech bubble outline draws itself, then wave bars draw in sequence. */
    static final class LogoDrawView extends View {
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path segment = new Path();
        private final Path tail = new Path();
        private PathMeasure bubbleMeasure;
        private float bubbleLength;
        private float cachedLogoSize = -1f;
        private float progress = 0f;

        LogoDrawView(Context context, int color) {
            super(context);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(context, 5));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);
            barPaint.setStyle(Paint.Style.STROKE);
            barPaint.setStrokeWidth(dp(context, 9));
            barPaint.setStrokeCap(Paint.Cap.ROUND);
            barPaint.setColor(color);
        }

        void setProgress(float p) {
            progress = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float size = Math.min(w, h) * 0.78f;
            float left = (w - size) / 2f;
            float top = (h - size) / 2f - dp(getContext(), 8);
            float radius = size * 0.28f;

            // Geometry is cached per size: no Path/PathMeasure allocation
            // per frame, the drawn line is identical.
            if (bubbleMeasure == null || cachedLogoSize != size) {
                cachedLogoSize = size;
                Path bubble = new Path();
                bubble.addRoundRect(new RectF(left, top, left + size, top + size * 0.82f),
                        radius, radius, Path.Direction.CW);
                bubbleMeasure = new PathMeasure(bubble, false);
                bubbleLength = bubbleMeasure.getLength();
            }
            float bubbleProgress = Math.min(1f, progress / 0.55f);
            segment.reset();
            bubbleMeasure.getSegment(0, bubbleLength * bubbleProgress, segment, true);
            canvas.drawPath(segment, stroke);

            // Tail as its own segment (PathMeasure only walks one contour).
            float tailProgress = Math.max(0f, Math.min(1f, (progress - 0.38f) / 0.17f));
            if (tailProgress > 0f) {
                float tailX = left + size * 0.24f;
                float tailY = top + size * 0.82f;
                float tipX = tailX - size * 0.04f;
                float tipY = tailY + size * 0.16f;
                float endX = tailX + size * 0.20f;
                tail.reset();
                tail.moveTo(tailX, tailY - 2);
                if (tailProgress <= 0.5f) {
                    float t = tailProgress * 2f;
                    tail.lineTo(tailX + (tipX - tailX) * t, tailY - 2 + (tipY - tailY + 2) * t);
                } else {
                    float t = (tailProgress - 0.5f) * 2f;
                    tail.lineTo(tipX, tipY);
                    tail.lineTo(tipX + (endX - tipX) * t, tipY + (tailY - 2 - tipY) * t);
                }
                canvas.drawPath(tail, stroke);
            }

            float[] heights = {0.20f, 0.34f, 0.44f, 0.28f};
            float centerY = top + size * 0.41f;
            float spacing = size * 0.17f;
            float startX = left + size / 2f - spacing * 1.5f;
            for (int i = 0; i < heights.length; i++) {
                float barStart = 0.45f + i * 0.12f;
                float barProgress = Math.max(0f, Math.min(1f, (progress - barStart) / 0.18f));
                if (barProgress <= 0f) continue;
                float half = size * heights[i] / 2f * barProgress;
                float x = startX + i * spacing;
                canvas.drawLine(x, centerY - half, x, centerY + half, barPaint);
            }
        }
    }

    /**
     * Light segment travelling around the hero card border.
     *
     * This used to be the hero card's foreground drawable: every frame's
     * invalidateSelf() invalidated the whole card, so the background,
     * texts and vector graphic were redrawn 60x/s (measured on device:
     * ~20% of frames missed their deadline, all slow draw commands).
     * As a separate overlay view with its own hardware layer, a frame
     * only redraws the beam strokes, and only inside the dirty rect
     * covering the old + new segment position. Visuals unchanged.
     */
    static final class BorderBeamView extends View {
        private static final int[] ALPHAS = {36, 80, 190};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path segment = new Path();
        private final RectF segmentBounds = new RectF();
        private final Rect dirty = new Rect();
        private final float[] strokeWidthsPx = new float[3];
        private final float insetPx;
        private final float radiusPx;
        private PathMeasure measure;
        private float pathLength;
        private float phase = 0f;
        private boolean hasPrevBounds = false;

        BorderBeamView(Context context, int color) {
            super(context);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(color);
            strokeWidthsPx[0] = dp(context, 5f);
            strokeWidthsPx[1] = dp(context, 3f);
            strokeWidthsPx[2] = dp(context, 1.8f);
            insetPx = dp(context, 1.5f);
            radiusPx = dp(context, 24);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) { measure = null; return; }
            RectF rect = new RectF(insetPx, insetPx, w - insetPx, h - insetPx);
            Path path = new Path();
            path.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW);
            measure = new PathMeasure(path, true);
            pathLength = measure.getLength();
            hasPrevBounds = false;
            rebuildSegment();
        }

        void setPhase(float p) {
            phase = p;
            if (measure == null) return;
            Rect prev = hasPrevBounds ? new Rect(dirty) : null;
            rebuildSegment();
            if (prev != null) dirty.union(prev);
            invalidate(dirty);
        }

        private void rebuildSegment() {
            float beam = pathLength * 0.16f;
            float start = (phase % 1f) * pathLength;
            segment.reset();
            if (start + beam <= pathLength) {
                measure.getSegment(start, start + beam, segment, true);
            } else {
                measure.getSegment(start, pathLength, segment, true);
                measure.getSegment(0, (start + beam) % pathLength, segment, true);
            }
            segment.computeBounds(segmentBounds, true);
            float pad = strokeWidthsPx[0] / 2f + 2f;
            dirty.set(
                    (int) Math.floor(segmentBounds.left - pad),
                    (int) Math.floor(segmentBounds.top - pad),
                    (int) Math.ceil(segmentBounds.right + pad),
                    (int) Math.ceil(segmentBounds.bottom + pad));
            hasPrevBounds = true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (measure == null) return;
            for (int pass = 0; pass < ALPHAS.length; pass++) {
                paint.setAlpha(ALPHAS[pass]);
                paint.setStrokeWidth(strokeWidthsPx[pass]);
                canvas.drawPath(segment, paint);
            }
        }
    }

    /**
     * Moving highlight band over the text card while loading. Overlay
     * view with its own hardware layer (same reasoning as the beam);
     * the gradient shader is built once per size and translated with a
     * matrix instead of allocating a new shader every frame.
     */
    static final class ShimmerView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final Matrix shaderMatrix = new Matrix();
        private final float radiusPx;
        private LinearGradient gradient;
        private float bandPx;
        private float phase = 0f;

        ShimmerView(Context context) {
            super(context);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            radiusPx = dp(context, 24);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) { gradient = null; return; }
            bandPx = w * 0.45f;
            gradient = new LinearGradient(0, 0, bandPx, h,
                    new int[]{0x00FFFFFF, 0x59FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            clip.reset();
            clip.addRoundRect(new RectF(0, 0, w, h), radiusPx, radiusPx,
                    Path.Direction.CW);
        }

        void setPhase(float p) {
            phase = p;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (gradient == null) return;
            float w = getWidth();
            float x = -bandPx + (w + bandPx) * (phase % 1f);
            shaderMatrix.setTranslate(x, 0);
            gradient.setLocalMatrix(shaderMatrix);
            paint.setShader(gradient);
            canvas.drawPath(clip, paint);
        }
    }
}
