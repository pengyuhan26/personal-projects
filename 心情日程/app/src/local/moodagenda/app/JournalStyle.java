package local.moodagenda.app;

import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.Button;

final class JournalStyle {
    static final int PAPER = 0xfff7f7ef, INK = 0xff243e34, GREEN = 0xff285c49;
    static final int MINT = 0xffe3efe2, WHITE = 0xfffffff9, LINE = 0xffd5e2d5, MUTED = 0xff546c5e;
    static int dp(Context c, float n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable surface(Context c, int color, int radius, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(c, radius));
        if (border != 0) shape.setStroke(dp(c, 1), border);
        return shape;
    }

    static void button(Button b, boolean primary) {
        Context c = b.getContext();
        b.setBackgroundTintList(null);
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x254e8662),
                surface(c, primary ? GREEN : WHITE, primary ? 22 : 16, primary ? 0 : LINE), null));
        b.setTextColor(primary ? WHITE : GREEN);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextSize(primary ? 22 : 14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(c, primary ? 66 : 46));
        b.setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6));
    }

    static void pressFeedback(Button button) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                ObjectAnimator.ofFloat(button, View.SCALE_X, 0.97f).setDuration(85));
        states.addState(new int[0], ObjectAnimator.ofFloat(button, View.SCALE_X, 1f).setDuration(155));
        button.setStateListAnimator(states);
        button.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    view.animate().scaleY(0.97f).translationY(dp(view.getContext(), 2)).setDuration(85).start();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    view.animate().scaleY(1).translationY(0).setDuration(155).start();
                    break;
                default: break;
            }
            return false;
        });
    }

    static int tint(int color, int paper, float amount) {
        return android.graphics.Color.rgb(
                (int)(android.graphics.Color.red(color)*amount + android.graphics.Color.red(paper)*(1-amount)),
                (int)(android.graphics.Color.green(color)*amount + android.graphics.Color.green(paper)*(1-amount)),
                (int)(android.graphics.Color.blue(color)*amount + android.graphics.Color.blue(paper)*(1-amount)));
    }

    /** Small landscape illustration for the calendar and agenda covers. */
    static class Landscape extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path hill = new Path();
        final MoodFace face;
        final int rear, front;
        Landscape(Context c, MoodFace.Kind kind) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            face = kind == null ? null : new MoodFace(c, kind);
            rear = face == null ? 0xffb3ceb2 : tint(kind.color, 0xffbad3bc, .50f);
            front = face == null ? 0xff80a58c : tint(kind.color, 0xff689380, .37f);
        }
        @Override protected void onDraw(Canvas c) {
            float s = getHeight() / 112f;
            c.save();
            c.translate(getWidth() - 164 * s, 0);
            c.scale(s, s);
            if (face == null) {
                paint.setColor(0xfff3c778);
                c.drawCircle(107, 37, 23, paint);
                paint.setColor(0xff6f6245);
                c.drawCircle(101, 36, 1.6f, paint);
                c.drawCircle(114, 36, 1.6f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.8f);
                c.drawArc(104, 38, 112, 43, 10, 160, false, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                c.save();
                c.translate(76, 5);
                face.layout(0, 0, 62, 62);
                face.draw(c);
                c.restore();
            }
            hill.rewind();
            hill.moveTo(0,112); hill.cubicTo(49,96,104,45,164,66);
            hill.lineTo(164,112); hill.close();
            paint.setColor(rear); c.drawPath(hill,paint);
            hill.rewind();
            hill.moveTo(22,112); hill.cubicTo(90,75,113,111,164,79);
            hill.lineTo(164,112); hill.close();
            paint.setColor(front); c.drawPath(hill,paint);
            c.restore();
        }
    }
}
