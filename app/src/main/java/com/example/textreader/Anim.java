package com.example.textreader;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import java.util.List;

/**
 * Dense but lite native animations (BlurFade entrances, press scale, pops),
 * adapted from flutterfx/flutterfx_widgets ideas. Transform/opacity only;
 * blur is a short RenderEffect on API 31+ with a plain fade fallback.
 * Everything respects the system animator duration scale (reduce motion).
 */
final class Anim {

    private Anim() {}

    static boolean reducedMotion(Context context) {
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale == 0f;
        } catch (Exception e) {
            return false;
        }
    }

    /** BlurFade: fade + rise, with a brief blur where the API allows it. */
    static void blurFadeIn(View view, long delayMs) {
        blurFadeIn(view, delayMs, true);
    }

    static void blurFadeIn(View view, long delayMs, boolean useBlur) {
        if (view == null) return;
        if (reducedMotion(view.getContext())) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            return;
        }
        view.setAlpha(0f);
        view.setTranslationY(36f);
        if (useBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                view.setRenderEffect(RenderEffect.createBlurEffect(
                        14f, 14f, Shader.TileMode.CLAMP));
                ValueAnimator blur = ValueAnimator.ofFloat(14f, 0f);
                blur.setDuration(420);
                blur.setStartDelay(delayMs);
                blur.addUpdateListener(a -> {
                    float r = (float) a.getAnimatedValue();
                    if (r <= 0.1f) {
                        view.setRenderEffect(null);
                    } else {
                        view.setRenderEffect(RenderEffect.createBlurEffect(
                                r, r, Shader.TileMode.CLAMP));
                    }
                });
                blur.start();
            } catch (Exception ignored) {
                view.setRenderEffect(null);
            }
        }
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(420)
                .setStartDelay(delayMs)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .withEndAction(() -> {
                    view.setAlpha(1f);
                    view.setTranslationY(0f);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        view.setRenderEffect(null);
                    }
                })
                .start();
    }

    static void stagger(List<? extends View> views, long baseDelayMs, long stepMs) {
        stagger(views, baseDelayMs, stepMs, true);
    }

    static void stagger(List<? extends View> views, long baseDelayMs, long stepMs,
                        boolean useBlur) {
        for (int i = 0; i < views.size(); i++) {
            blurFadeIn(views.get(i), baseDelayMs + i * stepMs, useBlur);
        }
    }

    /** Press feedback: quick scale down, spring back. Never consumes the click. */
    static void pressScale(View view) {
        if (view == null) return;
        view.setOnTouchListener((v, event) -> {
            if (reducedMotion(v.getContext())) return false;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(220)
                            .setInterpolator(new OvershootInterpolator(2.2f)).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    static void pop(View view) {
        if (view == null || reducedMotion(view.getContext())) return;
        view.setScaleX(1.18f);
        view.setScaleY(1.18f);
        view.animate().scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(new OvershootInterpolator(2.5f)).start();
    }

    static void slideInFromBottom(View view) {
        if (view == null) return;
        if (reducedMotion(view.getContext())) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            return;
        }
        view.setAlpha(0f);
        view.setTranslationY(48f);
        view.animate().alpha(1f).translationY(0f).setDuration(380)
                .setInterpolator(new OvershootInterpolator(1.1f)).start();
    }

    static ObjectAnimator pulse(View view, float from, float to, long durationMs) {
        ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.SCALE_X, from, to);
        animator.setDuration(durationMs);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.addUpdateListener(a -> {
            float value = (float) a.getAnimatedValue();
            view.setScaleY(value);
        });
        return animator;
    }
}
