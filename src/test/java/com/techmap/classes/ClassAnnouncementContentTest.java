package com.techmap.classes;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ClassAnnouncementContentTest {
    @Test void rejectsHtmlAndDangerousOrObfuscatedProtocols() {
        for (String text : java.util.List.of("<script>alert(1)</script>", "<img src=x onerror=alert(1)>",
                "[link](javascript:alert)", "[link](data:text/html,x)", "[link](//evil.test)",
                "[link](java&#115;cript:x)", "[link](https%3a%2f%2fevil.test)", "[link](https://safe.test\n)",
                "![x](https://safe.test/a)", "[x]: javascript:bad"))
            assertThatThrownBy(() -> ClassAnnouncementContent.validate(text, "MARKDOWN"))
                    .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }
    @Test void preservesPlainTextAndProducesSafeFallbackForAllowedMarkdown() {
        String legacy = "<b>literal</b>\n*keep*\nsecond line";
        ClassAnnouncementContent.validate(legacy, null);
        assertThat(ClassAnnouncementContent.plain(legacy, null)).isEqualTo(legacy);
        String source = "**Bold** and *italic*\n- `code` [guide](https://example.test/guide)";
        ClassAnnouncementContent.validate(source, "MARKDOWN");
        assertThat(ClassAnnouncementContent.plain(source, "MARKDOWN")).isEqualTo("Bold and italic\n- code guide");
        ClassAnnouncementContent.validate("x".repeat(5000), "MARKDOWN");
        ClassAnnouncementContent.validate("Use `List<String>` and compare `a < b`.", "MARKDOWN");
        assertThatThrownBy(() -> ClassAnnouncementContent.validate("x".repeat(5001), "MARKDOWN")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> ClassAnnouncementContent.validate("text", "HTML")).isInstanceOf(RuntimeException.class);
    }
}
