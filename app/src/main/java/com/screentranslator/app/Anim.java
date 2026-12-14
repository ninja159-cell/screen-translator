package com.screentranslator.app;

import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/** Shared motion curves, so every screen moves the same calm way. */
final class Anim {
    private Anim() { }

    /** Things that appear: quick start, soft landing. */
    static final Interpolator ENTER = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    /** Things that move from one place to another. */
    static final Interpolator MOVE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
    /** Things that leave: gentle start, quick finish. */
    static final Interpolator EXIT = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    static final int SHORT = 150, MEDIUM = 240, LONG = 320;

    /** Fades a view in with a small rise; runs on the GPU layer. */
    static void fadeUp(View v, float fromDy, int ms) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(fromDy);
        v.animate().alpha(1f).translationY(0f).setDuration(ms).setInterpolator(ENTER).withLayer().start();
    }
}
