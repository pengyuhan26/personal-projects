package local.moodagenda.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.MotionEvent;
import android.view.View;
import org.json.JSONArray;
import java.util.ArrayList;

/** Stroke coordinates are stored in a square so the month thumbnail matches the editor. */
final class MoodCanvas extends View {
    static final int[] COLORS = {0xff273f37, 0xff35866a, 0xffdf7665, 0xffd8a43e, 0xff7775ac};
    private static final int SIZE = 512;
    private static final int INK_CHECK_SIZE = 256;
    private static final int DRAW = 0, ERASE = 1, CLEAR = 2;
    private final boolean editable;
    private final ArrayList<Stroke> strokes = new ArrayList<>();
    private final ArrayList<Stroke> redo = new ArrayList<>();
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path circle = new Path();
    private final PorterDuffXfermode eraser = new PorterDuffXfermode(PorterDuff.Mode.CLEAR);
    private Stroke current;
    private int color = COLORS[0];
    private int base;
    private int width = 12;
    private boolean erasing;
    private Bitmap inkCheck;
    private int[] inkPixels;
    private Runnable changed = () -> {};

    private static final class Stroke {
        final int color;
        final int width;
        final int mode;
        final Path path = new Path();
        final JSONArray points = new JSONArray();
        int firstX, firstY, lastX, lastY;

        Stroke(int color, int width, int mode) {
            this.color = color;
            this.width = width;
            this.mode = mode;
        }

        void point(int x, int y) {
            if (points.length() == 0) {
                firstX = x;
                firstY = y;
                path.moveTo(x, y);
            } else {
                if (Math.abs(x - lastX) + Math.abs(y - lastY) < 2) return;
                path.lineTo(x, y);
            }
            lastX = x;
            lastY = y;
            points.put(y * (SIZE + 1) + x);
        }
    }

    MoodCanvas(Context context, JSONArray data, int base, boolean editable) {
        super(context);
        this.editable = editable;
        this.base = base;
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStrokeCap(Paint.Cap.ROUND);
        circle.addCircle(SIZE / 2f, SIZE / 2f, SIZE * 0.474f, Path.Direction.CW);
        setContentDescription(editable ? "手绘画布" : "手绘心情");
        if (data == null) return;
        for (int i = 0; i < data.length(); i++) {
            JSONArray pair = data.optJSONArray(i);
            if (pair == null) continue;
            JSONArray points = pair.optJSONArray(1);
            int mode = pair.optInt(3, DRAW);
            if (points == null || (points.length() == 0 && mode != CLEAR)) continue;
            int width = Math.max(1, Math.min(64, pair.optInt(2, 12)));
            Stroke stroke = new Stroke(pair.optInt(0, COLORS[0]), width, mode);
            for (int j = 0; j < points.length(); j++) {
                int packed = points.optInt(j);
                stroke.point(packed % (SIZE + 1), packed / (SIZE + 1));
            }
            strokes.add(stroke);
        }
    }

    JSONArray data() {
        JSONArray data = new JSONArray();
        for (int i = firstVisibleStroke(); i < strokes.size(); i++) {
            Stroke stroke = strokes.get(i);
            data.put(new JSONArray().put(stroke.color).put(stroke.points).put(stroke.width).put(stroke.mode));
        }
        return data;
    }

    private int firstVisibleStroke() {
        for (int i = strokes.size() - 1; i >= 0; i--) if (strokes.get(i).mode == CLEAR) return i + 1;
        return 0;
    }

    boolean hasInk() {
        int start = firstVisibleStroke();
        boolean drawn = false;
        boolean erased = false;
        for (int i = start; i < strokes.size(); i++) {
            drawn |= strokes.get(i).mode == DRAW;
            erased |= strokes.get(i).mode == ERASE;
        }
        if (!drawn || !erased) return drawn;
        if (inkCheck == null) {
            inkCheck = Bitmap.createBitmap(INK_CHECK_SIZE, INK_CHECK_SIZE, Bitmap.Config.ARGB_8888);
            inkPixels = new int[INK_CHECK_SIZE * INK_CHECK_SIZE];
        }
        inkCheck.eraseColor(android.graphics.Color.TRANSPARENT);
        Canvas mask = new Canvas(inkCheck);
        mask.scale(INK_CHECK_SIZE / (float) SIZE, INK_CHECK_SIZE / (float) SIZE);
        if (base != 0) mask.clipPath(circle);
        paintStrokes(mask, start);
        inkCheck.getPixels(inkPixels, 0, INK_CHECK_SIZE, 0, 0, INK_CHECK_SIZE, INK_CHECK_SIZE);
        for (int pixel : inkPixels) if ((pixel >>> 24) > 16) return true;
        return false;
    }

