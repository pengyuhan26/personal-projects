package local.moodagenda.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import static local.moodagenda.app.JournalStyle.*;

final class CalendarDay extends LinearLayout {
    static final int ROW_HEIGHT = 74;
    private final FrameLayout badge;

    View moodView() { return badge.getChildAt(0); }

    CalendarDay(Context context, int number, MoodArt art,
                boolean weekend, boolean today, boolean selected, boolean hasEvent, boolean hasJournal) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        setPadding(0, dp(context, 4), 0, 0);
        setSelected(selected);
        int tileColor = selected ? 0xffe3efdf : Color.TRANSPARENT;
        int border = today && !selected ? 0xff81a691 : 0;
        setBackground(new RippleDrawable(ColorStateList.valueOf(0x24285c49), surface(context, tileColor, 15, border),
                surface(context, Color.WHITE, 15, 0)));

        boolean recorded = art != null;
        badge = new FrameLayout(context);
        if (recorded) {
            badge.setBackground(surface(context, art.calendarBackground(), 100, 0));
            View mood = art.view(context, 31);
            mood.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            badge.addView(mood, new FrameLayout.LayoutParams(-1, -1));
        } else {
            View spot = new View(context);
            spot.setBackground(surface(context, weekend ? 0xfff8f0e0 : 0xfff3f6ef, 100, 0));
            badge.addView(spot, new FrameLayout.LayoutParams(dp(context, 31), dp(context, 31), Gravity.CENTER));
            if (hasJournal) {
                TextView mark = label("≡", 23, 0xffa16a23);
                badge.addView(mark, new FrameLayout.LayoutParams(-1, -1));
            }
        }
        addView(badge, new LayoutParams(dp(context, 46), dp(context, 46)));
        FrameLayout footer = new FrameLayout(context);
        addView(footer, new LayoutParams(-1, dp(context, 23)));
        TextView caption = label(Integer.toString(number), 15,
                today ? WHITE : selected ? GREEN : weekend ? 0xff876044 : INK);
        if (selected || today) caption.setTypeface(Typeface.DEFAULT_BOLD);
        if (today) caption.setBackground(surface(context, GREEN, 12, 0));
        footer.addView(caption, new FrameLayout.LayoutParams(dp(context, 25),-1, Gravity.CENTER));
        if (hasEvent) {
            View dot = new View(context);
            dot.setBackground(surface(context, GREEN, 6, 0));
            FrameLayout.LayoutParams pos = new FrameLayout.LayoutParams(dp(context, 5),dp(context, 5),
                    Gravity.END | Gravity.CENTER_VERTICAL);
            pos.rightMargin = dp(context, 2);
            footer.addView(dot, pos);
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int side = Math.min(dp(getContext(),46), Math.max(0,MeasureSpec.getSize(widthSpec)-dp(getContext(),2)));
        LayoutParams params = (LayoutParams) badge.getLayoutParams();
        params.width = params.height = side;
        params.topMargin = (dp(getContext(),46)-side)/2;
        params.bottomMargin = dp(getContext(),46)-side-params.topMargin;
        super.onMeasure(widthSpec, heightSpec);
    }

    private TextView label(String value, int size, int color) {
        TextView text = new TextView(getContext());
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setGravity(Gravity.CENTER);
        text.setIncludeFontPadding(false);
        text.setSingleLine();
        return text;
    }
}
