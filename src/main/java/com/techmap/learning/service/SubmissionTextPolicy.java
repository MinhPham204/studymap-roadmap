package com.techmap.learning.service;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Rules for the text of a student submission: size limit on what the client sent, sanitizing before storage,
 * and sanitizing again when the stored text is returned (covers rows saved before sanitizing existed).
 *
 * <p>Errors reuse {@link ErrorCode#METHOD_ARGUMENT_NOT_VALID}; no new error code is introduced because numeric
 * codes are already shared across several owners.
 */
@Component
public class SubmissionTextPolicy {
    public static final int DEFAULT_MAX_CHARS = 200_000;
    private final SubmissionHtmlSanitizer sanitizer;
    private final int maxChars;

    @Autowired
    public SubmissionTextPolicy(SubmissionHtmlSanitizer sanitizer,
            @Value("${app.learning.submission-text-max-chars:" + DEFAULT_MAX_CHARS + "}") int maxChars) {
        this.sanitizer = sanitizer;
        this.maxChars = maxChars > 0 ? maxChars : DEFAULT_MAX_CHARS;
    }

    /** Checked on the raw text before anything is read or written; a limit is a client error, not a data change. */
    public void requireWithinLimit(String rawText) {
        if (rawText != null && rawText.length() > maxChars) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }

    /**
     * Text to store. Returns {@code null} when there is no text. Raw text that has content but nothing visible after
     * sanitizing (for example only a script) is rejected unless the submission also has files.
     */
    public String sanitizeForStorage(String rawText, boolean hasFiles) {
        if (rawText == null || rawText.isBlank()) return null;
        String clean = sanitizer.sanitize(rawText);
        if (sanitizer.hasVisibleText(clean)) return clean;
        if (hasFiles) return null;
        throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }

    /** Text to return. Never changes what is stored. */
    public String sanitizeForResponse(String storedText) {
        return sanitizer.sanitize(storedText);
    }
}
