package local.moodagenda.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

final class MoodMotion {
    static final class Snapshot {
        final Rect position;
        final Bitmap bitmap;

        Snapshot(Rect position, Bitmap bitmap) {
            this.position = position;
            this.bitmap = bitmap;
        }
    }

    static Snapshot capture(View view) {
        if (!ValueAnimator.areAnimatorsEnabled() || view == null || view.getWidth() == 0 || view.getHeight() == 0
                || !isVisible(view)) return null;
        Bitmap image = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(image));
        return new Snapshot(position(view), image);
    }

    static void move(Snapshot from, ViewGroup overlayHost, View target) {
        if (target == null || !ValueAnimator.areAnimatorsEnabled() || !isVisible(target)) return;
        if (from == null) {
            target.setAlpha(0.45f);
            target.animate().alpha(1f).setDuration(160).start();
            return;
        }
        Rect host = position(overlayHost);
        Rect start = new Rect(from.position);
        Rect end = position(target);
        start.offset(-host.left, -host.top);
        end.offset(-host.left, -host.top);
        BitmapDrawable artwork = new BitmapDrawable(target.getResources(), from.bitmap);
        artwork.setFilterBitmap(true);
        artwork.setBounds(start);
        overlayHost.getOverlay().add(artwork);
        target.setAlpha(0);
        ValueAnimator flight = ValueAnimator.ofFloat(0, 1);
        flight.setDuration(300);
        flight.setInterpolator(new DecelerateInterpolator(1.55f));
        flight.addUpdateListener(frame -> {
            float p = (float) frame.getAnimatedValue();
            artwork.setBounds(blend(start.left, end.left, p), blend(start.top, end.top, p),
                    blend(start.right, end.right, p), blend(start.bottom, end.bottom, p));
            float reveal = Math.max(0, (p - 0.68f) / 0.32f);
            artwork.setAlpha(Math.round(255 * (1 - reveal)));
            target.setAlpha(reveal);
        });
        flight.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                overlayHost.getOverlay().remove(artwork);
                target.setAlpha(1);
            }
        });
        flight.start();
    }

    private static int blend(int from, int to, float p) { return Math.round(from + (to - from) * p); }

    static boolean isVisible(View view) {
        if (view == null) return false;
        Rect clip = new Rect();
        return view.getGlobalVisibleRect(clip) && clip.height() >= view.getHeight() * 0.8f;
    }

    private static Rect position(View view) {
        int[] xy = new int[2];
        view.getLocationOnScreen(xy);
        return new Rect(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
    }
}
