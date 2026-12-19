package local.wechat.notices;

import java.util.regex.Pattern;
import java.util.regex.Matcher;

final class RecallPolicy {
    static final long WINDOW = 5 * 60 * 1000L;
    private static final Pattern NOTICE = Pattern.compile(
            "(.{0,100}?)(?:\\s*撤回了?一条消息|\\s*\\brecalled a message)[。.!！]?",
            Pattern.CASE_INSENSITIVE);

    static boolean isNotice(String text, String sender, String directTitle) {
        String notice = text.trim();
        String knownName = sender.isEmpty() ? directTitle : sender;
        // Some previews prefix a message with its sender and a colon.
        if (!knownName.isEmpty() && (notice.startsWith(knownName + "：") || notice.startsWith(knownName + ":")))
            notice = notice.substring(knownName.length() + 1).trim();
        Matcher match = NOTICE.matcher(notice);
        if (!match.matches()) return false;
        String actor = match.group(1).trim();
        if (actor.isEmpty() || actor.equals("对方") || actor.equals("你") || actor.equalsIgnoreCase("You"))
            return true;
        // A complete nickname, optionally quoted by WeChat, can identify the actor.
        boolean quoted = (actor.startsWith("“") && actor.endsWith("”"))
                || (actor.startsWith("\"") && actor.endsWith("\""))
                || (actor.startsWith("「") && actor.endsWith("」"));
        if (quoted && actor.length() > 2) {
            actor = actor.substring(1, actor.length() - 1);
            if (sender.isEmpty() && directTitle.isEmpty()) return true;
        }
        return actor.equals(knownName);
    }

    static boolean trusted(String text,String sender,String chat) {
        // A structured message attributed to a person may be a literal quotation.
        if (!sender.isEmpty()) {
            String t=text.trim();
            if(t.startsWith(sender+"：") || t.startsWith(sender+":")) t=t.substring(sender.length()+1).trim();
            Matcher m=NOTICE.matcher(t);
            if(!m.matches()) return false;
            String actor=m.group(1).trim();
            return actor.equals(sender) || actor.equals("“"+sender+"”") || actor.equals("\""+sender+"\"")
                    || actor.equals("「"+sender+"」");
        }
        return !text.trim().isEmpty();
    }
}
