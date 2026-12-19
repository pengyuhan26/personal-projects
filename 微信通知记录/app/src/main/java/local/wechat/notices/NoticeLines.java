package local.wechat.notices;

import java.util.ArrayList;
import java.util.List;

final class NoticeLines {
    static List<String> read(CharSequence[] lines) {
        List<String> result = new ArrayList<>();
        if (lines != null) for (CharSequence line : lines) {
            if (line == null) continue;
            String text = line.toString().trim();
            if (!text.isEmpty()) result.add(text);
        }
        return result;
    }

    // Inbox-style notifications often append to, or slide, the same list.
    static int overlap(List<?> before, List<?> after) {
        int n = Math.min(before.size(), after.size());
        while (n > 0 && !before.subList(before.size() - n, before.size()).equals(after.subList(0, n))) n--;
        return n;
    }
}
