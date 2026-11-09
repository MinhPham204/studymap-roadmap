package com.techmap.learning.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.Test;

class SubmissionTextPolicyTest {
    private final SubmissionHtmlSanitizer sanitizer = new SubmissionHtmlSanitizer();

    @Test void limitIsInclusiveAndNullIsAlwaysWithinIt() {
        var policy = new SubmissionTextPolicy(sanitizer, 10);
        assertThatCode(() -> policy.requireWithinLimit("a".repeat(10))).doesNotThrowAnyException();
        assertThatCode(() -> policy.requireWithinLimit(null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.requireWithinLimit("a".repeat(11))).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.METHOD_ARGUMENT_NOT_VALID));
    }

    @Test void nonPositiveConfigurationFallsBackToTheDefaultInsteadOfRejectingEverything() {
        for (int bad : new int[] {0, -1, Integer.MIN_VALUE}) {
            var policy = new SubmissionTextPolicy(sanitizer, bad);
            assertThatCode(() -> policy.requireWithinLimit("a".repeat(SubmissionTextPolicy.DEFAULT_MAX_CHARS))).doesNotThrowAnyException();
            assertThatThrownBy(() -> policy.requireWithinLimit("a".repeat(SubmissionTextPolicy.DEFAULT_MAX_CHARS + 1))).isInstanceOf(AppException.class);
        }
    }

    @Test void storageTextIsNullWhenThereIsNoTextAndPlainTextIsUnchanged() {
        var policy = new SubmissionTextPolicy(sanitizer, 1000);
        assertThat(policy.sanitizeForStorage(null, false)).isNull();
        assertThat(policy.sanitizeForStorage("   ", true)).isNull();
        assertThat(policy.sanitizeForStorage("My reflection", false)).isEqualTo("My reflection");
        assertThat(policy.sanitizeForStorage("Tiếng Việt có dấu & ký tự", false)).isEqualTo("Tiếng Việt có dấu &amp; ký tự");
    }

    @Test void activeOnlyTextIsRejectedWithoutFilesAndDroppedWithFiles() {
        var policy = new SubmissionTextPolicy(sanitizer, 1000);
        assertThatThrownBy(() -> policy.sanitizeForStorage("<script>x()</script>", false)).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> policy.sanitizeForStorage("<p>&nbsp;</p>", false)).isInstanceOf(AppException.class);
        assertThat(policy.sanitizeForStorage("<script>x()</script>", true)).isNull();
    }

    @Test void responseTextIsSanitizedAndNullStaysNull() {
        var policy = new SubmissionTextPolicy(sanitizer, 1000);
        assertThat(policy.sanitizeForResponse(null)).isNull();
        assertThat(policy.sanitizeForResponse("<p>ok</p><img src=x onerror=alert(1)>")).isEqualTo("<p>ok</p>");
    }
}
