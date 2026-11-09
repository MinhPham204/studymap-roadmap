package com.techmap.learning.community;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jsoup.Jsoup;
import com.techmap.shared.exception.AppException;

class CommunityHtmlSanitizerTest {
    final CommunityHtmlSanitizer sanitizer=new CommunityHtmlSanitizer();
    @Test void rejectsDepthAbove32AfterClean() {
        var error=assertThrows(AppException.class,()->sanitizer.sanitize("<ul>".repeat(24000)+"x"));
        assertEquals(com.techmap.shared.exception.ErrorCode.METHOD_ARGUMENT_NOT_VALID,error.getErrorCode());
        assertThrows(AppException.class,()->sanitizer.sanitize("<blockquote>".repeat(33)+"x"+"</blockquote>".repeat(33)));
        assertDoesNotThrow(()->sanitizer.sanitize("<blockquote>".repeat(32)+"x"+"</blockquote>".repeat(32)));
    }
    @Test void rejectsSerializedExpansionAbove100000() {
        String raw="x"+"<a href=https://a.test>x</a>".repeat(1600);
        assertTrue(raw.length()<100000);
        assertThrows(AppException.class,()->sanitizer.sanitize(raw));
    }
    @Test void threeLevelListRemainsValid() {
        String raw="<ul><li>A<ul><li>B<ul><li>C</li></ul></li></ul></li></ul>";
        assertEquals(raw,sanitizer.sanitize(raw));
    }
    static final String IMAGE="/storage/file/6aef5fbe02b495ed44bf8249/access";
    @ParameterizedTest @ValueSource(strings={
        "<script>alert(1)</script>","<img src=x onerror=alert(1)>",
        "<a href='javascript:alert(1)'>x</a>","<a href='jav&#x61;script:alert(1)'>x</a>",
        "<iframe src=x></iframe>","<svg><a onload=alert(1)>x</a></svg>",
        "<p style='color:red' class=x onclick=alert(1)>x</p>",
        "<math><mtext><table><mglyph><style><!--</style><img title='--><img src=x onerror=alert(1)>'>",
        "<svg><style><img src=x onerror=alert(1)></style></svg>"})
    void maliciousMarkupIsSafeAfterClean(String payload) {
        String out=sanitizer.sanitize("<p>Visible</p>"+payload);
        var doc=Jsoup.parseBodyFragment(out);
        assertTrue(doc.select("script,iframe,svg,math,style,[onerror],[onclick],[onload],[style],[class]").isEmpty());
        assertTrue(doc.select("a[href]").stream().allMatch(a->a.attr("href").matches("https?://.*")));
        assertEquals(out,sanitizer.sanitize(out));
    }
    @ParameterizedTest @ValueSource(strings={
        "/storage/file/550e8400-e29b-41d4-a716-446655440000/access",
        "/storage/file/6aef5fbe02b495ed44bf8249/access?q=1", "/storage/file/6aef5fbe02b495ed44bf8249/access#x",
        "/storage/file/../6aef5fbe02b495ed44bf8249/access", "https://evil.test/storage/file/6aef5fbe02b495ed44bf8249/access",
        "//evil.test/image", "data:image/png;base64,AA", "javascript:alert(1)"})
    void rejectsImageSources(String src) {assertTrue(Jsoup.parseBodyFragment(sanitizer.sanitize("<p>x</p><img src='"+src+"'>")).select("img").isEmpty());}
    @Test void validRelativeImageSurvivesAndLinkHasEnforcedAttributes() {
        var doc=Jsoup.parseBodyFragment(sanitizer.sanitize("<p>Image</p><img src='"+IMAGE+"' alt='x' onerror='bad()'><a href='https://example.test'>link</a>"));
        assertEquals(IMAGE,doc.selectFirst("img").attr("src"));assertFalse(doc.selectFirst("img").hasAttr("onerror"));
        assertEquals("noopener noreferrer",doc.selectFirst("a").attr("rel"));assertEquals("_blank",doc.selectFirst("a").attr("target"));
    }
    @Test void limitsApplyAfterCleaningAndBeforeParsing() {
        assertThrows(AppException.class,()->sanitizer.sanitize("x".repeat(100001)));
        assertThrows(AppException.class,()->sanitizer.sanitize("<p>"+"x".repeat(10001)+"</p>"));
        assertThrows(AppException.class,()->sanitizer.sanitize("<script>x</script>"));
        String image="<img src='"+IMAGE+"'>";
        assertThrows(AppException.class,()->sanitizer.sanitize("x"+image.repeat(6)));
        assertEquals(5,Jsoup.parseBodyFragment(sanitizer.sanitize("x"+image.repeat(5))).select("img").size());
        assertTrue(sanitizer.sanitize("<strong>"+"x".repeat(10000)+"</strong>").contains("<strong>"));
    }
}
