package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.net.URI;
import java.util.regex.Pattern;

/** Deliberately limited Markdown: no HTML, images, references or executable URLs. */
final class ClassAnnouncementContent {
    private ClassAnnouncementContent() {}
    private static final Pattern LINK = Pattern.compile("\\[([^]\\n]+)]\\(([^)\\s]+)\\)");
    static String format(String value) { return value == null ? "PLAIN_TEXT" : value; }
    static void validate(String body, String format) {
        if (body == null || body.isBlank() || body.length() > 5000
                || !(format(format).equals("PLAIN_TEXT") || format(format).equals("MARKDOWN"))) invalid();
        if (!format(format).equals("MARKDOWN")) return;
        String prose = body.replaceAll("`[^`\\n]+`", "");
        if (prose.contains("<") || prose.contains("![") || prose.matches("(?s).*\\[[^]\\n]+]:.*")) invalid();
        // Reject even malformed link destinations; renderer never interprets raw HTML.
        var targets = Pattern.compile("\\]\\(([^)]*)\\)").matcher(prose);
        while (targets.find()) {
            String target = targets.group(1);
            try {
                URI uri = URI.create(target);
                if (!(target.startsWith("https://") || target.startsWith("http://"))
                        || uri.getHost() == null || uri.getRawUserInfo() != null
                        || target.chars().anyMatch(c -> c <= 32 || c == 127)) invalid();
            } catch (IllegalArgumentException unsafe) { invalid(); }
        }
    }
    static String plain(String source, String format) {
        if (!format(format).equals("MARKDOWN")) return source;
        String text = LINK.matcher(source).replaceAll("$1");
        return text.replaceAll("\\*\\*([^*\\n]+)\\*\\*", "$1")
                .replaceAll("\\*([^*\\n]+)\\*", "$1").replaceAll("`([^`\\n]+)`", "$1");
    }
    private static void invalid() { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
}
