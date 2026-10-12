package com.techmap.roadmap.dto.response.interaction;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CommentResponse {
        String id;
        String roadmapId;
        String nodeId;
        String replyTo;
        String userId;
        String content;
        long likeCount;
        long dislikeCount;
        String userReaction;
        UserProfileInfo authorProfile;
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<CommentResponse> replies;
        Date createdDate;
        Date updatedDate;
}