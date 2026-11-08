package com.techmap.learning.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SubmissionHtmlSanitizerTest {
    private final SubmissionHtmlSanitizer sanitizer = new SubmissionHtmlSanitizer();

    /** Nothing executable or active may survive, whichever payload carried it. */
    private void assertInert(String out) {
        var doc = Jsoup.parseBodyFragment(out);
        assertThat(doc.select("script,iframe,svg,math,style,img,form,input,button,textarea,select,object,embed,details,noscript,link,meta,base")).isEmpty();
        doc.getAllElements().forEach(e -> e.attributes().forEach(a -> {
            assertThat(a.getKey()).doesNotStartWith("on");
            assertThat(a.getValue().toLowerCase().replaceAll("\\s", "")).doesNotStartWith("javascript:").doesNotStartWith("data:");
        }));
    }

    @Test void removesActiveContentAndKeepsTheRest() {
        assertThat(sanitizer.sanitize("<p>Bài làm</p><script>steal()</script><img src=x onerror=steal()>")).isEqualTo("<p>Bài làm</p>");
        assertThat(sanitizer.sanitize("<script>alert(1)</script>Xong")).isEqualTo("Xong");
        assertThat(sanitizer.sanitize("<style>body{display:none}</style><p>x</p>")).isEqualTo("<p>x</p>");
    }

    @ParameterizedTest @ValueSource(strings = {
            "<img src=x onerror=alert(1)>",
            "<svg onload=alert(1)><circle/></svg>",
            "<math><mi xlink:href=\"javascript:alert(1)\">x</mi></math>",
            "<iframe src=\"https://evil.example\"></iframe>",
            "<details open ontoggle=alert(1)><summary>s</summary></details>",
            "<form action=\"https://evil.example\"><input name=pw><button>Login</button></form>",
            "<p onclick=\"alert(1)\" onmouseover=\"alert(1)\">hi</p>",
            "<a href=\"javascript:alert(1)\">x</a>",
            "<a href=\" javascript:alert(1)\">x</a>",
            "<a href=\"java&#x0A;script:alert(1)\">x</a>",
            "<a href=\"JaVaScRiPt:alert(1)\">x</a>",
            "<a href=\"data:text/html,<script>alert(1)</script>\">x</a>",
            "<a href=\"vbscript:msgbox(1)\">x</a>",
            "<noscript><p title=\"</noscript><img src=x onerror=alert(1)>\">x</p></noscript>",
            "<object data=\"x\"></object><embed src=\"x\">",
            "<meta http-equiv=\"refresh\" content=\"0;url=https://evil.example\"><base href=\"https://evil.example/\">",
            "<<script>alert(1)//<</script>",
            "<p style=\"background:url(javascript:alert(1))\">x</p>",
            "<!--[if IE]><script>alert(1)</script><![endif]--><p>x</p>"
    })
    void leavesNothingActive(String payload) {
        assertInert(sanitizer.sanitize(payload));
    }

    @Test void scriptAndStyleContentIsDroppedWhileOtherDisallowedTagsKeepTheirText() {
        assertThat(sanitizer.sanitize("<script>secret()</script>a")).isEqualTo("a").doesNotContain("secret");
        assertThat(sanitizer.sanitize("<style>.x{}</style>b")).isEqualTo("b");
        assertThat(sanitizer.sanitize("<font color=red>Kết quả</font>")).isEqualTo("Kết quả");
        assertThat(sanitizer.sanitize("<form><button>Login</button>label</form>")).isEqualTo("Loginlabel");
        assertThat(sanitizer.sanitize("<details open><summary>s</summary>body</details>")).isEqualTo("sbody");
    }

    @Test void behaviourOfIframeAndTextareaIsPinnedForThisJsoupVersion() {
        // Not promised by the spec; locked so an upgrade that changes it is noticed.
        assertThat(sanitizer.sanitize("<iframe src=\"https://evil.example\">inner text</iframe><p>after</p>")).isEqualTo("<p>after</p>");
        assertThat(sanitizer.sanitize("<textarea>typed</textarea><p>after</p>")).isEqualTo("typed<p>after</p>");
    }

    @Test void linksKeepOnlySafeProtocolsAndOpenSafely() {
        String out = sanitizer.sanitize("<a href=\"javascript:alert(1)\">one</a><a href=\"data:text/html,x\">two</a><a href=\"/relative\">three</a>"
                + "<a href=\"https://example.org/x?a=1&b=2\" onclick=\"x()\">four</a><a href=\"http://example.org\">five</a><a href=\"mailto:a@b.c\">six</a>");
        var anchors = Jsoup.parseBodyFragment(out).select("a");
        assertThat(anchors).extracting(a -> a.attr("href")).containsExactly("https://example.org/x?a=1&b=2", "http://example.org", "mailto:a@b.c");
        anchors.forEach(a -> {
            assertThat(a.attr("target")).isEqualTo("_blank");
            assertThat(a.attr("rel")).contains("noopener", "noreferrer", "nofollow");
            assertThat(a.hasAttr("onclick")).isFalse();
        });
        // Rejected links keep their text but are no longer anchors.
        assertThat(Jsoup.parseBodyFragment(out).select("a:not([href])")).isEmpty();
        assertThat(Jsoup.parseBodyFragment(out).text()).contains("one", "two", "three", "four", "five", "six");
    }

    @Test void onlyTextAlignSurvivesInStyle() {
        String out = sanitizer.sanitize("<p style=\"position:fixed;inset:0;z-index:99999;background:red\">cover</p>"
                + "<p style=\"text-align: center\">centered</p><p style=\"text-align:right;\">right</p>"
                + "<p style=\"text-align:center;position:fixed\">mixed</p><p style=\"TEXT-ALIGN: Justify\">upper</p>");
        var ps = Jsoup.parseBodyFragment(out).select("p");
        assertThat(ps.get(0).hasAttr("style")).isFalse();
        assertThat(ps.get(1).attr("style")).isEqualTo("text-align: center");
        assertThat(ps.get(2).attr("style")).isEqualTo("text-align:right;");
        assertThat(ps.get(3).hasAttr("style")).isFalse();
        assertThat(ps.get(4).attr("style")).isEqualToIgnoringCase("text-align: justify");
    }

    @Test void keepsEverythingTheSubmissionEditorProducesAndVietnameseText() {
        String html = "<h2>Tiêu đề</h2><p><strong>đậm</strong> <em>nghiêng</em> <u>gạch</u> <s>xóa</s> <mark>nổi</mark> <code>mã</code></p>"
                + "<ul><li>một</li><li>hai</li></ul><ol><li>1</li></ol><blockquote>trích</blockquote><pre>code</pre><hr>"
                + "<p style=\"text-align: center\">giữa</p>"
                + "<table><thead><tr><th colspan=\"2\">h</th></tr></thead><tbody><tr><td rowspan=\"1\">d</td><td>e</td></tr></tbody></table>"
                + "<p>Tiếng Việt có dấu &amp; ký tự &lt;đặc biệt&gt; ok</p>";
        String out = sanitizer.sanitize(html);
        var doc = Jsoup.parseBodyFragment(out);
        for (String selector : new String[] {"h2", "strong", "em", "u", "s", "mark", "code", "ul li", "ol li", "blockquote", "pre", "hr",
                "table thead th[colspan=2]", "table tbody td[rowspan=1]"}) {
            assertThat(doc.select(selector)).as(selector).isNotEmpty();
        }
        assertThat(doc.text()).contains("Tiêu đề", "đậm", "nghiêng", "Tiếng Việt có dấu & ký tự <đặc biệt> ok");
        assertThat(out).contains("Tiếng Việt có dấu").doesNotContain("�").doesNotContain("&#");
    }

    @Test void isIdempotent() {
        for (String payload : new String[] {
                "<p>Bài <b>làm</b></p><script>x()</script><a href=\"https://example.org\">l</a><a href=\"javascript:1\">j</a>",
                "<p style=\"text-align:center;position:fixed\">x</p><table><tbody><tr><td>d</td></tr></tbody></table>",
                "<p>un<b>closed", "plain text only", "<p>a &amp; b &lt; c</p>"}) {
            String once = sanitizer.sanitize(payload);
            assertThat(sanitizer.sanitize(once)).isEqualTo(once);
        }
    }

    @Test void nullBlankAndDegenerateInput() {
        assertThat(sanitizer.sanitize(null)).isNull();
        assertThat(sanitizer.sanitize("")).isEmpty();
        assertThat(sanitizer.sanitize("   \n\t ")).isEmpty();
        assertThat(sanitizer.sanitize("<img src=x onerror=alert(1)>")).isEmpty();
        assertThat(sanitizer.sanitize("<p>un<b>closed")).isEqualTo("<p>un<b>closed</b></p>");
    }

    @Test void hugeAndDeeplyNestedInputDoesNotThrow() {
        String deep = "<div>".repeat(6000) + "deep";
        assertInert(sanitizer.sanitize(deep));
        String huge = "<p>Đoạn văn dài.</p>".repeat(100_000); // ~2 MB
        assertThat(sanitizer.sanitize(huge)).hasSizeGreaterThan(1_000_000);
    }

    @Test void hasVisibleTextIgnoresTagsWhitespaceAndInvisibleCharacters() {
        assertThat(sanitizer.hasVisibleText("<p>Bài làm</p>")).isTrue();
        assertThat(sanitizer.hasVisibleText("chỉ chữ")).isTrue();
        assertThat(sanitizer.hasVisibleText("<table><tbody><tr><td>x</td></tr></tbody></table>")).isTrue();
        for (String empty : new String[] {null, "", "  ", "<p></p>", "<p>&nbsp;</p>", "<p> \n </p><hr><br>", "<p>​‌﻿</p>",
                "<table><tbody><tr><td></td></tr></tbody></table>"}) {
            assertThat(sanitizer.hasVisibleText(empty)).as("%s", empty).isFalse();
        }
        // Only an active payload: after sanitizing there is nothing to read.
        assertThat(sanitizer.hasVisibleText(sanitizer.sanitize("<script>x()</script><img src=x onerror=y()>"))).isFalse();
    }
}
