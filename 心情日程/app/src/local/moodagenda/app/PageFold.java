package local.moodagenda.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.animation.PathInterpolator;

/** A single progress value drives both the finger-tracked reveal and its settling animation. */
final class PageFold {
    private static final long FULL_DURATION_MS = 420;
    private static final long MIN_RELEASE_MS = 210;
    private static final long MIN_ROLLBACK_MS = 145;
    private static final float MIN_TRAVEL = 0.14f;
    private static final float DRAG_RESISTANCE_START = 0.56f;
    private final View outgoing;
    private final View incoming;
    private final View incomingContent;
    private final Drawable pageBackground;
    private final Drawable contentBackground;
    private final ColorDrawable glass;
    private final int width;
    private final int direction;
    private final float density;
    private final FrostedBackdrop backdrop;
    private ValueAnimator animator;
    private float dragProgress;

    PageFold(View outgoing, View incoming, View incomingContent, int width, boolean returnsToCalendar) {
        this.outgoing = outgoing;
        this.incoming = incoming;
        this.incomingContent = incomingContent;
        this.width = width;
        direction = returnsToCalendar ? -1 : 1;
        density = incoming.getResources().getDisplayMetrics().density;
        pageBackground = incoming.getBackground();
        contentBackground = incomingContent.getBackground();
        glass = new ColorDrawable(JournalStyle.PAPER);
        glass.setAlpha(0);
        incoming.setBackground(glass);
        incomingContent.setBackground(null);
        incoming.setCameraDistance(7600 * density);
        incoming.setPivotX(returnsToCalendar ? width : 0);
        backdrop = Build.VERSION.SDK_INT >= 31 && outgoing.isHardwareAccelerated()
                ? new FrostedBackdrop(outgoing, density) : null;
        update(0);
    }

    void drag(float distance) {
        float progress = unit(distance / (width * 0.83f));
        // Ease the last part of the drag so the glass still has room to settle on release.
        float resisted = Math.max(0, progress - DRAG_RESISTANCE_START);
        update(progress - resisted * resisted / (2 * (1 - DRAG_RESISTANCE_START)));
    }

    boolean shouldComplete() { return dragProgress >= MIN_TRAVEL; }

    void finish(boolean complete, Runnable onFinished) {
        cancel();
        float target = complete ? 1f : 0f;
        if (Math.abs(dragProgress - target) < 0.005f) {
            update(target);
            onFinished.run();
            return;
        }
        animator = ValueAnimator.ofFloat(dragProgress, target);
        long duration = Math.round(FULL_DURATION_MS * Math.abs(target - dragProgress));
        boolean released = complete && dragProgress > 0;
        animator.setDuration(Math.max(released ? MIN_RELEASE_MS : MIN_ROLLBACK_MS, duration));
        animator.setInterpolator(released
                ? new PathInterpolator(0.26f, 0.20f, 0.30f, 1f)
                : new PathInterpolator(0.24f, 0.55f, 0.28f, 1f));
        animator.addUpdateListener(frame -> update((float) frame.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                animator = null;
                onFinished.run();
            }
        });
        animator.start();
    }

    void cancel() {
        if (animator == null) return;
        animator.removeAllListeners();
        animator.removeAllUpdateListeners();
        animator.cancel();
        animator = null;
    }

    void reset() {
        cancel();
        if (backdrop != null) backdrop.apply(0);
        reset(outgoing);
        reset(incoming);
        incoming.setBackground(pageBackground);
        incomingContent.setBackground(contentBackground);
        incomingContent.setAlpha(1f);
    }

    private void update(float progress) {
        dragProgress = progress;
        // Soften the anchored backdrop before revealing a separate surface and foreground.
        outgoing.setTranslationX(-direction * 10 * density * ramp(0.25f, 1f, progress));
        outgoing.setAlpha(1 - ramp(backdrop == null ? 0.12f : 0.36f, 1f, progress));
        if (backdrop != null) backdrop.apply(ramp(0.015f, 0.38f, progress));
        float remaining = 1 - ramp(0.12f, 1f, progress);
        incoming.setPivotY(incoming.getHeight() * 0.5f);
        incoming.setTranslationX(direction * Math.min(width * 0.23f, 68 * density) * remaining);
        incoming.setRotationY(-direction * 4f * remaining);
        float glassOpacity = 0.70f * ramp(0.11f, 0.54f, progress) + 0.30f * ramp(0.69f, 1f, progress);
        glass.setAlpha(Math.round(255 * glassOpacity));
        incomingContent.setAlpha(ramp(0.25f, 0.69f, progress));
    }

    private static float unit(float progress) { return Math.min(1, Math.max(0, progress)); }

    private static float ramp(float start, float end, float progress) {
        float t = unit((progress - start) / (end - start));
        return t * t * (3 - 2 * t);
    }

    @android.annotation.TargetApi(31)
    private static final class FrostedBackdrop {
        private final View view;
        private final RenderEffect[] levels = new RenderEffect[7];
        private int current;

        FrostedBackdrop(View view, float density) {
            this.view = view;
            for (int level = 1; level < levels.length; level++) {
                float radius = 2.5f * level * density;
                levels[level] = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
            }
        }

        void apply(float strength) {
            int requested = Math.round(strength * (levels.length - 1));
            if (requested == current) return;
            current = requested;
            view.setRenderEffect(levels[current]);
        }
    }

    private static void reset(View page) {
        page.setAlpha(1);
        page.setTranslationX(0);
        page.setScaleX(1);
        page.setScaleY(1);
        page.setRotationY(0);
    }
}
