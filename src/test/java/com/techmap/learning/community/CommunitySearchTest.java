package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.mongodb.client.result.UpdateResult;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** Post search: normalisation, every write path, query building and the admin reindex (add-community-post-search). */
class CommunitySearchTest {
    CommunityTopicRepository topics = mock(CommunityTopicRepository.class);
    CommunityPostRepository posts = mock(CommunityPostRepository.class);
    CommunityReplyRepository replies = mock(CommunityReplyRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    AdminAuditOutboxWriter audit = mock(AdminAuditOutboxWriter.class);
    CommunityService service = new CommunityService(topics, posts, replies, mock(RoadMapRepository.class), mongo,
            mock(CommunityReactionRepository.class));
    CommunityModerationService moderation = new CommunityModerationService(topics, posts, replies,
            mock(CommunityReportRepository.class), mongo, audit);
    static final LocalDateTime SUBMITTED = LocalDateTime.of(2026, 11, 17, 8, 0, 0);

    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @BeforeEach void setup() {
        login("student", "STUDENT");
        var topic = new CommunityTopic(); topic.setId("topic");
        when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));
        when(posts.save(any())).thenAnswer(i -> { CommunityPost p = i.getArgument(0); p.setId("post"); return p; });
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        when(mongo.count(any(Query.class), eq(CommunityPost.class))).thenReturn(0L);
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of());
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    // ---- 1.1 normalisation and writes ----
    @Test void normalizeFoldsCaseDiacriticsAndTheVietnameseD() {
        assertEquals("hoc lap trinh java", CommunitySearchText.normalize("  Học  Lập   Trình JAVA "));
        assertEquals("do dau da dat", CommunitySearchText.normalize("Đỗ đầu Đã đạt"));
        assertEquals("", CommunitySearchText.normalize(null));
    }
    @Test void htmlTagsAreNotSearchableButTheirTextIs() {
        String text = CommunitySearchText.of("Title", "<p>Hello <strong>World</strong></p><pre>code()</pre>", CommunityBodyFormat.HTML);
        assertEquals("title hello world code()", text);
        assertFalse(text.contains("strong"));
        assertEquals("plain <b>raw</b>", CommunitySearchText.of("Plain", "<b>raw</b>", CommunityBodyFormat.PLAIN));
    }
    @Test void termsAreDistinctNormalisedAndCappedAtFive() {
        assertEquals(List.of("lap", "trinh"), CommunitySearchText.terms("Lập  trình lap"));
        assertEquals(5, CommunitySearchText.terms("a1 b2 c3 d4 e5 f6 g7").size());
        assertEquals(List.of("c++", "(array"), CommunitySearchText.terms("c++ (array"));
    }
    @Test void creatingAPostStoresNormalisedSearchText() {
        service.createPost("topic", new PostRequest(CommunityPostType.POST, "Học lập trình",
                "<p>Đệ quy <strong>nhanh</strong></p>", null, CommunityBodyFormat.HTML));
        var saved = ArgumentCaptor.forClass(CommunityPost.class);
        verify(posts).save(saved.capture());
        assertEquals("hoc lap trinh de quy nhanh", saved.getValue().getSearchText());
    }
    CommunityPost owned(CommunityModerationStatus status) {
        var p = new CommunityPost(); p.setId("post"); p.setAuthorId("student"); p.setTopicId("topic");
        p.setTitle("Old"); p.setBody("Old body"); p.setBodyFormat(CommunityBodyFormat.PLAIN);
        p.setModerationStatus(status); p.setSubmittedAt(SUBMITTED);
        when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(p));
        return p;
    }
    Document setFields(Update update) { return (Document) update.getUpdateObject().get("$set"); }
    @Test void editingAPendingOrRejectedPostRewritesSearchText() {
        for (var status : List.of(CommunityModerationStatus.PENDING, CommunityModerationStatus.REJECTED)) {
            reset(mongo);
            when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class)))
                    .thenReturn(UpdateResult.acknowledged(1, 1L, null));
            owned(status);
            service.editPost("post", new EditPostRequest("Mới tiêu đề", "Nội dung", null, CommunityBodyFormat.PLAIN));
            var update = ArgumentCaptor.forClass(Update.class);
            verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
            assertEquals("moi tieu de noi dung", setFields(update.getValue()).getString("search_text"), status.name());
        }
    }
    @Test void editingAnApprovedPostLeavesSearchTextUntouched() {
        owned(CommunityModerationStatus.APPROVED);
        service.editPost("post", new EditPostRequest("kubernetes", "kubernetes", null, CommunityBodyFormat.PLAIN));
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        assertFalse(setFields(update.getValue()).containsKey("search_text"));
        assertTrue(setFields(update.getValue()).containsKey("pending_revision"));
    }
    @Test void approvingARevisionWritesSearchTextFromTheRevision() {
        login("admin", "ADMIN");
        var p = owned(CommunityModerationStatus.APPROVED);
        var revision = new CommunityPendingRevision();
        revision.setTitle("Kubernetes cơ bản"); revision.setBody("<p>Pod</p>"); revision.setBodyFormat(CommunityBodyFormat.HTML);
        revision.setSubmittedAt(SUBMITTED.plusMinutes(1)); revision.setStatus(CommunityModerationStatus.PENDING);
        p.setPendingRevision(revision);
        moderation.approve("post", SUBMITTED.plusMinutes(1));
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        assertEquals("kubernetes co ban pod", setFields(update.getValue()).getString("search_text"));
    }

    // ---- 1.2 query ----
    Document searchQuery(String q) {
        service.feed(null, null, "recent", q, 1, 20);
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(CommunityPost.class));
        return query.getValue().getQueryObject();
    }
    @SuppressWarnings("unchecked")
    List<String> regexes(Document fields) {
        var all = (List<Document>) fields.get("$and");
        return all.stream().map(d -> d.get("searchText").toString()).toList();
    }
    @Test void everyTermMustMatchAndIsQuotedAsALiteral() {
        var fields = searchQuery("Lập trình");
        assertEquals(2, regexes(fields).size());
        assertTrue(regexes(fields).get(0).contains("lap") && regexes(fields).get(1).contains("trinh"));
        assertEquals(new Document("$ne", true), fields.get("hidden"));
        assertEquals(false, fields.get("deleted"));
        assertNotNull(fields.get("moderationStatus"));
    }
    @Test void specialCharactersAreEscapedNotInterpreted() {
        var patterns = regexes(searchQuery("c++ (array"));
        assertTrue(patterns.get(0).startsWith("\\Q") && patterns.get(0).contains("c++"));
        assertTrue(patterns.get(1).startsWith("\\Q") && patterns.get(1).contains("(array"));
    }
    @Test void searchCombinesWithTopicTypeAndStillPaginates() {
        service.feed("topic", CommunityPostType.QUESTION, "replies", "java", 3, 10);
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(CommunityPost.class));
        var fields = query.getValue().getQueryObject();
        assertEquals("topic", fields.get("topicId"));
        assertEquals(CommunityPostType.QUESTION, fields.get("postType"));
        assertNotNull(fields.get("$and"));
        assertEquals(20, query.getValue().getSkip());
        assertEquals(10, query.getValue().getLimit());
    }
    @Test void blankOrAbsentQueryMeansTheNormalFeed() {
        for (String q : new String[]{null, "", "   "}) {
            reset(mongo);
            when(mongo.count(any(Query.class), eq(CommunityPost.class))).thenReturn(0L);
            when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of());
            assertNull(searchQuery(q).get("$and"));
        }
    }
    @Test void queriesOutsideTwoToHundredCharactersAreRejected() {
        for (String q : new String[]{"a", " a ", "x".repeat(101)}) {
            var error = assertThrows(AppException.class, () -> service.feed(null, null, "recent", q, 1, 20));
            assertEquals(ErrorCode.METHOD_ARGUMENT_NOT_VALID, error.getErrorCode());
        }
        verify(mongo, never()).find(any(Query.class), eq(CommunityPost.class));
        assertDoesNotThrow(() -> service.feed(null, null, "recent", "x".repeat(100), 1, 20));
    }
    @Test void searchStillOnlyLooksAtPublicPosts() {
        var fields = searchQuery("java");
        assertEquals(false, fields.get("deleted"));
        assertEquals(new Document("$ne", true), fields.get("hidden"));
        assertEquals(new Document("$in", Arrays.asList(CommunityModerationStatus.APPROVED, null)), fields.get("moderationStatus"));
    }

    // ---- 1.3 reindex ----
    @Test void reindexFillsOnlyMissingPostsAndIsAuditedThenIsANoOpWhenRepeated() {
        login("admin", "ADMIN");
        CommunityPost a = post("a", "Học Java", "nội dung");
        CommunityPost b = post("b", "Spring", "<p>Boot</p>");
        b.setBodyFormat(CommunityBodyFormat.HTML);
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of(a, b)).thenReturn(List.of());
        var result = moderation.reindexSearch();
        assertEquals(2, result.updated());
        var updates = ArgumentCaptor.forClass(Update.class);
        var queries = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).updateFirst(queries.capture(), updates.capture(), eq(CommunityPost.class));
        assertEquals("hoc java noi dung", setFields(updates.getAllValues().get(0)).getString("search_text"));
        assertEquals("spring boot", setFields(updates.getAllValues().get(1)).getString("search_text"));
        // Writes are conditional on the field still being absent so a concurrent edit is never overwritten.
        assertEquals(new Document("$exists", false), queries.getAllValues().get(0).getQueryObject().get("searchText"));
        verify(audit).writeTarget(anyString(), eq("admin"), eq("COMMUNITY_SEARCH"), anyString(),
                eq("COMMUNITY_SEARCH_REINDEX"), any(), eq(Map.of("updated", 2L)));

        reset(mongo, audit);
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of());
        assertEquals(0, moderation.reindexSearch().updated());
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }
    @Test void reindexDoesNotLoopWhenNothingCanBeUpdated() {
        login("admin", "ADMIN");
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of(post("a", "T", "B")));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class)))
                .thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertEquals(0, moderation.reindexSearch().updated());
        verify(mongo, times(1)).find(any(Query.class), eq(CommunityPost.class));
    }
    CommunityPost post(String id, String title, String body) {
        var p = new CommunityPost(); p.setId(id); p.setTitle(title); p.setBody(body); p.setBodyFormat(CommunityBodyFormat.PLAIN);
        return p;
    }
}
