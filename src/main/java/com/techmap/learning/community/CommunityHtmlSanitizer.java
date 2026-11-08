package com.techmap.learning.community;

import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.safety.Safelist;
import com.techmap.shared.exception.*;

public class CommunityHtmlSanitizer {
    private static final Pattern IMAGE = Pattern.compile("/storage/file/[0-9a-fA-F]{24}/access");
    private static final Safelist POLICY = Safelist.none()
            .addTags("p","br","strong","em","u","ul","ol","li","blockquote","pre","code","a","img")
            .addAttributes("a","href").addProtocols("a","href","http","https")
            .addEnforcedAttribute("a","target","_blank").addEnforcedAttribute("a","rel","noopener noreferrer")
            .addAttributes("img","src","alt");
    public String sanitize(String raw) {
        if (raw == null || raw.length() > 100000) throw invalid();
        String clean = Jsoup.clean(raw, "", POLICY, new Document.OutputSettings().prettyPrint(false));
        Document doc = Jsoup.parseBodyFragment(clean);
        doc.outputSettings(new Document.OutputSettings().prettyPrint(false));
        for (Element image : doc.select("img"))
            if (!IMAGE.matcher(image.attr("src")).matches()) image.remove();
        for (Element link : doc.select("a")) {
            if (!link.attr("href").matches("(?is)^https?://[^\\s\\p{Cntrl}]+$")) link.unwrap();
        }
        if (doc.select("img").size() > 5) throw invalid();
        for (Element element : doc.body().getAllElements()) {
            int depth = 0;
            for (Element parent = element; parent != doc.body(); parent = parent.parent()) {
                if (++depth > 32) throw invalid();
            }
        }
        String output = doc.body().html();
        if (output.length() > 100000) throw invalid();
        StringBuilder text = new StringBuilder();
        doc.body().forEachNode(node -> { if (node instanceof TextNode value) text.append(value.getWholeText()); });
        if (text.length() > 10000 || text.toString().replaceAll("[\\s\\u00a0\\u200b\\u200c\\u200d\\u2060\\ufeff]", "").isEmpty()) throw invalid();
        return output;
    }
    private static AppException invalid() { return new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
}
