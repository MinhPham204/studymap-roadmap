package com.techmap.learning.service;

import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;

/**
 * Cleans rich text typed by a student before it is stored or returned.
 *
 * <p>Allow-list matching what the submission editor can produce (StarterKit, Underline, Highlight, Link,
 * TextAlign) plus tables. Everything else is dropped: script/style (and their content), iframe, form controls,
 * images, event-handler attributes, {@code javascript:}/{@code data:} URLs and any inline style other than
 * {@code text-align}. Text inside other disallowed tags is kept. The frontend helper
 * {@code sanitizeSubmissionHtml} applies the same policy as a second layer; this class is the authority.
 */
@Component
public class SubmissionHtmlSanitizer {
    private static final String[] TAGS = {
            "p", "br", "hr", "div", "span", "blockquote", "pre", "code",
            "strong", "b", "em", "i", "u", "s", "mark",
            "h1", "h2", "h3", "h4", "h5", "h6",
            "ul", "ol", "li", "a",
            "table", "thead", "tbody", "tr", "th", "td"
    };
    /** The only inline style the editor emits (TextAlign). */
    private static final Pattern TEXT_ALIGN_ONLY = Pattern.compile("^\\s*text-align\\s*:\\s*(left|right|center|justify)\\s*;?\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INVISIBLE = Pattern.compile("[\\s\\u00a0\\u200b\\u200c\\u200d\\u2060\\ufeff]+");

    private final Safelist safelist = Safelist.none()
            .addTags(TAGS)
            .addAttributes("a", "href", "title")
            .addAttributes("th", "colspan", "rowspan")
            .addAttributes("td", "colspan", "rowspan")
            .addAttributes(":all", "style") // narrowed to text-align in a second step; Safelist cannot inspect values
            .addProtocols("a", "href", "http", "https", "mailto")
            .addEnforcedAttribute("a", "target", "_blank")
            .addEnforcedAttribute("a", "rel", "noopener noreferrer nofollow");

    /** @return the cleaned HTML; {@code null} stays {@code null}, blank becomes an empty string. */
    public String sanitize(String html) {
        if (html == null) return null;
        if (html.isBlank()) return "";
        // Relative links are meaningless in a submission, so no base URI: they are dropped with the other disallowed hrefs.
        String cleaned = Jsoup.clean(html, "", safelist, outputSettings());
        Document body = Jsoup.parseBodyFragment(cleaned);
        body.outputSettings(outputSettings());
        for (Element element : body.select("[style]")) {
            if (!TEXT_ALIGN_ONLY.matcher(element.attr("style")).matches()) element.removeAttr("style");
        }
        // A link whose href was rejected (javascript:, data:, relative…) keeps its text but is no longer an anchor.
        for (Element anchor : body.select("a:not([href])")) anchor.unwrap();
        return body.body().html();
    }

    /** True when the HTML contains text a reader could see (ignores tags, whitespace, nbsp and zero-width characters). */
    public boolean hasVisibleText(String html) {
        if (html == null || html.isBlank()) return false;
        return !INVISIBLE.matcher(Jsoup.parseBodyFragment(html).text()).replaceAll("").isEmpty();
    }

    private static Document.OutputSettings outputSettings() {
        return new Document.OutputSettings().prettyPrint(false);
    }
}
