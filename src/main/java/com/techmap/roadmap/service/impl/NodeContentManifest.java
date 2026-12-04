package com.techmap.roadmap.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** Server-owned, revision-local reading units for Published node HTML. */
public final class NodeContentManifest {
    private static final int TEXT_CHUNK_WORDS = 120;
    private static final int LIST_CHUNK_ITEMS = 5;
    private static final int CODE_CHUNK_LINES = 20;
    private static final int TABLE_CHUNK_ROWS = 10;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)*");

    public record Block(int blockIndex, String type, String textFingerprint, long requiredMillis) {}
    public record Manifest(List<Block> blocks, long totalWeightMillis, int semanticBlockCount) {}

    private final List<Block> blocks = new ArrayList<>();
    private int semanticBlockCount;

    private NodeContentManifest() {}

    public static Manifest build(String html) {
        NodeContentManifest builder = new NodeContentManifest();
        Document document = Jsoup.parseBodyFragment(html == null ? "" : html, "");
        document.outputSettings().prettyPrint(false);
        builder.walk(document.body());
        return new Manifest(List.copyOf(builder.blocks),
                builder.blocks.stream().mapToLong(Block::requiredMillis).sum(), builder.semanticBlockCount);
    }

    private void walk(Element parent) {
        for (Element child : parent.children()) {
            String tag = child.normalName();
            if (tag.equals("script") || tag.equals("style") || tag.equals("noscript") || tag.equals("template")
                    || tag.equals("hr") || tag.equals("br")) continue;
            if (isImageWrapper(child)) {
                addImage(child.selectFirst("img"));
                continue;
            }
            if (isVideoWrapper(child)) {
                semanticBlockCount++;
                add("embed", fingerprint("video\n" + child.attr("data-video-wrap") + "\n"
                        + child.selectFirst("video").attr("src")), 5_000);
                continue;
            }
            if (tag.matches("h[1-6]")) {
                addText("heading", visibleText(child), 3_000, 0);
            } else if (tag.equals("p")) {
                addText("paragraph", visibleText(child), textWeight(visibleText(child)), TEXT_CHUNK_WORDS);
            } else if (tag.equals("ul") || tag.equals("ol")) {
                addList(child);
            } else if (tag.equals("img")) {
                addImage(child);
            } else if (tag.equals("table")) {
                addTable(child);
            } else if (tag.equals("pre")) {
                addCode(child);
            } else if (tag.equals("blockquote")) {
                addQuote(child);
            } else if (tag.equals("iframe") && supportedEmbed(child)) {
                semanticBlockCount++;
                add("embed", fingerprint("iframe\n" + child.attr("src")), 5_000);
            } else {
                walk(child); // Layout wrappers are transparent and never become a second unit.
            }
        }
    }

    private void addList(Element list) {
        List<Element> items = list.children().stream().filter(e -> e.normalName().equals("li")).toList();
        if (items.isEmpty()) return;
        List<String> groups = new ArrayList<>();
        for (int start = 0; start < items.size(); start += LIST_CHUNK_ITEMS) {
            groups.add(joinText(items.subList(start, Math.min(start + LIST_CHUNK_ITEMS, items.size()))));
        }
        long total = textWeight(joinText(items));
        addDividedText("list", groups, total);
    }

    private void addTable(Element table) {
        List<Element> rows = table.select("tbody > tr");
        if (rows.isEmpty()) rows = table.children().stream().filter(e -> e.normalName().equals("tr")).toList();
        if (rows.isEmpty()) return;
        List<Element> bodyRows = new ArrayList<>(rows);
        if (bodyRows.get(0).selectFirst("th") != null) bodyRows.remove(0);
        if (bodyRows.isEmpty()) return;
        List<String> groups = new ArrayList<>();
        for (int start = 0; start < bodyRows.size(); start += TABLE_CHUNK_ROWS) {
                List<Element> group = bodyRows.subList(start, Math.min(start + TABLE_CHUNK_ROWS, bodyRows.size()));
                groups.add(group.stream().map(row -> joinText(row.children())).reduce("", (a, b) -> a + " " + b));
        }
        addDividedText("table", groups, 10_000);
    }

    private void addCode(Element pre) {
        String text = normalized(pre.wholeText());
        if (text.isEmpty()) return;
        String[] lines = pre.wholeText().replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> groups = new ArrayList<>();
        for (int start = 0; start < lines.length; start += CODE_CHUNK_LINES) {
            groups.add(normalized(String.join("\n", java.util.Arrays.copyOfRange(lines, start,
                    Math.min(start + CODE_CHUNK_LINES, lines.length)))));
        }
        addDividedText("code", groups, 10_000);
    }

    private void addQuote(Element quote) {
        List<Element> paragraphs = quote.children().stream().filter(e -> e.normalName().equals("p")).toList();
        if (paragraphs.isEmpty()) {
            String text = visibleText(quote);
            addText("blockquote", text, textWeight(text), TEXT_CHUNK_WORDS);
            return;
        }
        for (Element paragraph : paragraphs) {
            String text = visibleText(paragraph);
            addText("blockquote", text, textWeight(text), TEXT_CHUNK_WORDS);
        }
    }

    private void addImage(Element image) {
        if (image == null || image.attr("src").isBlank()) return;
        String alt = normalized(image.attr("alt"));
        semanticBlockCount++;
        add("image", fingerprint("image\n" + image.attr("src") + "\n" + alt), 5_000);
    }

    private void addText(String type, String raw, long totalWeightMillis, int maxWords) {
        String text = normalized(raw);
        List<String> chunks = maxWords > 0 ? splitWords(text, maxWords) : List.of(text);
        addDividedText(type, chunks, totalWeightMillis);
    }

    private void addDividedText(String type, List<String> chunks, long totalWeightMillis) {
        List<String> nonEmpty = chunks.stream().map(NodeContentManifest::normalized).filter(s -> !s.isEmpty()).toList();
        if (nonEmpty.isEmpty()) return;
        semanticBlockCount++;
        long base = totalWeightMillis / nonEmpty.size();
        long remainder = totalWeightMillis % nonEmpty.size();
        for (int i = 0; i < nonEmpty.size(); i++) {
            add(type, fingerprint(nonEmpty.get(i)), base + (i < remainder ? 1 : 0));
        }
    }

    private void add(String type, String fingerprint, long requiredMillis) {
        if (requiredMillis <= 0) return;
        blocks.add(new Block(blocks.size(), type, fingerprint, requiredMillis));
    }

    private static List<String> splitWords(String text, int limit) {
        Matcher matcher = WORD.matcher(text);
        List<String> words = new ArrayList<>();
        while (matcher.find()) words.add(matcher.group());
        if (words.isEmpty()) return List.of();
        List<String> result = new ArrayList<>();
        for (int start = 0; start < words.size(); start += limit) {
            result.add(String.join(" ", words.subList(start, Math.min(start + limit, words.size()))));
        }
        return result;
    }

    private static long textWeight(String text) {
        long words = wordCount(text);
        if (words == 0) return 0;
        return Math.min(30, Math.max(3, (long) Math.ceil(words / 10.0))) * 1_000;
    }

    private static long wordCount(String text) {
        Matcher matcher = WORD.matcher(normalized(text));
        long count = 0;
        while (matcher.find()) count++;
        return count;
    }

    private static String joinText(List<Element> elements) {
        return normalized(elements.stream().map(NodeContentManifest::visibleText).reduce("", (a, b) -> a + " " + b));
    }

    private static String visibleText(Element element) {
        Element clone = element.clone();
        clone.select("br").before(new org.jsoup.nodes.TextNode(" "));
        return clone.wholeText();
    }

    private static String normalized(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text.replace('\u00a0', ' '), Normalizer.Form.NFC)
                .replaceAll("[\\s\\p{Z}]+", " ").trim();
    }

    private static boolean isImageWrapper(Element element) {
        return (element.hasAttr("data-image-wrap") || element.normalName().equals("figure"))
                && element.selectFirst("img") != null;
    }

    private static boolean isVideoWrapper(Element element) {
        return element.attr("data-video-wrap").equals("true") && element.selectFirst("video") != null;
    }

    private static boolean supportedEmbed(Element iframe) {
        try {
            java.net.URI uri = java.net.URI.create(iframe.attr("src"));
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            return (host.equals("youtube.com") || host.equals("www.youtube.com")
                    || host.equals("youtube-nocookie.com") || host.equals("www.youtube-nocookie.com"))
                    && uri.getPath() != null && uri.getPath().startsWith("/embed/");
        } catch (IllegalArgumentException invalid) { return false; }
    }

    private static String fingerprint(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
