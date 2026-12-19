package local.moodagenda.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.animation.ValueAnimator;
import android.widget.FrameLayout;
import static local.moodagenda.app.JournalStyle.*;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class MainActivity extends Activity {
    private static final String[] MODES = {"none", "notify", "ring"};
    private static final String[] MODE_NAMES = {"不提醒", "普通通知", "闹钟响铃"};
    private static final int EDIT_ALARM = 31;
    private static final int[] LEADS = {0, 5, 10, 15, 30, 60};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private Store store;
    private Reminders reminders;
    private AgendaAi agendaAi;
    private AlarmTonePicker tonePicker;
    private static final class Screen {
        final FrameLayout page;
        LinearLayout root;
        LinearLayout calendar;
        ScrollView pageScroll;
        LinearLayout pullPreview;
        LinearLayout alarms;
        LinearLayout ringActions;
        View dayDetails;
        final Map<LocalDate, View> calendarMoods = new HashMap<>();
        final Map<LocalDate, String> calendarNoteIds = new HashMap<>();
        final Map<String, View> detailMoods = new HashMap<>();

        Screen(Context context) { page = new FrameLayout(context); }
    }

    private Screen screen;
    private Screen destination;
    private DaySheet daySheet;
    private boolean reopenDay;
    private MoodFace.Kind monthFace;
    private FrameLayout pageHost;
    private PageFold fold;
    private boolean pullReady;
    private boolean notesTab;
    private String confirmedAlarmId;
    private boolean animateAlarmReceipt;
    private LocalDate selected = LocalDate.now();
    private YearMonth month = YearMonth.from(selected);
    private boolean todayPage;
    private boolean exactPreviouslyAllowed;
    private TextView permissionDetails;
    private Button exactAction;
    private Button notificationAction;
    private boolean tracking;
    private float downX;
    private float downY;
    private int gesture;
    private final Runnable refreshAlarmList = () -> {
        if (todayPage && fold == null && screen.alarms != null) renderAlarms();
        refreshPermissionStatus();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener timerChanged = (prefs, key) -> {
        if ("lastMode".equals(key) || "lastTime".equals(key)) refreshPermissionStatus();
        if (key != null && key.startsWith(Reminders.TIMER) && pageHost != null) {
            pageHost.removeCallbacks(refreshAlarmList);
            pageHost.post(refreshAlarmList);
        }
    };
    private final BroadcastReceiver ringChanged = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (RingService.active() != null) tonePicker.stopPreview();
            refreshRingActions();
            refreshAlarmList.run();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        reminders = new Reminders(this);
        agendaAi = new AgendaAi(this);
        tonePicker = new AlarmTonePicker(this);
        Reminders.channels(this);
        if (state == null) {
            readDestination(getIntent());
        } else {
            todayPage = state.getBoolean("today");
            selected = LocalDate.parse(state.getString("selected", LocalDate.now().toString()));
            month = YearMonth.parse(state.getString("month", YearMonth.from(selected).toString()));
            notesTab = state.getBoolean("notesTab");
            confirmedAlarmId = state.getString("confirmedAlarmId");
            reopenDay = state.getBoolean("reopenDay");
        }
        exactPreviouslyAllowed = reminders.canSchedule();
        reminders.rearmFuture();
        render();
        if (!todayPage && (state != null ? state.getBoolean("daySheet") : getIntent().hasExtra("date"))) {
            openDaySheet(null);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(RingService.CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ringChanged, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(ringChanged, filter);
        store.timers.registerOnSharedPreferenceChangeListener(timerChanged);
    }

    @Override
    protected void onStop() {
        tonePicker.stopPreview();
        store.timers.unregisterOnSharedPreferenceChangeListener(timerChanged);
        pageHost.removeCallbacks(refreshAlarmList);
        unregisterReceiver(ringChanged);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean exactAllowed = reminders.canSchedule();
        if (exactAllowed != exactPreviouslyAllowed) {
            exactPreviouslyAllowed = exactAllowed;
            if (exactAllowed) reminders.restore();
            else reminders.rearmFuture();
        }
        refreshAlarmList.run();
        refreshRingActions();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (daySheet != null) daySheet.dismiss();
        setIntent(intent);
        readDestination(intent);
        render();
        if (!todayPage && intent.hasExtra("date")) openDaySheet(null);
    }

    private void readDestination(Intent intent) {
        String date = intent.getStringExtra("date");
        if ("moodagenda".equals(intent.getScheme()) && date != null) {
            try {
                LocalDate day = LocalDate.parse(date);
                if (day.getYear() >= 1 && day.getYear() <= 9999) select(day);
            } catch (java.time.DateTimeException invalidDate) {
                select(LocalDate.now());
            }
        }
        todayPage = intent.getBooleanExtra("today", false);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("today", todayPage);
        out.putString("selected", selected.toString());
        out.putString("month", month.toString());
        out.putBoolean("notesTab", notesTab);
        out.putBoolean("reopenDay", reopenDay);
        out.putBoolean("daySheet", daySheet != null && daySheet.isShowing());
        out.putString("confirmedAlarmId", confirmedAlarmId);
        super.onSaveInstanceState(out);
    }

    @Override
    public void onBackPressed() {
        if (fold != null) {
            gesture = 0;
            finishFold(false);
        } else if (todayPage) openToday(false);
        else super.onBackPressed();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (fold != null && gesture != 1) return true;
        float dx = event.getRawX() - downX;
        float dy = event.getRawY() - downY;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                gesture = 0;
                pullReady = false;
                Rect region = new Rect();
                tracking = todayPage || (screen.calendar != null && screen.calendar.getGlobalVisibleRect(region)
                        && region.contains((int) downX, (int) downY));
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                tracking = false;
                if (gesture != 0) {
                    int cancelled = gesture;
                    gesture = 0;
                    if (cancelled == 1) finishFold(false);
                    else {
                        hidePullPreview();
                        settle(screen.root);
                    }
                    return true;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) break;
                if (gesture == 0) {
                    float slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
                    if (Math.abs(dx) > slop && Math.abs(dx) > 1.5f * Math.abs(dy)
                            && (todayPage ? dx > 0 : dx < 0)) gesture = 1;
                    else if (!todayPage && dy > slop && dy > 1.5f * Math.abs(dx)
                            && ((View)screen.root.getParent()).getScrollY() == 0) gesture = 2;
                    if (gesture == 0) break;
                    screen.root.animate().cancel();
                    if (gesture == 2 && screen.pullPreview != null) screen.pullPreview.animate().cancel();
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    if (gesture == 1) beginFold(!todayPage);
                }
                if (gesture == 1) {
                    if (fold != null) fold.drag(todayPage ? dx : -dx);
                    return true;
                }
                updatePullPreview(dy);
                if (ValueAnimator.areAnimatorsEnabled()) {
                    float progress = Math.max(0, Math.min(1, dy / dp(170)));
                    screen.root.setAlpha(1 - 0.32f * progress);
                    screen.root.setTranslationY(Math.min(dp(82), 0.8f * Math.max(0, dy)));
                }
                return true;
            case MotionEvent.ACTION_UP:
                tracking = false;
                int completed = gesture;
                gesture = 0;
                if (completed == 0) break;
                if (completed == 1) {
                    float distance = todayPage ? dx : -dx;
                    if (fold != null) {
                        fold.drag(distance);
                        finishFold(fold.shouldComplete());
                    } else if (distance >= dp(56)) openToday(!todayPage);
                    return true;
                }
                hidePullPreview();
                if (dy >= dp(62)) {
                    quickNote(LocalDate.now(), null);
                }
                settle(screen.root);
                return true;
            default:
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    private void settle(View page) {
        page.animate().translationX(0).translationY(0).alpha(1).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.7f)).start();
    }

    private void updatePullPreview(float distance) {
        if (screen.pullPreview == null) return;
        boolean pastThreshold = distance >= dp(62);
        if (pastThreshold && !pullReady) screen.root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        pullReady = pastThreshold;
        screen.pullPreview.setVisibility(View.VISIBLE);
        boolean motion = ValueAnimator.areAnimatorsEnabled();
        float progress = motion ? Math.min(1, Math.max(0, distance / dp(62))) : 1;
        screen.pullPreview.setAlpha(progress);
        screen.pullPreview.setTranslationY(dp(5) - dp(17) * (1 - progress));
    }

    private void hidePullPreview() {
        if (screen.pullPreview == null) return;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            screen.pullPreview.setVisibility(View.GONE);
            return;
        }
        LinearLayout preview = screen.pullPreview;
        preview.animate().alpha(0).setDuration(150).withEndAction(() -> preview.setVisibility(View.GONE)).start();
    }

    private void openToday(boolean open) {
        if (open == todayPage || fold != null) return;
        if (beginFold(open)) {
            finishFold(true);
            return;
        }
        todayPage = open;
        notesTab = false;
        render();
    }

    private boolean beginFold(boolean open) {
        if (!ValueAnimator.areAnimatorsEnabled() || pageHost.getWidth() == 0) return false;
        Screen source = screen;
        boolean wasAgenda = todayPage;
        boolean wasNotesTab = notesTab;
        boolean pendingReceipt = animateAlarmReceipt;
        todayPage = open;
        notesTab = false;
        animateAlarmReceipt = false;
        createPage();
        destination = screen;
        screen = source;
        todayPage = wasAgenda;
        notesTab = wasNotesTab;
        animateAlarmReceipt = pendingReceipt;

        source.root.setAlpha(1);
        source.root.setTranslationY(0);
        if (source.pullPreview != null) source.pullPreview.setVisibility(View.GONE);
        destination.page.setPadding(source.page.getPaddingLeft(), source.page.getPaddingTop(),
                source.page.getPaddingRight(), source.page.getPaddingBottom());
        destination.page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        pageHost.addView(destination.page, new FrameLayout.LayoutParams(-1, -1));
        destination.page.requestApplyInsets();
        fold = new PageFold(source.page, destination.page, destination.root, pageHost.getWidth(), wasAgenda);
        return true;
    }

    private void finishFold(boolean complete) {
        if (fold == null) return;
        fold.finish(complete, () -> {
            fold.reset();
            fold = null;
            if (complete) {
                pageHost.removeView(screen.page);
                screen = destination;
                todayPage = !todayPage;
                notesTab = false;
                screen.page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                refreshRingActions();
                refreshAlarmList.run();
            } else pageHost.removeView(destination.page);
            destination = null;
        });
    }

    private void select(LocalDate date) {
        if (!date.equals(selected)) notesTab = false;
        selected = date;
        month = YearMonth.from(date);
    }

    private void cover(LinearLayout parent, String caption, String title, boolean navigation) {
        FrameLayout hero = new FrameLayout(this);
        MoodFace.Kind face = navigation ? monthFace : null;
        hero.setBackground(surface(this, face == null ? 0xffdceada : tint(face.color, WHITE, .35f), 24, 0));
        hero.setClipToOutline(true);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(navigation ? 82 : 91));
        size.setMargins(0, dp(5), 0, dp(7));
        parent.addView(hero, size);
        hero.addView(new JournalStyle.Landscape(this, face));
        LinearLayout titles = column();
        titles.setGravity(Gravity.CENTER_VERTICAL);
        titles.setPadding(dp(20), 0, 0, 0);
        hero.addView(titles);
        TextView year = text(caption, 14);
        year.setTextColor(MUTED);
        titles.addView(year);
        TextView main = text(title, 33);
        main.setTypeface(Typeface.create("serif", Typeface.BOLD));
        titles.addView(main);
        if (navigation) {
            LinearLayout nav = new LinearLayout(this);
            FrameLayout.LayoutParams pos = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
            pos.setMargins(0, 0, dp(65), 0);
            hero.addView(nav, pos);
            Button previous = button("‹", () -> stepMonth(-1), "上一个月");
            Button next = button("›", () -> stepMonth(1), "下一个月");
            for (Button arrow : new Button[]{previous, next}) {
                arrow.setTextSize(25);
                arrow.setPadding(0, 0, 0, dp(2));
                arrow.setBackground(null);
                nav.addView(arrow, dp(46), dp(48));
            }
        }
    }

    private void stepMonth(int step) {
        month = month.plusMonths(step);
        selected = month.atDay(Math.min(selected.getDayOfMonth(), month.lengthOfMonth()));
        render();
    }

    private void render() {
        if (fold != null) {
            fold.reset();
            fold = null;
            destination = null;
            gesture = 0;
            tracking = false;
        }
        if (pageHost == null) {
            pageHost = new FrameLayout(this);
            pageHost.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{MINT, PAPER, 0xfff7eadb}));
            setContentView(pageHost);
            getWindow().setStatusBarColor(PAPER);
            getWindow().setNavigationBarColor(PAPER);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        createPage();
        pageHost.removeAllViews();
        pageHost.addView(screen.page, new FrameLayout.LayoutParams(-1, -1));
        screen.page.requestApplyInsets();
        if (daySheet != null && daySheet.isShowing()) {
            if (todayPage) daySheet.dismiss();
            else bindDaySheet();
        }
    }

    private void createPage() {
        screen = new Screen(this);
        FrameLayout page = screen.page;
        ScrollView scroll = new ScrollView(this);
        screen.pageScroll = scroll;
        LinearLayout stack = column();
        page.addView(stack, new FrameLayout.LayoutParams(-1, -1));
        stack.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        scroll.setFillViewport(true);
        screen.root = column();
        scroll.addView(screen.root);
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        screen.root.setBackgroundColor(PAPER);
        pad(screen.root, todayPage ? 16 : 9);
        screen.ringActions = column();
        // Keep controls reachable when a heads-up notification covers the top.
        stack.addView(screen.ringActions, new LinearLayout.LayoutParams(-1, -2));
        screen.ringActions.setBackgroundColor(MINT);
        screen.ringActions.setPadding(dp(12), dp(10), dp(12), dp(6));
        refreshRingActions();
        if (todayPage) renderToday();
        else {
            renderCalendar();
            screen.pullPreview = column();
            screen.pullPreview.setGravity(Gravity.CENTER);
            screen.pullPreview.setBackground(surface(this, WHITE, 18, LINE));
            TextView label = text("下拉记今天", 14);
            label.setGravity(Gravity.CENTER);
            LinearLayout faces = new LinearLayout(this);
            faces.setGravity(Gravity.CENTER);
            for (MoodFace.Kind face : Arrays.asList(MoodFace.Kind.HAPPY, MoodFace.Kind.CALM, MoodFace.Kind.SPEECHLESS)) {
                faces.addView(new MoodFace(this, face), dp(29), dp(29));
            }
            screen.pullPreview.addView(label);
            screen.pullPreview.addView(faces);
            screen.pullPreview.setVisibility(View.GONE);
            screen.pullPreview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            FrameLayout.LayoutParams previewSize = new FrameLayout.LayoutParams(-1, dp(67));
            previewSize.leftMargin = dp(17);
            previewSize.rightMargin = dp(17);
            page.addView(screen.pullPreview, previewSize);
        }
    }

    private void renderCalendar() {
        screen.calendar = column();
        screen.root.addView(screen.calendar);
        Map<String, MoodArt> moodsByDate = new HashMap<>();
        Map<String, String> noteIdsByDate = new HashMap<>();
        Set<String> journalDates = new HashSet<>();
        int selectedNotes = 0;
        Map<MoodFace.Kind, Integer> colors = new java.util.EnumMap<>(MoodFace.Kind.class);
        monthFace = null;
        int highest = 0;
        String prefix = month.toString() + "-";
        for (JSONObject note : notes()) {
            String date = note.optString("date");
            if (!date.startsWith(prefix)) continue;
            if (date.equals(selected.toString())) selectedNotes++;
            journalDates.add(date);
            if (moodsByDate.containsKey(date)) continue;
            MoodArt art = MoodArt.fromRecord(note);
            if (art == null) continue;
            moodsByDate.put(date, art);
            if (art.preset != null) {
                int count = colors.merge(art.preset, 1, Integer::sum);
                if (count > highest) { highest = count; monthFace = art.preset; }
            }
            noteIdsByDate.put(date, note.optString("id"));
        }
        Set<String> eventDates = new HashSet<>();
        List<JSONObject> agenda = new ArrayList<>();
        for (JSONObject event : events()) {
            eventDates.add(event.optString("date"));
            if (selected.toString().equals(event.optString("date"))) agenda.add(event);
        }
        cover(screen.calendar, month.getYear() + "   /   心情月历", month.getMonthValue() + " 月", true);
        LinearLayout shortcuts = row(screen.calendar);
        Button reset = button("回到今天", () -> { select(LocalDate.now()); render(); });
        reset.setBackground(null);
        addWeighted(shortcuts, reset, 1);
        addWeighted(shortcuts, recordButton(selected), 1);
        Button todayAgenda = button("今日安排 ›", () -> openToday(true));
        todayAgenda.setBackground(null);
        addWeighted(shortcuts, todayAgenda, 1);
        LinearLayout grid = column();
        grid.setBackground(surface(this, WHITE, 22, 0));
        pad(grid, 4);
        screen.calendar.addView(grid);
        LinearLayout weekdays = row(grid);
        String[] labels = {"一", "二", "三", "四", "五", "六", "日"};
        for (int weekday = 0; weekday < labels.length; weekday++) {
            TextView cell = text(labels[weekday], 14);
            cell.setGravity(Gravity.CENTER);
            cell.setTypeface(Typeface.DEFAULT_BOLD);
            cell.setTextColor(weekday >= 5 ? 0xff80634b : MUTED);
            addWeighted(weekdays, cell, 1);
        }
        int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
        int weeks = (offset + month.lengthOfMonth() + 6) / 7;
        for (int week = 0; week < weeks; week++) {
            LinearLayout dates = row(grid);
            for (int weekday = 0; weekday < 7; weekday++) {
                int number = week * 7 + weekday + 1 - offset;
                if (number < 1 || number > month.lengthOfMonth()) {
                    dates.addView(new View(this), new LinearLayout.LayoutParams(0, dp(CalendarDay.ROW_HEIGHT), 1));
                    continue;
                }
                LocalDate day = month.atDay(number);
                String key = day.toString();
                MoodArt art = moodsByDate.get(key);
                String noteId = noteIdsByDate.get(key);
                boolean chosen = day.equals(selected);
                boolean today = day.equals(LocalDate.now());
                boolean hasEvent = eventDates.contains(key);
                boolean hasJournal = journalDates.contains(key);
                CalendarDay cell = new CalendarDay(this, number, art,
                        weekday >= 5, today, chosen, hasEvent, hasJournal);
                String moodLabel = art == null ? "" : " " + (art.strokes != null
                        ? (art.name.equals("手绘心情") ? art.name : "手绘心情 " + art.name)
                        : art.name + (art.emoji.isEmpty() ? "" : " " + art.emoji));
                cell.setContentDescription(day + moodLabel + (hasJournal && art == null ? " 有日记" : "")
                        + (hasEvent ? " 有日程" : "") + (today ? " 今天" : "") + (chosen ? " 已选中" : ""));
                if (art != null) {
                    screen.calendarMoods.put(day, cell.moodView());
                    screen.calendarNoteIds.put(day, noteId);
                }
                cell.setOnClickListener(view -> {
                    MoodMotion.Snapshot from = art == null ? null : MoodMotion.capture(cell.moodView());
                    select(day);
                    notesTab = hasJournal;
                    int offsetY = screen.pageScroll.getScrollY();
                    render();
                    ScrollView monthScroll = screen.pageScroll;
                    monthScroll.post(() -> monthScroll.scrollTo(0, offsetY));
                    openDaySheet(from);
                });
                dates.addView(cell, new LinearLayout.LayoutParams(0, dp(CalendarDay.ROW_HEIGHT), 1));
            }
        }
        LinearLayout summary = column();
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(10);
        screen.calendar.addView(summary, size);
        summary.setBackground(surface(this, WHITE, 20, 0));
        summary.setPadding(dp(12), dp(7), dp(12), dp(8));
        LinearLayout heading = row(summary);
        TextView date = text(dayTitle(selected), 18);
        date.setTypeface(Typeface.DEFAULT_BOLD);
        addWeighted(heading, date, 1);
        Button details = button("查看当天  ›", () -> openDaySheet(null));
        details.setBackground(null);
        heading.addView(details);
        String stats = (selectedNotes > 0 ? selectedNotes + " 条记录" : "还没有记录")
                + "  ·  " + (agenda.isEmpty() ? "暂无日程" : agenda.size() + " 项日程");
        TextView info = text(stats, 14);
        info.setTextColor(MUTED);
        info.setPadding(dp(3),0,0,dp(5));
        summary.addView(info);
        if (!agenda.isEmpty()) {
            JSONObject first = agenda.get(0);
            TextView next = text(first.optString("time") + "    " + first.optString("title"), 16);
            next.setSingleLine();
            next.setEllipsize(android.text.TextUtils.TruncateAt.END);
            next.setPadding(dp(3),dp(4),0,dp(5));
            summary.addView(next);
        }
        summary.setOnClickListener(v -> openDaySheet(null));
    }

    private void highlight(Button action) {
        action.setBackground(surface(this, GREEN, 17, 0));
        action.setTextColor(WHITE);
        JournalStyle.pressFeedback(action);
    }

    private String dayTitle(LocalDate day) {
        String pattern = day.getYear() == LocalDate.now().getYear() ? "M月d日  EEE" : "yyyy年M月d日  EEE";
        String label = day.format(DateTimeFormatter.ofPattern(pattern, java.util.Locale.CHINA));
        return day.equals(LocalDate.now()) ? "今天  " + label : label;
    }

    private Button recordButton(LocalDate day) {
        Button b = button(DiaryEditorActivity.hasDraft(store, day) ? "继续记录" : "记一笔", () -> quickNote(day, null));
        highlight(b);
        return b;
    }

    private void openDaySheet(MoodMotion.Snapshot from) {
        if (daySheet != null && daySheet.isShowing()) return;
        DaySheet sheet = new DaySheet(this, this::stepDay, this::bindDaySheet);
        daySheet = sheet;
        sheet.setOnDismissListener(dialog -> {
            if (daySheet == sheet) daySheet = null;
        });
        bindDaySheet();
        sheet.show();
        View target = screen.detailMoods.get(screen.calendarNoteIds.get(selected));
        if (target != null && from != null) {
            afterLayout(target, () -> MoodMotion.move(from, sheet.findViewById(android.R.id.content), target));
        }
    }

    private void stepDay(int direction) {
        if (daySheet == null || !daySheet.isShowing()) return;
        select(selected.plusDays(direction));
        render();
        daySheet.reveal(direction);
    }

    private void bindDaySheet() {
        LocalDate day = selected;
        LinearLayout heading = column();
        LinearLayout line = row(heading);
        Button previous = button("‹", () -> stepDay(-1), "前一天");
        Button next = button("›", () -> stepDay(1), "后一天");
        for (Button b : new Button[]{previous,next}) {
            b.setBackground(null);
            b.setTextSize(25);
        }
        line.addView(previous, dp(44), dp(48));
        TextView date = text(dayTitle(day), day.getYear() == LocalDate.now().getYear() ? 18 : 16);
        date.setTypeface(Typeface.DEFAULT_BOLD);
        date.setGravity(Gravity.CENTER);
        addWeighted(line, date, 1);
        line.addView(next, dp(44), dp(48));
        Button close = button("关闭", daySheet::dismiss);
        close.setBackground(null);
        line.addView(close);
        addDayActions(heading, day);
        LinearLayout records = column();
        List<JSONObject> plans = events(), entries = notes();
        plans.removeIf(e -> !day.toString().equals(e.optString("date")));
        entries.removeIf(e -> !day.toString().equals(e.optString("date")));
        screen.detailMoods.clear();
        if (!entries.isEmpty()) {
            daySection(records, "记录", entries.size());
            renderDayList(records, day, plans, daySheet.isExpanded() ? entries : entries.subList(0, 1), true);
        }
        if (!plans.isEmpty()) {
            daySection(records, "日程", plans.size());
            renderDayList(records, day, plans, entries, false);
        }
        if (plans.isEmpty() && entries.isEmpty()) {
            TextView empty = text("这天还没有日程或日记", 14);
            empty.setTextColor(MUTED);
            empty.setGravity(Gravity.CENTER);
            pad(empty, 18);
            records.addView(empty, -1, -2);
        }
        daySheet.bind(heading, records, entries.size());
    }

    private void daySection(LinearLayout records, String label, int count) {
        TextView title = text(label + "  ·  " + count, 14);
        title.setTextColor(MUTED);
        title.setPadding(dp(6), dp(12), 0, dp(5));
        records.addView(title);
    }

    private void renderToday() {
        LinearLayout navigation = row(screen.root);
        Button back = button("‹ 返回月历", () -> openToday(false));
        back.setBackground(null);
        navigation.addView(back);
        navigation.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        Button settings = button("提醒设置", this::permissionDialog);
        settings.setBackground(null);
        navigation.addView(settings);
        LocalDate today = LocalDate.now();
        cover(screen.root, today.format(DateTimeFormatter.ofPattern("M 月 d 日  /  EEEE", java.util.Locale.CHINA)), "今日安排", false);
        Button addAlarm = button("＋闹钟", () -> editAlarm(new JSONObject()));
        JournalStyle.button(addAlarm, true);
        JournalStyle.pressFeedback(addAlarm);
        LinearLayout actions = row(screen.root);
        addWeighted(actions, addAlarm, 2);
        Button sound = button("默认铃声\n" + AlarmSounds.defaultTone(this).title, this::chooseDefaultAlarmTone);
        sound.setMinHeight(dp(66));
        addWeighted(actions, sound, 1);
        screen.alarms = column();
        screen.root.addView(screen.alarms);
        renderAlarms();
        showDay(today);
    }

    private void renderAlarms() {
        screen.alarms.removeAllViews();
        List<JSONObject> alarms = Store.list(store.content, Reminders.ALARM);
        long next = Long.MAX_VALUE;
        Map<String, JSONObject> timers = new HashMap<>();
        long now = System.currentTimeMillis();
        for (JSONObject alarm : alarms) {
            JSONObject timer = reminders.timer(alarm.optString("id"));
            timers.put(alarm.optString("id"), timer);
            long when = timer.optLong("when");
            if (when > now && reminders.registered(timer)) next = Math.min(next, when);
        }
        alarms.sort(Comparator.comparingLong((JSONObject alarm) -> {
            long when = timers.get(alarm.optString("id")).optLong("when");
            return when > now ? when : Long.MAX_VALUE;
        }).thenComparing(alarm -> alarm.optString("time")));
        for (JSONObject alarm : alarms) showAlarm(alarm, timers.get(alarm.optString("id")), next);
        animateAlarmReceipt = false;
    }

    private void showAlarm(JSONObject alarm, JSONObject timer, long next) {
        String id = alarm.optString("id");
        long when = timer.optLong("when");
        boolean recurring = !"once".equals(timer.optString("repeat", "once"));
        boolean pending = when > System.currentTimeMillis() || (when > 0 && recurring);
        LocalDate date = AlarmSchedule.specificDate(alarm);
        String recurrence = AlarmSchedule.LABELS[AlarmSchedule.repeatIndex(alarm.optString("repeat"))];
        LinearLayout card = column();
        card.setBackground(surface(this, WHITE, 16, LINE));
        pad(card, 8);
        LinearLayout.LayoutParams cardSize = new LinearLayout.LayoutParams(-1, -2);
        cardSize.setMargins(0, dp(4), 0, dp(4));
        screen.alarms.addView(card, cardSize);
        LinearLayout line = row(card);
        LinearLayout edit = column();
        edit.setFocusable(true);
        edit.setOnClickListener(view -> editAlarm(alarm));
        edit.setPadding(dp(9), 0, dp(5), 0);
        TextView clock = text(alarm.optString("time"), 30);
        clock.setTextColor(pending ? INK : MUTED);
        clock.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        edit.addView(clock);
        TextView title = text(alarm.optString("title") + "  ·  " + recurrence
                + (date == null ? "" : "  ·  " + date), 14);
        title.setTextColor(MUTED);
        edit.addView(title);
        addWeighted(line, edit, 1);
        if (pending && (!reminders.registered(timer) || when <= System.currentTimeMillis())) {
            line.addView(button("关闭", () -> {
                if (!cancelReminder(id)) toast("闹钟设置未保存");
                refreshAlarmList.run();
            }, alarm.optString("title") + " 关闭待启用闹钟"));
            Button fix = button(reminders.canSchedule() ? "已保存 · 点此重新安排  ›" : "已保存 · 待授权  ›", () -> {
                if (!reminders.canSchedule()) permissionDialog();
                else if (!AlarmSchedule.schedule(reminders, alarm)) toast("请检查响铃时间后重试");
                refreshAlarmList.run();
            });
            fix.setTextColor(0xff854913);
            fix.setBackground(surface(this, 0xffffefd4, 13, 0));
            card.addView(fix, -1, -2);
            return;
        }
        Switch enabled = new Switch(this);
        enabled.setMinHeight(dp(48));
        enabled.setMinWidth(dp(52));
        enabled.setChecked(pending);
        enabled.setContentDescription(alarm.optString("title") + " 启用开关");
        line.addView(enabled);
        String label = pending ? (next == when ? "下次响铃 · " : "已安排 · ") + describeAlarmTime(when) : "已关闭";
        JSONObject snooze = reminders.timer(Reminders.SNOOZE + id);
        if (id.equals(RingService.active()) || (Reminders.SNOOZE + id).equals(RingService.active())) {
            label = "正在响铃";
        } else if (snooze.optLong("when") > System.currentTimeMillis()) {
            label = reminders.registered(snooze) ? "稍后再响 · " + describeAlarmTime(snooze.optLong("when")) : "稍后再响 · 待授权";
            enabled.setChecked(true);
        }
        TextView state = text(label, 14);
        state.setTextColor(pending ? GREEN : MUTED);
        state.setPadding(dp(9), 0, dp(4), dp(5));
        card.addView(state);
        if (pending && !notificationsAllowed()) {
            Button warning = button("通知已关闭 · 检查提醒设置  ›", this::permissionDialog);
            warning.setBackground(surface(this, 0xffffefd4, 13, 0));
            warning.setTextColor(0xff854913);
            card.addView(warning, -1, -2);
        }
        if (animateAlarmReceipt && id.equals(confirmedAlarmId) && ValueAnimator.areAnimatorsEnabled()) {
            card.setAlpha(0.5f);
            settle(card);
        }
        enabled.setOnCheckedChangeListener((button, checked) -> {
            if (checked && date != null && Reminders.occurrence(date, alarm.optString("time")) <= System.currentTimeMillis()) {
                render();
                editAlarm(alarm);
                return;
            }
            boolean ok = checked ? AlarmSchedule.schedule(reminders, alarm) : cancelReminder(id);
            if (!ok) toast("闹钟设置未保存");
            refreshAlarmList.run();
            if (checked && ok) suggestPermissions(true);
        });
    }

    private void refreshRingActions() {
        if (screen.ringActions == null) return;
        screen.ringActions.removeAllViews();
        String id = RingService.active();
        if (id == null) {
            screen.ringActions.setVisibility(View.GONE);
            return;
        }
        screen.ringActions.setVisibility(View.VISIBLE);
        TextView ringing = text("正在响铃 · " + reminders.title(id), 17);
        ringing.setSingleLine();
        ringing.setEllipsize(android.text.TextUtils.TruncateAt.END);
        ringing.setGravity(Gravity.CENTER);
        screen.ringActions.addView(ringing);
        LinearLayout actions = row(screen.ringActions);
        Button stop = button("关闭闹钟", () -> ringCommand(RingService.STOP, id));
        highlight(stop);
        addWeighted(actions, stop, 1);
        addWeighted(actions, button("5 分钟后再响", () -> ringCommand(RingService.LATER, id)), 1);
    }

    private void ringCommand(String action, String id) {
        startService(new Intent(this, RingService.class).setAction(action).putExtra("id", id));
    }

    private void showDay(LocalDate day) {
        LinearLayout section = column();
        screen.root.addView(section);
        screen.dayDetails = section;
        TextView title = text((todayPage ? "今天" : day.getMonthValue() + "月" + day.getDayOfMonth() + "日") + "的日程与记录", 21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(21), 0, dp(6));
        section.addView(title);
        addDayActions(section, day);
        populateDay(section, day);
    }

    private void addDayActions(LinearLayout section, LocalDate day) {
        LinearLayout actions = row(section);
        addWeighted(actions, recordButton(day), 1);
        addWeighted(actions, button("＋日程", () -> editEvent(day, new JSONObject())), 1);
        Button ai = button("一句话加日程", () -> openAiEntry(day), "一句话加日程");
        ai.setBackground(null);
        addWeighted(actions, ai, 1);
    }

    private void populateDay(LinearLayout section, LocalDate day) {
        screen.detailMoods.clear();
        List<JSONObject> dailyEvents = events();
        dailyEvents.removeIf(event -> !day.toString().equals(event.optString("date")));
        List<JSONObject> dailyNotes = notes();
        dailyNotes.removeIf(note -> !day.toString().equals(note.optString("date")));
        if (dailyEvents.isEmpty() && dailyNotes.isEmpty()) {
            TextView empty = text("这天还没有日程或日记", 14);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(MUTED);
            pad(empty, 16);
            section.addView(empty, -1, -2);
            return;
        }
        if (dailyEvents.isEmpty() || dailyNotes.isEmpty()) {
            renderDayList(section, day, dailyEvents, dailyNotes, dailyEvents.isEmpty());
            return;
        }
        FrameLayout tabs = new FrameLayout(this);
        tabs.setBackground(surface(this, MINT, 15, 0));
        LinearLayout.LayoutParams tabSize = new LinearLayout.LayoutParams(-1, dp(48));
        tabSize.topMargin = dp(8);
        tabSize.bottomMargin = dp(5);
        section.addView(tabs, tabSize);
        View selection = new View(this);
        selection.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        selection.setBackground(surface(this, WHITE, 12, LINE));
        FrameLayout.LayoutParams pill = new FrameLayout.LayoutParams(0, -1);
        pill.setMargins(dp(3), dp(3), 0, dp(3));
        tabs.addView(selection, pill);
        LinearLayout tabActions = new LinearLayout(this);
        tabs.addView(tabActions, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout list = column();
        section.addView(list);
        Button eventsTab = button("日程", () -> {});
        Button journalTab = button("日记", () -> {});
        for (Button tab : new Button[]{eventsTab, journalTab}) {
            tab.setBackground(null);
            tabActions.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        }
        Runnable paintTab = () -> {
            eventsTab.setSelected(!notesTab);
            journalTab.setSelected(notesTab);
            eventsTab.setTextColor(notesTab ? MUTED : GREEN);
            journalTab.setTextColor(notesTab ? GREEN : MUTED);
        };
        java.util.function.Consumer<Boolean> choose = showNotes -> {
            if (notesTab == showNotes) return;
            notesTab = showNotes;
            paintTab.run();
            float x = showNotes ? tabs.getWidth() / 2f : 0;
            if (ValueAnimator.areAnimatorsEnabled()) {
                selection.animate().translationX(x).setDuration(200).start();
                list.setAlpha(0.52f);
                list.animate().alpha(1).setDuration(180).start();
            } else selection.setTranslationX(x);
            list.removeAllViews();
            renderDayList(list, day, dailyEvents, dailyNotes, showNotes);
        };
        eventsTab.setOnClickListener(view -> choose.accept(false));
        journalTab.setOnClickListener(view -> choose.accept(true));
        tabs.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l == oldR - oldL) return;
            pill.width = (r - l) / 2 - dp(6);
            selection.setLayoutParams(pill);
            selection.setTranslationX(notesTab ? (r - l) / 2f : 0);
        });
        paintTab.run();
        renderDayList(list, day, dailyEvents, dailyNotes, notesTab);
    }

    private void renderDayList(LinearLayout container, LocalDate day, List<JSONObject> events,
                               List<JSONObject> notes, boolean showNotes) {
        if (!showNotes) {
            for (JSONObject event : events) {
                LinearLayout line = row(container);
                String mode = event.optString("mode");
                String description = event.optString("time") + "  " + event.optString("title");
                if (!"none".equals(mode)) {
                    description += "\n" + MODE_NAMES[indexOf(MODES, mode)]
                            + (event.optInt("lead") == 0 ? " · 到点" : " · 提前 " + event.optInt("lead") + " 分钟");
                    if (!reminders.canSchedule()) description += " · 精确闹钟未开启";
                    else if ("notify".equals(mode) && !notificationsAllowed()) description += " · 通知未开启";
                }
                addWeighted(line, button(description, () -> editEvent(day, event)), 2);
                String action = DiaryEditorActivity.hasEventDraft(store, event.optString("id")) ? "继续记录" : "记下此刻";
                addWeighted(line, button(action, () -> quickNote(day, event)), 1);
            }
            return;
        }
        for (JSONObject note : notes) {
            MoodArt art = MoodArt.fromRecord(note);
            String label = note.optString("body").trim();
            if (note.has("eventTitle")) label += (label.isEmpty() ? "" : "\n") + "关联日程 · " + note.optString("eventTitle");
            LinearLayout record = row(container);
            record.setBackground(surface(this, WHITE, 16, LINE));
            record.setPadding(dp(4), dp(3), dp(6), dp(3));
            if (art != null) {
                View thumbnail = art.view(this, 39);
                thumbnail.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                record.addView(thumbnail, dp(64), dp(64));
                screen.detailMoods.put(note.optString("id"), thumbnail);
            }
            String preview = art == null ? label : label.isEmpty() ? art.name : art.name + "\n" + label;
            TextView excerpt = text(preview, 16);
            if (todayPage || daySheet == null || !daySheet.isExpanded()) {
                excerpt.setMaxLines(3);
                excerpt.setEllipsize(android.text.TextUtils.TruncateAt.END);
            } else excerpt.setLineSpacing(dp(3), 1.08f);
            pad(excerpt, 10);
            addWeighted(record, excerpt, 1);
            record.setMinimumHeight(dp(60));
            record.setFocusable(true);
            record.addView(text("›  ", 20));
            record.setOnClickListener(v -> viewNote(day, note, art));
        }
    }

    private void viewNote(LocalDate day, JSONObject note, MoodArt art) {
        LinearLayout detail = form();
        detail.setGravity(Gravity.CENTER_HORIZONTAL);
        if (art != null) detail.addView(art.view(this, 70), dp(150), dp(150));
        TextView date = text(day.toString(), 14);
        date.setGravity(Gravity.CENTER);
        detail.addView(date, -1, -2);
        String body = note.optString("body").trim();
        if (!body.isEmpty()) detail.addView(text(body, 17), -1, -2);
        if (note.has("eventTitle")) detail.addView(text("关联日程 · " + note.optString("eventTitle"), 14), -1, -2);
        new AlertDialog.Builder(this).setTitle(art == null ? "日记" : art.name).setView(wrap(detail))
                .setNegativeButton("关闭", null).setPositiveButton("编辑记录", (dialog, which) -> editDiary(day, note))
                .show();
    }

    private void afterLayout(View view, Runnable action) {
        android.view.ViewTreeObserver observer = view.getViewTreeObserver();
        observer.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                // A listener registered before attachment moves to the window's observer.
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                if (view.isAttachedToWindow()) action.run();
                return true;
            }
        });
    }

    private void scrollToDetails() {
        if (screen.dayDetails == null) return;
        Rect position = new Rect();
        screen.dayDetails.getDrawingRect(position);
        screen.pageScroll.offsetDescendantRectToMyCoords(screen.dayDetails, position);
        screen.pageScroll.scrollTo(0, position.top - screen.pageScroll.getPaddingTop() - dp(7));
    }

    private List<JSONObject> events() {
        List<JSONObject> items = Store.list(store.content, Reminders.EVENT);
        items.sort(Comparator.comparing(event -> event.optString("time")));
        return items;
    }

    private List<JSONObject> notes() {
        List<JSONObject> items = Store.list(store.content, Reminders.NOTE);
        items.sort(Comparator.comparingLong((JSONObject note) -> note.optLong("created")).reversed());
        return items;
    }

    private void openAiEntry(LocalDate day) {
        LinearLayout form = form();
        EditText sentence = input(form, "例如：明晚七点健身，提前半小时提醒", "", true);
        sentence.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(350)});
        TextView status = text("", 14);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setTextColor(MUTED);
        form.addView(status);
        android.widget.ProgressBar progress = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        form.addView(progress);
        Button settings = button("AI 设置", () -> {});
        form.addView(settings);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("一句话加日程").setView(wrap(form))
                .setNegativeButton("取消", null).setPositiveButton("生成草稿", null).create();
        dialog.show();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        Button submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        JSONObject[] draft = {null};
        Runnable update = () -> {
            status.setBackground(null);
            pad(status, 0);
            status.setText(agendaAi.configured() ? "生成时，这句话会发送到阿里云百炼，由你的百炼账号计费。"
                    : "在「AI 设置」填写百炼 API Key 后即可生成");
        };
        update.run();
        settings.setOnClickListener(view -> showAiSettings(update));
        sentence.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (draft[0] == null) return;
                draft[0] = null;
                submit.setText("生成草稿");
                update.run();
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        submit.setOnClickListener(view -> {
            if (draft[0] != null) {
                dialog.dismiss();
                LocalDate proposed = draft[0].optString("date").isEmpty() ? day : LocalDate.parse(draft[0].optString("date"));
                editEvent(proposed, draft[0], true);
                return;
            }
            String value = sentence.getText().toString().trim();
            if (value.isEmpty()) { sentence.setError("先写下要安排的事"); return; }
            if (!agendaAi.configured()) { showAiSettings(update); return; }
            submit.setEnabled(false);
            submit.setText("正在解析…");
            sentence.setEnabled(false);
            settings.setEnabled(false);
            progress.setVisibility(View.VISIBLE);
            status.setText("正在生成日程草稿");
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(sentence.getWindowToken(), 0);
            new Thread(() -> {
                JSONObject parsed = null;
                String error = "AI 返回有误，请调整描述后重试";
                try {
                    parsed = agendaAi.draft(value, day);
                } catch (java.net.SocketTimeoutException timeout) {
                    error = "请求超时，请重试";
                } catch (java.net.SocketException | java.net.UnknownHostException network) {
                    error = "连接百炼失败，请检查网络";
                } catch (java.io.IOException failure) {
                    error = failure.getMessage() == null ? "请求失败，请重试" : failure.getMessage();
                } catch (Exception invalid) {
                    // A malformed model response cannot populate the editor.
                }
                JSONObject result = parsed;
                String message = error;
                runOnUiThread(() -> {
                    if (isDestroyed() || !dialog.isShowing()) return;
                    draft[0] = result;
                    progress.setVisibility(View.GONE);
                    sentence.setEnabled(true);
                    settings.setEnabled(true);
                    submit.setEnabled(true);
                    submit.setText(result == null ? "重试" : "查看草稿");
                    if (result == null) status.setText(message);
                    else {
                        String date = result.optString("date");
                        String time = result.optString("time");
                        String reminder = MODE_NAMES[indexOf(MODES, result.optString("mode"))];
                        if (result.optInt("lead") > 0) reminder += " · 提前 " + result.optInt("lead") + " 分钟";
                        status.setText(result.optString("title") + "\n"
                                + (date.isEmpty() ? "日期待选" : date) + "   "
                                + (time.isEmpty() ? "时间待选" : time) + "\n" + reminder);
                        status.setBackground(surface(this, MINT, 12, LINE));
                        pad(status, 10);
                        if (ValueAnimator.areAnimatorsEnabled()) {
                            status.setAlpha(0.45f);
                            status.animate().alpha(1).setDuration(190).start();
                        }
                    }
                });
            }, "agenda-draft").start();
        });
    }

    private void showAiSettings(Runnable changed) {
        LinearLayout form = form();
        form.addView(text("使用阿里云百炼中国内地 API Key（Qwen-Flash）。密钥仅加密保存在这台手机。", 14));
        EditText key = input(form, "百炼 API Key", "", false);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        AlertDialog.Builder builder = editDialog("AI 设置", form);
        if (agendaAi.configured()) builder.setNeutralButton("移除密钥", (dialog, which) -> {
            agendaAi.clearKey();
            changed.run();
        });
        AlertDialog dialog = builder.create();
        showEditor(dialog, () -> {
            String value = key.getText().toString().trim();
            if (!value.matches("sk-[A-Za-z0-9_-]{8,150}")) {
                key.setError("请输入有效格式的百炼 API Key");
                return;
            }
            try {
                agendaAi.saveKey(value);
            } catch (Exception failed) {
                key.setError("密钥未能加密保存");
                return;
            }
            dialog.dismiss();
            changed.run();
        });
    }

    private void editEvent(LocalDate day, JSONObject existing) {
        editEvent(day, existing, false);
    }

    private void editEvent(LocalDate day, JSONObject existing, boolean fromAi) {
        boolean editing = existing.has("id");
        LinearLayout form = form();
        EditText title = input(form, "日程名称", existing.optString("title"), false);
        Button date = dateButton(form, fromAi && existing.optString("date").isEmpty() ? null : day);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime inAnHour = now.plusHours(1);
        LocalTime defaultTime = day.equals(now.toLocalDate()) && inAnHour.toLocalDate().isAfter(day)
                ? LocalTime.of(23, 59) : inAnHour.toLocalTime();
        String initial = existing.optString("time", defaultTime.format(TIME));
        Button time = timeButton(form, initial.isEmpty() ? null : initial);
        Spinner mode = spinner(form, "提醒方式", MODE_NAMES, indexOf(MODES, existing.optString("mode")));
        int savedLead = existing.optInt("lead");
        int[] leadOptions = Arrays.stream(LEADS).anyMatch(option -> option == savedLead) ? LEADS
                : java.util.stream.IntStream.concat(Arrays.stream(LEADS), java.util.stream.IntStream.of(savedLead)).sorted().toArray();
        String[] leads = new String[leadOptions.length];
        for (int i = 0; i < leads.length; i++) {
            leads[i] = leadOptions[i] == 0 ? "到点" : "提前 " + leadOptions[i] + " 分钟";
        }
        int leadIndex = Arrays.binarySearch(leadOptions, savedLead);
        Spinner lead = spinner(form, "提醒时间", leads, leadIndex);
        AlertDialog.Builder builder = editDialog(fromAi ? "确认日程草稿" : editing ? "编辑日程" : "新增日程", form);
        String id = existing.optString("id", Store.id());
        if (editing) builder.setNeutralButton("删除", (dialog, which) ->
                delete("这条日程", Reminders.EVENT, id, true));
        AlertDialog dialog = builder.create();
        showEditor(dialog, () -> {
            String name = title.getText().toString().trim();
            if (name.isEmpty()) { title.setError("请输入日程名称"); return; }
            LocalDate newDay = (LocalDate) date.getTag();
            String newTime = (String) time.getTag();
            if (newDay == null || newTime == null) { toast("请确认日期和时间"); return; }
            String newMode = MODES[mode.getSelectedItemPosition()];
            int minutes = leadOptions[lead.getSelectedItemPosition()];
            if (!"none".equals(newMode) && Reminders.occurrence(newDay, newTime) - minutes * 60_000L
                    <= System.currentTimeMillis()) {
                toast("提醒时间已经过去，请修改时间或选择不提醒");
                return;
            }
            JSONObject event = Store.item("id", id, "title", name, "date", newDay.toString(),
                    "time", newTime, "mode", newMode, "lead", minutes);
            JSONObject timer = Store.item("id", id, "date", newDay.toString(), "time", newTime,
                    "mode", newMode, "lead", minutes);
            boolean saved = Store.save(store.content, Reminders.EVENT, event);
            if (saved) {
                saved = "none".equals(newMode) ? cancelReminder(id)
                        : reminders.set(timer) && reminders.cancel(Reminders.SNOOZE + id);
                getSystemService(NotificationManager.class).cancel(id, 1);
            }
            if (!saved) { toast("保存未完成，请重试"); return; }
            dialog.dismiss();
            select(newDay);
            notesTab = false;
            if (!newDay.equals(LocalDate.now())) todayPage = false;
            render();
            if (!"none".equals(newMode)) suggestPermissions("ring".equals(newMode));
        });
    }

    private void editAlarm(JSONObject existing) {
        Intent editor = new Intent(this, AlarmEditorActivity.class);
        if (existing.has("id")) editor.putExtra(AlarmEditorActivity.EDIT_ID, existing.optString("id"));
        startActivityForResult(editor, EDIT_ALARM);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == DiaryEditorActivity.REQUEST) {
            if (result == RESULT_OK && data != null) {
                LocalDate day = LocalDate.parse(data.getStringExtra(DiaryEditorActivity.DATE));
                if (!todayPage || !day.equals(LocalDate.now())) {
                    todayPage = false;
                    select(day);
                }
                notesTab = true;
            }
            render();
            if (!todayPage && (reopenDay || (result == RESULT_OK && data != null && !data.hasExtra(DiaryEditorActivity.NOTE_ID)))) {
                openDaySheet(null);
            } else if (todayPage) afterLayout(screen.root, this::scrollToDetails);
            else if (result == RESULT_OK) afterLayout(screen.root, () -> {
                View target = screen.calendarMoods.get(selected);
                if (target != null && MoodMotion.isVisible(target)) {
                    target.setScaleX(.7f); target.setScaleY(.7f);
                    target.animate().scaleX(1).scaleY(1).setDuration(300)
                            .setInterpolator(new android.view.animation.OvershootInterpolator()).start();
                }
                toast("已记入 " + dayTitle(selected));
            });
            reopenDay = false;
            return;
        }
        if (code != EDIT_ALARM || result != RESULT_OK) return;
        confirmedAlarmId = data == null ? null : data.getStringExtra(AlarmEditorActivity.SAVED_ID);
        animateAlarmReceipt = confirmedAlarmId != null;
        render();
        if (confirmedAlarmId != null) suggestPermissions(true);
    }

    private void chooseDefaultAlarmTone() {
        tonePicker.show(false, AlarmSounds.defaultTone(this).id, id -> {
            if (AlarmSounds.saveDefault(this, AlarmSounds.parse(id))) render();
            else toast("默认铃声未保存，请重试");
        });
    }

    private boolean cancelReminder(String id) {
        return reminders.cancel(id) && reminders.cancel(Reminders.SNOOZE + id);
    }

    private void editDiary(LocalDate day, JSONObject existing) {
        launchEntry(day, existing, null);
    }

    private void quickNote(LocalDate day, JSONObject linkedEvent) {
        launchEntry(day, null, linkedEvent);
    }

    private void launchEntry(LocalDate day, JSONObject existing, JSONObject event) {
        reopenDay = daySheet != null && daySheet.isShowing();
        if (reopenDay) daySheet.dismiss();
        Intent intent = new Intent(this, DiaryEditorActivity.class);
        intent.putExtra(DiaryEditorActivity.DATE, day.toString());
        if (existing != null) intent.putExtra(DiaryEditorActivity.NOTE_ID, existing.optString("id"));
        if (event != null) {
            intent.putExtra(DiaryEditorActivity.EVENT_ID, event.optString("id"));
            intent.putExtra(DiaryEditorActivity.EVENT_TITLE, event.optString("title"));
        }
        startActivityForResult(intent, DiaryEditorActivity.REQUEST);
    }

    private void delete(String description, String type, String id, boolean withReminder) {
        new AlertDialog.Builder(this).setMessage("删除" + description + "？")
                .setNegativeButton("取消", null).setPositiveButton("删除", (dialog, which) -> {
                    if ((withReminder && !cancelReminder(id)) || !Store.remove(store.content, type, id)) {
                        toast("删除未完成，请重试");
                        return;
                    }
                    if (withReminder) getSystemService(NotificationManager.class).cancel(id, 1);
                    render();
                }).show();
    }

    private void quickTest() {
        if (!reminders.canSchedule() || !notificationsAllowed()) {
            toast("请先开启精确闹钟和通知");
            return;
        }
        if (reminders.quickRing()) {
            toast("测试闹钟已设置。可锁屏或划走应用，等待约 2 分钟");
            refreshPermissionStatus();
        } else toast("测试闹钟未保存，请重试");
    }

    private boolean notificationsAllowed() {
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    private boolean fullScreenAllowed() {
        return Build.VERSION.SDK_INT < 34 || getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    private void refreshPermissionStatus() {
        if (permissionDetails == null) return;
        String details = "精确闹钟 " + status(reminders.canSchedule()) + "  ·  通知 " + status(notificationsAllowed())
                + "  ·  全屏 " + status(fullScreenAllowed());
        long last = store.timers.getLong("lastTime", 0);
        if (last > 0) details += "\n最近触发 " + formatTime(last) + "  ·  " + store.timers.getString("lastMode", "");
        long now = System.currentTimeMillis();
        List<String> tests = new ArrayList<>();
        for (JSONObject timer : reminders.timers()) {
            long when = timer.optLong("when");
            if (when <= now) continue;
            String id = timer.optString("id");
            if (id.startsWith("test-") || id.startsWith(Reminders.SNOOZE)) {
                tests.add((id.startsWith("test-") ? "测试" : "稍后再响") + " " + formatTime(when));
            }
        }
        if (!tests.isEmpty()) details += "\n等待中 " + String.join("  ·  ", tests);
        permissionDetails.setText(details);
        if (exactAction != null) exactAction.setVisibility(reminders.canSchedule() ? View.GONE : View.VISIBLE);
        if (notificationAction != null) notificationAction.setText(notificationsAllowed() ? "通知与提醒频道设置" : "开启通知");
    }

    private static String status(boolean allowed) {
        return allowed ? "已开启" : "未开启";
    }

    private void suggestPermissions(boolean ringing) {
        if (!reminders.canSchedule() || !notificationsAllowed()) permissionDialog();
        else if (ringing && !fullScreenAllowed()) toast("锁屏全屏界面可在「提醒设置」开启");
    }

    private void permissionDialog() {
        LinearLayout actions = form();
        permissionDetails = text("", 14);
        permissionDetails.setTextColor(GREEN);
        permissionDetails.setPadding(0, 0, 0, dp(12));
        actions.addView(permissionDetails);
        actions.addView(text("精确闹钟负责准点触发，通知负责显示提醒和闹钟操作。全屏权限用于锁屏闹钟界面。", 15));
        if (Build.VERSION.SDK_INT >= 31) {
            exactAction = button("开启精确闹钟", () -> openSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true));
            actions.addView(exactAction);
        }
        notificationAction = button("开启通知", () -> {
            if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed()
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    && (!store.content.getBoolean("askedNotifications", false)
                    || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
                store.content.edit().putBoolean("askedNotifications", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else openSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS, false);
        });
        actions.addView(notificationAction);
        refreshPermissionStatus();
        if (Build.VERSION.SDK_INT >= 34) {
            actions.addView(button("管理锁屏全屏提醒", () -> openSettings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true)));
        }
        actions.addView(button("2 分钟响铃测试", this::quickTest));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("提醒设置").setView(wrap(actions))
                .setPositiveButton("完成", null).create();
        dialog.setOnDismissListener(ignored -> {
            permissionDetails = null;
            notificationAction = null;
            exactAction = null;
        });
        dialog.show();
    }

    private void openSettings(String action, boolean packageUri) {
        Intent intent = new Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        if (packageUri) intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException unsupported) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] requested, int[] results) {
        super.onRequestPermissionsResult(code, requested, results);
        refreshAlarmList.run();
    }

    private AlertDialog.Builder editDialog(String title, LinearLayout form) {
        return new AlertDialog.Builder(this).setTitle(title).setView(wrap(form))
                .setNegativeButton("取消", null).setPositiveButton("保存", null);
    }

    private void showEditor(AlertDialog dialog, Runnable save) {
        dialog.show();
        dialog.getWindow().setBackgroundDrawable(surface(this, WHITE, 24, LINE));
        if (ValueAnimator.areAnimatorsEnabled()) {
            View panel = dialog.getWindow().getDecorView();
            panel.setAlpha(0.72f);
            panel.setTranslationY(-dp(14));
            settle(panel);
        }
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> save.run());
    }

    private ScrollView wrap(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        return scroll;
    }

    private Button dateButton(LinearLayout form, LocalDate day) {
        Button date = new Button(this);
        JournalStyle.button(date, false);
        date.setTag(day);
        date.setText(day == null ? "选择日期" : "日期 " + day);
        form.addView(date);
        date.setOnClickListener(view -> {
            LocalDate old = (LocalDate) date.getTag();
            if (old == null) old = LocalDate.now();
            new DatePickerDialog(this, (picker, year, month, number) -> {
                LocalDate value = LocalDate.of(year, month + 1, number);
                date.setTag(value);
                date.setText("日期 " + value);
            }, old.getYear(), old.getMonthValue() - 1, old.getDayOfMonth()).show();
        });
        return date;
    }

    private Button timeButton(LinearLayout form, String initial) {
        Button time = new Button(this);
        JournalStyle.button(time, false);
        time.setTag(initial);
        time.setText(initial == null ? "选择时间" : "时间 " + initial);
        form.addView(time);
        time.setOnClickListener(view -> {
            String valueBeforeEdit = (String) time.getTag();
            LocalTime old = valueBeforeEdit == null ? LocalTime.now() : LocalTime.parse(valueBeforeEdit);
            new TimePickerDialog(this, (picker, hour, minute) -> {
                String value = LocalTime.of(hour, minute).format(TIME);
                time.setTag(value);
                time.setText("时间 " + value);
            }, old.getHour(), old.getMinute(), true).show();
        });
        return time;
    }

    private Spinner spinner(LinearLayout parent, String label, String[] items, int selection) {
        parent.addView(text(label, 15));
        Spinner spinner = new Spinner(this);
        spinner.setContentDescription(label);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        parent.addView(spinner, new LinearLayout.LayoutParams(-1, dp(46)));
        spinner.setSelection(selection);
        return spinner;
    }

    private EditText input(LinearLayout parent, String hint, String value, boolean multiLine) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (multiLine ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        field.setText(value);
        if (multiLine) field.setMinLines(3);
        else field.setSingleLine(true);
        parent.addView(field);
        return field;
    }

    private LinearLayout form() {
        LinearLayout form = column();
        form.setFocusableInTouchMode(true);
        form.requestFocus();
        pad(form, 16);
        return form;
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row);
        return row;
    }

    private void addWeighted(LinearLayout row, View view, int weight) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, weight);
        params.setMargins(dp(2), dp(4), dp(2), dp(4));
        row.addView(view, params);
    }

    private Button button(String label, Runnable action) {
        return button(label, action, null);
    }

    private Button button(String label, Runnable action, String description) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        JournalStyle.button(button, false);
        if (description != null) button.setContentDescription(description);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private TextView text(String label, int size) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(INK);
        return view;
    }

    private void pad(View view, int spacing) {
        int size = dp(spacing);
        view.setPadding(size, size, size, size);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private static int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
        return 0;
    }

    private static String formatTime(long time) {
        return DATE_TIME.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()));
    }

    private static String describeAlarmTime(long time) {
        java.time.ZonedDateTime when = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault());
        LocalDate today = LocalDate.now();
        if (when.toLocalDate().equals(today)) return "今天 " + TIME.format(when);
        if (when.toLocalDate().equals(today.plusDays(1))) return "明天 " + TIME.format(when);
        return DATE_TIME.format(when);
    }
}
