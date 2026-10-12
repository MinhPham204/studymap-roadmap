package com.techmap.roadmap.dto.response.interaction;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ReactionResponse {
  String id;
  String userId;
  String roadmapId;
  String commentId;
  String content;
  Boolean isDeleted;
  UserProfileInfo actorProfile;
  Date createdDate;
  Date updatedDate;
}