    int base() { return base; }
    void setBaseColor(int value) { base = value; update(); }
    void setInkColor(int value) { color = value; }
    void setStrokeWidth(int value) { width = value; }
    void setErasing(boolean value) { erasing = value; }
    void onHistoryChanged(Runnable action) { changed = action; }
    boolean canUndo() { return !strokes.isEmpty(); }
    boolean canRedo() { return !redo.isEmpty(); }

    void undo() {
        if (canUndo()) redo.add(strokes.remove(strokes.size() - 1));
        update();
    }

    void redo() {
        if (canRedo()) strokes.add(redo.remove(redo.size() - 1));
        update();
    }

    void clearDrawing() {
        if (!hasInk()) return;
        redo.clear();
        strokes.add(new Stroke(0, 1, CLEAR));
        update();
    }

    private void update() {
        invalidate();
        changed.run();
    }

    private float side() { return Math.min(getWidth(), getHeight()); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float side = side();
        canvas.save();
        canvas.translate((getWidth() - side) / 2, (getHeight() - side) / 2);
        canvas.scale(side / SIZE, side / SIZE);
        if (base != 0) {
            background.setColor(base);
            canvas.drawPath(circle, background);
            canvas.clipPath(circle);
        } else canvas.clipRect(0, 0, SIZE, SIZE);
        int start = firstVisibleStroke();
        boolean hasEraser = false;
        for (int i = start; i < strokes.size(); i++) {
            if (strokes.get(i).mode == ERASE) { hasEraser = true; break; }
        }
        if (hasEraser) canvas.saveLayer(0, 0, SIZE, SIZE, null);
        paintStrokes(canvas, start);
        if (hasEraser) canvas.restore();
        canvas.restore();
    }

    private void paintStrokes(Canvas canvas, int start) {
        for (int i = start; i < strokes.size(); i++) {
            Stroke stroke = strokes.get(i);
            pen.setColor(stroke.color);
            pen.setStrokeWidth(stroke.width);
            pen.setXfermode(stroke.mode == ERASE ? eraser : null);
            if (stroke.points.length() == 1) {
                pen.setStyle(Paint.Style.FILL);
                canvas.drawCircle(stroke.firstX, stroke.firstY, stroke.width * 0.5f, pen);
            } else {
                pen.setStyle(Paint.Style.STROKE);
                canvas.drawPath(stroke.path, pen);
            }
        }
    }

    private int coordinate(float value, int length) {
        int n = Math.round((value - (length - side()) / 2) * SIZE / side());
        return Math.min(SIZE, Math.max(0, n));
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!editable) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (base != 0) {
                    float x = coordinate(event.getX(), getWidth()) - SIZE / 2f;
                    float y = coordinate(event.getY(), getHeight()) - SIZE / 2f;
                    float radius = SIZE * 0.474f;
                    if (x * x + y * y > radius * radius) return false;
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                current = new Stroke(color, erasing ? Math.max(22, width) : width, erasing ? ERASE : DRAW);
                strokes.add(current);
                break;
            case MotionEvent.ACTION_CANCEL:
                if (current != null) strokes.remove(current);
                current = null;
                update();
                return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                break;
            default:
                return true;
        }
        if (current != null) {
            for (int i = 0; i < event.getHistorySize(); i++) {
                current.point(coordinate(event.getHistoricalX(i), getWidth()), coordinate(event.getHistoricalY(i), getHeight()));
            }
            current.point(coordinate(event.getX(), getWidth()), coordinate(event.getY(), getHeight()));
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            current = null;
            redo.clear();
            getParent().requestDisallowInterceptTouchEvent(false);
            performClick();
            update();
        } else {
            invalidate();
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
