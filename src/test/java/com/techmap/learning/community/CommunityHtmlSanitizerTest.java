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
    @ParameterizedTest @ValueSource(strings={
        "<script>alert(1)</script>x","<img src=x onerror=alert(1)>x","<a href=\"javascript:alert(1)\">x</a>",
        "<iframe src=\"https://a.test\"></iframe>x",
        "<p style=\"color:red\" onclick=\"x()\">x</p>"})
    void replyPolicyDropsScriptsHandlersImagesAndUnsafeLinks(String raw) {
        String clean=sanitizer.sanitizeReply(raw);
        for(String bad:new String[]{"script","onerror","onclick","<img","iframe","javascript:","style="})
            assertFalse(clean.toLowerCase().contains(bad),bad+" in "+clean);
    }
    @Test void replyPolicyKeepsFormattingCodeAndHttpLinks() {
        String raw="<p><strong>b</strong> <em>i</em> <u>u</u> <a href=\"https://a.test/x\">l</a></p><ul><li>one</li></ul><ol><li>two</li></ol>"
                +"<blockquote>q</blockquote><pre><code>if (a < b) {}</code></pre><p>use <code>x</code></p>";
        String clean=sanitizer.sanitizeReply(raw);
        for(String kept:new String[]{"<strong>b</strong>","<em>i</em>","<u>u</u>","href=\"https://a.test/x\"","<ul>","<ol>","<blockquote>","<pre>","<code>x</code>"})
            assertTrue(clean.contains(kept),kept+" missing in "+clean);
        assertTrue(clean.contains("rel=\"noopener noreferrer\""));
    }
    @Test void replyPolicyLimitsVisibleTextTo5000AndRejectsEmpty() {
        assertDoesNotThrow(()->sanitizer.sanitizeReply("<p>"+"a".repeat(5000)+"</p>"));
        assertThrows(AppException.class,()->sanitizer.sanitizeReply("<p>"+"a".repeat(5001)+"</p>"));
        assertThrows(AppException.class,()->sanitizer.sanitizeReply("<p> </p><script>x</script>"));
        assertThrows(AppException.class,()->sanitizer.sanitizeReply(null));
        assertThrows(AppException.class,()->sanitizer.sanitizeReply("x".repeat(50001)));
    }
    @Test void repliesKeepUploadedImagesLikePosts() {
        String raw="<p>See</p><img src=\""+IMAGE+"\" alt=\"error\" onerror=\"bad()\" style=\"x\">";
        var image=Jsoup.parseBodyFragment(sanitizer.sanitizeReply(raw)).selectFirst("img");
        assertEquals(IMAGE,image.attr("src"));
        assertEquals("error",image.attr("alt"));
        assertFalse(image.hasAttr("onerror"));assertFalse(image.hasAttr("style"));
        assertTrue(sanitizer.sanitize(raw).contains("<img"));
    }
    @ParameterizedTest @ValueSource(strings={
        "https://evil.example/x.png","http://localhost/storage/file/6aef5fbe02b495ed44bf8249/access","data:image/png;base64,AAAA",
        "javascript:alert(1)","/storage/file/123/access","/storage/file/6aef5fbe02b495ed44bf8249/download",
        "/storage/file/6aef5fbe02b495ed44bf8249/access?x=1","//evil.example/storage/file/6aef5fbe02b495ed44bf8249/access"})
    void repliesDropEveryOtherImageSource(String src) {
        var doc=Jsoup.parseBodyFragment(sanitizer.sanitizeReply("<p>x</p><img src='"+src+"'>"));
        assertTrue(doc.select("img").isEmpty(),src);
    }
    @Test void repliesAllowThreeImagesButNotFour() {
        String image="<img src='"+IMAGE+"'>";
        assertEquals(3,Jsoup.parseBodyFragment(sanitizer.sanitizeReply("x"+image.repeat(3))).select("img").size());
        assertThrows(AppException.class,()->sanitizer.sanitizeReply("x"+image.repeat(4)));
        assertEquals(5,Jsoup.parseBodyFragment(sanitizer.sanitize("x"+image.repeat(5))).select("img").size());
    }
    @Test void aReplyStillNeedsSomeTextAlongsideItsImage() {
        assertThrows(AppException.class,()->sanitizer.sanitizeReply("<img src='"+IMAGE+"'>"));
        assertDoesNotThrow(()->sanitizer.sanitizeReply("<p>Screenshot</p><img src='"+IMAGE+"'>"));
    }
}
