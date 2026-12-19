package local.wechat.notices;

import java.util.regex.Pattern;

final class ConversationName {
    private static final Pattern COUNT_PREFIX = Pattern.compile("^\\[\\d+条(?:新消息)?\\]\\s*");
    private static final Pattern COUNT_SUFFIX = Pattern.compile("\\s*[（(]\\d+条新消息[)）]$");

    static String normalize(String title) {
        String name = COUNT_PREFIX.matcher(title.trim()).replaceFirst("");
        name = COUNT_SUFFIX.matcher(name).replaceFirst("").trim();
        return name.equals("微信") || name.equals("WeChat") ? "" : name;
    }

    static String forMessage(String conversation, String title, String sender, boolean group) {
        String name = normalize(conversation);
        if (name.isEmpty()) name = normalize(title);
        if (name.isEmpty() && !group) name = normalize(sender);
        return name;
    }

    static String display(String name) {
        return name.isEmpty() ? "未识别会话" : name;
    }
}
