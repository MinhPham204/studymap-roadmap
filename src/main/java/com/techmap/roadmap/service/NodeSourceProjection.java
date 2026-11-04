package com.techmap.roadmap.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.web.util.HtmlUtils;

/** Canonical projection shared by readers of the current node source. */
public final class NodeSourceProjection {
    private NodeSourceProjection() {}

    public record Result(String plainText, String rawContentHash, String revision) {}

    public static Result project(String content, Long sourceRevision) {
        String raw = Objects.requireNonNullElse(content, "");
        String plain = HtmlUtils.htmlUnescape(raw.replaceAll("(?is)<(script|style|iframe)\\b[^>]*>.*?</\\1\\s*>", " ")
                .replaceAll("(?s)<[^>]*>", " ")).replace('\u00a0', ' ').strip();
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
            return new Result(plain, hash, "current-r" + Objects.toString(sourceRevision, "legacy") + ":" + hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
