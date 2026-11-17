package com.techmap.learning.community;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jsoup.Jsoup;

/**
 * Normalised text used for Community post search (design D1/D2 of add-community-post-search): lower case, no
 * diacritics, d-with-stroke folded to d, whitespace collapsed. Applied to both the stored text and the query so
 * "lap trinh" finds "Lập trình".
 */
final class CommunitySearchText {
    static final int MIN_QUERY = 2;
    static final int MAX_QUERY = 100;
    static final int MAX_TERMS = 5;

    private CommunitySearchText() {}

    static String normalize(String value) {
        if (value == null) return "";
        String folded = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace('đ', 'd').replace('Đ', 'd')
                .toLowerCase(Locale.ROOT);
        return folded.replaceAll("\\s+", " ").trim();
    }

    /** Title plus the visible text of the body (HTML tags are not searchable). */
    static String of(String title, String body, CommunityBodyFormat format) {
        String plain = body == null ? "" : format == CommunityBodyFormat.HTML ? Jsoup.parse(body).text() : body;
        return normalize((title == null ? "" : title) + " " + plain);
    }

    /** Normalised distinct terms of a query, at most {@link #MAX_TERMS}; empty when nothing searchable remains. */
    static List<String> terms(String query) {
        var result = new ArrayList<String>();
        for (String term : normalize(query).split(" ")) {
            if (!term.isEmpty() && !result.contains(term)) result.add(term);
            if (result.size() == MAX_TERMS) break;
        }
        return result;
    }
}
