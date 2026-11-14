package com.techmap.roadmap;

import com.techmap.learning.community.CommunityController;
import com.techmap.learning.community.CommunityPost;
import com.techmap.learning.community.CommunityPostRepository;
import com.techmap.learning.community.CommunityReplyRepository;
import com.techmap.learning.community.CommunityService;
import com.techmap.learning.community.CommunityTopicRepository;
import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real security chain + real service: guests may only GET Community, and never own anything. */
@WebMvcTest(CommunityController.class)
@Import({SecurityConfig.class, JwtAuthenticationEntryPoint.class, CommunityService.class})
class CommunityGuestSecurityTest {
    static final String[] ROOTS = {"/api/v1/community", "/learning/api/v1/community"};

    @Autowired MockMvc mvc;
    @MockBean CommunityTopicRepository topics;
    @MockBean CommunityPostRepository posts;
    @MockBean CommunityReplyRepository replies;
    @MockBean RoadMapRepository roadmaps;
    @MockBean MongoTemplate mongo;
    @MockBean com.techmap.learning.community.CommunityReactionRepository reactions;
    @MockBean com.techmap.learning.community.CommunityModerationService moderation;

    @BeforeEach void seedPost() {
        var p = new CommunityPost();
        p.setId("p1");
        p.setTopicId("t1");
        p.setAuthorId("author");
        p.setAuthorName("Author");
        p.setTitle("Title");
        p.setBody("Body");
        when(posts.findByIdAndDeletedFalse("p1")).thenReturn(Optional.of(p));
        when(topics.findByIdAndDeletedFalse("t1")).thenReturn(Optional.empty());
        when(replies.findByPostIdAndDeletedFalse(eq("p1"), any(Pageable.class))).thenReturn(Page.empty());
    }

    @Test void guestsReadTheFeedTopicsAndPostsOnBothPrefixes() throws Exception {
        for (String root : ROOTS) {
            mvc.perform(get(root + "/posts")).andExpect(status().isOk());
            mvc.perform(get(root + "/topics")).andExpect(status().isOk());
            mvc.perform(get(root + "/posts/p1")).andExpect(status().isOk());
            mvc.perform(get(root + "/posts/p1/replies")).andExpect(status().isOk());
        }
    }

    @Test void mineIsAlwaysFalseForGuests() throws Exception {
        for (String root : ROOTS)
            mvc.perform(get(root + "/posts/p1")).andExpect(status().isOk()).andExpect(jsonPath("$.result.mine").value(false));
    }

    @Test void theAuthorStillSeesMineOnTheirOwnPost() throws Exception {
        mvc.perform(get("/learning/api/v1/community/posts/p1").with(jwt().jwt(j -> j.subject("author"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.mine").value(true));
        mvc.perform(get("/learning/api/v1/community/posts/p1").with(jwt().jwt(j -> j.subject("someone-else"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.mine").value(false));
    }

    @Test void guestsCannotWrite() throws Exception {
        for (String root : ROOTS) {
            mvc.perform(post(root + "/topics").contentType("application/json").content("{\"name\":\"T\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(post(root + "/topics/t1/posts").contentType("application/json")
                    .content("{\"postType\":\"POST\",\"title\":\"T\",\"body\":\"B\"}")).andExpect(status().isUnauthorized());
            mvc.perform(put(root + "/posts/p1").contentType("application/json").content("{\"title\":\"T\",\"body\":\"B\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(delete(root + "/posts/p1")).andExpect(status().isUnauthorized());
            mvc.perform(post(root + "/posts/p1/replies").contentType("application/json").content("{\"body\":\"B\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(put(root + "/replies/r1").contentType("application/json").content("{\"body\":\"B\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(delete(root + "/replies/r1")).andExpect(status().isUnauthorized());
        }
    }

    @Test void guestsCannotLikeReportAcceptOrListTheirOwnPosts() throws Exception {
        for (String root : ROOTS) {
            mvc.perform(put(root + "/posts/p1/like")).andExpect(status().isUnauthorized());
            mvc.perform(delete(root + "/posts/p1/like")).andExpect(status().isUnauthorized());
            mvc.perform(put(root + "/replies/r1/like")).andExpect(status().isUnauthorized());
            mvc.perform(delete(root + "/replies/r1/like")).andExpect(status().isUnauthorized());
            mvc.perform(post(root + "/posts/p1/report").contentType("application/json").content("{\"reason\":\"SPAM\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(post(root + "/replies/r1/report").contentType("application/json").content("{\"reason\":\"SPAM\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(put(root + "/posts/p1/accepted-reply").contentType("application/json").content("{\"replyId\":\"r1\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(delete(root + "/posts/p1/accepted-reply")).andExpect(status().isUnauthorized());
            mvc.perform(get(root + "/posts/mine")).andExpect(status().isUnauthorized());
        }
    }

    @Test void otherPathsStillNeedAToken() throws Exception {
        mvc.perform(get("/learning/api/v1/my-learning/items")).andExpect(status().isUnauthorized());
        mvc.perform(get("/learning/api/v1/communityx/posts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/communityx")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/roadmap/private")).andExpect(status().isUnauthorized());
    }
}
