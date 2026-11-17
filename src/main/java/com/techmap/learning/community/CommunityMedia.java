package com.techmap.learning.community;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;

/**
 * Storage file ids referenced by a post or reply (design D2 of add-community-reply-images-and-post-clips): the
 * images inside the sanitised HTML body plus any extra ids such as a post's clip. Stored as
 * {@code media_file_ids} so the file-access gRPC can answer without scanning bodies.
 */
final class CommunityMedia {
    private static final Pattern IMAGE_SRC = Pattern.compile("^/storage/file/([0-9a-fA-F]{24})/access$");

    private CommunityMedia() {}

    /** Distinct ids in document order; {@code extra} ids (clip) follow the images. Never null. */
    static List<String> fileIds(String body, CommunityBodyFormat format, String... extra) {
        var ids = new LinkedHashSet<String>();
        if (body != null && format == CommunityBodyFormat.HTML) {
            for (var image : Jsoup.parse(body).select("img[src]")) {
                var match = IMAGE_SRC.matcher(image.attr("src"));
                if (match.matches()) ids.add(match.group(1).toLowerCase());
            }
        }
        if (extra != null) {
            for (String id : extra) if (id != null && !id.isBlank()) ids.add(id.trim().toLowerCase());
        }
        return new ArrayList<>(ids);
    }
}
