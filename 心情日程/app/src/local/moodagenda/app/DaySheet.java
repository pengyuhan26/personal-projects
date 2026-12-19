package local.moodagenda.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import static local.moodagenda.app.JournalStyle.*;

/** The list scrolls independently of the date and the actions at the top. */
final class DaySheet extends Dialog {
    private final LinearLayout sheet;
    private final FrameLayout heading;
    private final ScrollView scroll;
    private final int slop;
    private float startX, startY;
    private boolean expanded, fromHeader;
    private int axis;
    private final java.util.function.IntConsumer changeDay;
    private final android.widget.Button toggle;
    private final Runnable refresh;

    DaySheet(Activity activity, java.util.function.IntConsumer changeDay, Runnable refresh) {
        super(activity, android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        this.changeDay = changeDay;
        this.refresh = refresh;
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        window.setDimAmount(.24f);
        window.setWindowAnimations(0);
        setCanceledOnTouchOutside(true);
        slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        sheet = new LinearLayout(activity) {
            @Override protected void onMeasure(int width, int height) {
                int space = MeasureSpec.getSize(height);
                int available = getResources().getDisplayMetrics().heightPixels;
                int limit = Math.round(available * (expanded || available < dp(getContext(), 500) ? .88f : .60f));
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(Math.min(space, limit),
                        expanded ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST));
            }
        };
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(activity, 15), 0, dp(activity, 15), dp(activity, 14));
        sheet.setBackground(surface(activity, PAPER, 25, 0));
        FrameLayout handle = new FrameLayout(activity);
        View grip = new View(activity);
        grip.setBackground(surface(activity, 0xffb7c9bb, 4, 0));
        handle.addView(grip, new FrameLayout.LayoutParams(dp(activity, 38), dp(activity, 4), Gravity.CENTER));
        toggle = new android.widget.Button(activity);
        JournalStyle.button(toggle, false);
        toggle.setMinHeight(0);
        toggle.setTextSize(12);
        toggle.setPadding(0,0,0,0);
        toggle.setText("展开");
        toggle.setBackground(null);
        toggle.setOnClickListener(v -> setExpanded(!expanded));
        handle.addView(toggle,new FrameLayout.LayoutParams(dp(activity,80),-1,Gravity.END));
        sheet.addView(handle, -1, dp(activity, 34));
        handle.setOnClickListener(v -> setExpanded(!expanded));
        heading = new FrameLayout(activity);
        sheet.addView(heading, -1, -2);
        scroll = new ScrollView(activity);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        setContentView(sheet);
    }

    void bind(View header, View content, int count) {
        toggle.setText(expanded ? "收起" : count > 1 ? "展开全部" : "展开");
        heading.removeAllViews();
        heading.addView(header);
        scroll.removeAllViews();
        scroll.addView(content);
        scroll.scrollTo(0, 0);
    }

    @Override public void show() {
        super.show();
        getWindow().setLayout(Math.min(dp(getContext(), 560), getContext().getResources().getDisplayMetrics().widthPixels), -2);
        if (ValueAnimator.areAnimatorsEnabled()) {
            sheet.setAlpha(.65f);
            sheet.setTranslationY(dp(getContext(), 60));
            settle();
        }
    }

    private void settle() {
        sheet.animate().alpha(1f).translationY(0).setDuration(230)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
    }

    void reveal(int direction) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        for (View part : new View[]{heading, scroll}) {
            part.animate().cancel();
            part.setTranslationX(dp(getContext(), 29) * direction);
            part.setAlpha(.54f);
            part.animate().translationX(0).alpha(1).setDuration(215).start();
        }
    }

    boolean isExpanded() { return expanded; }

    private void setExpanded(boolean value) {
        expanded = value;
        refresh.run();
        sheet.requestLayout();
        if (ValueAnimator.areAnimatorsEnabled()) {
            sheet.setTranslationY(dp(getContext(), 26));
            settle();
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        float dx = event.getRawX() - startX;
        float dy = event.getRawY() - startY;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX = event.getRawX();
                startY = event.getRawY();
                axis = 0;
                int[] xy = new int[2];
                scroll.getLocationOnScreen(xy);
                fromHeader = startY < xy[1];
                break;
            case MotionEvent.ACTION_MOVE:
                if (axis == 0 && Math.max(Math.abs(dx),Math.abs(dy)) > slop) {
                    if (Math.abs(dx) > 1.45f * Math.abs(dy)) axis = 1;
                    else if (fromHeader || (dy > 0 && !scroll.canScrollVertically(-1))
                            || (dy < 0 && !expanded)) axis = 2;
                    else axis = -1;
                    if (axis > 0) {
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        sheet.animate().cancel();
                    }
                }
                if (axis == 1) {
                    scroll.setTranslationX(dx * .25f);
                    return true;
                }
                if (axis == 2) {
                    sheet.setTranslationY(dy > 0 ? dy * .72f : 0);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (axis > 0) {
                    boolean released = event.getActionMasked() == MotionEvent.ACTION_UP;
                    if (axis == 1) {
                        scroll.setTranslationX(0);
                        if (released && Math.abs(dx) >= dp(getContext(), 48)) changeDay.accept(dx < 0 ? 1 : -1);
                    } else if (released && dy > dp(getContext(), 65)) {
                        if (expanded) setExpanded(false); else dismiss();
                    } else if (released && dy < -dp(getContext(), 42) && !expanded) setExpanded(true);
                    else settle();
                    axis = 0;
                    return true;
                }
                break;
            default: break;
        }
        return super.dispatchTouchEvent(event);
    }
}
