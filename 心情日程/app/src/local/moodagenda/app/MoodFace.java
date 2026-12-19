package local.moodagenda.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Original faces drawn at a common size for both picker and calendar. */
final class MoodFace extends View {
    enum Kind {
        HAPPY("开心", 0xffffd383), RELIEVED("松口气", 0xffbbd9aa), CALM("平静", 0xffb7dadb),
        SPEECHLESS("无语", 0xffdbbb9d), NERVOUS("紧张", 0xffffb598), SAD("难过", 0xffadbbe4),
        TIRED("疲惫", 0xffcfc1dc), EXCITED("期待", 0xfff9b5c4), ANNOYED("烦躁", 0xffefa89f);
        final String title;
        final int color;
        Kind(String title, int color) { this.title = title; this.color = color; }
    }

    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Kind kind;

    MoodFace(Context context, Kind kind) {
        super(context);
        this.kind = kind;
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override protected void onDraw(Canvas c) {
        float size = Math.min(getWidth(), getHeight());
        c.save();
        c.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
        c.scale(size / 100, size / 100);
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(kind.color);
        path.rewind();
        path.moveTo(47, 10);
        path.cubicTo(75, 3, 94, 25, 92, 53);
        path.cubicTo(91, 79, 76, 93, 47, 92);
        path.cubicTo(19, 93, 7, 72, 9, 48);
        path.cubicTo(10, 28, 22, 15, 47, 10);
        path.close();
        c.drawPath(path, pen);
        pen.setColor(0x54ffffff);
        c.drawOval(19, 23, 40, 32, pen);
        pen.setColor(0x65fa846e);
        c.drawOval(21, 57, 32, 63, pen);
        c.drawOval(68, 57, 79, 63, pen);
        pen.setColor(0xff293d34);
        switch (kind) {
            case HAPPY:
                arc(c, 31, 40, 14, false); arc(c, 60, 39, 14, false); arc(c, 39, 61, 23, true); break;
            case RELIEVED:
                arc(c, 31, 45, 13, true); arc(c, 60, 44, 13, true); arc(c, 44, 62, 13, true); break;
            case CALM:
                dot(c, 37, 49, 3); dot(c, 65, 48, 3); arc(c, 44, 61, 14, true); break;
            case SPEECHLESS:
                line(c, 29, 47, 45, 47); line(c, 58, 46, 74, 46); line(c, 44, 65, 57, 65); break;
            case NERVOUS:
                dot(c, 37, 48, 3); dot(c, 65, 48, 3);
                line(c, 30, 38, 42, 34); line(c, 60, 34, 72, 38); arc(c, 44, 63, 14, false); break;
            case SAD:
                line(c, 31, 42, 42, 39); line(c, 60, 39, 71, 42);
                dot(c, 37, 50, 3); dot(c, 65, 50, 3); arc(c, 41, 66, 19, false);
                pen.setColor(0xff5e8cce); c.drawOval(67, 55, 72, 64, pen); break;
            case TIRED:
                arc(c, 31, 47, 13, true); arc(c, 59, 46, 13, true); c.drawOval(46, 61, 57, 71, pen); break;
            case EXCITED:
                star(c, 37, 47); star(c, 65, 46); c.drawOval(43, 61, 59, 74, pen); break;
            case ANNOYED:
                line(c, 29, 42, 43, 48); line(c, 58, 48, 72, 42);
                dot(c, 38, 52, 2.6f); dot(c, 64, 52, 2.6f); arc(c, 41, 66, 19, false); break;
        }
        c.restore();
    }

    private void line(Canvas c, float x, float y, float endX, float endY) {
        pen.setStrokeWidth(3.6f);
        c.drawLine(x, y, endX, endY, pen);
    }

    private void dot(Canvas c, float x, float y, float radius) { c.drawCircle(x, y, radius, pen); }

    private void star(Canvas c, int x, int y) {
        line(c, x - 5, y, x + 5, y); line(c, x, y - 5, x, y + 5);
    }

    private void arc(Canvas c, float x, float y, float width, boolean down) {
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(3.6f);
        path.rewind();
        path.moveTo(x, y);
        path.quadTo(x + width * 0.5f, y + (down ? 10 : -10), x + width, y - 1);
        c.drawPath(path, pen);
        pen.setStyle(Paint.Style.FILL);
    }
}
