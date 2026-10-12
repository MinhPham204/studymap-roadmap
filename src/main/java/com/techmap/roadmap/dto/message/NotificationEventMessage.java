package com.techmap.roadmap.dto.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class NotificationEventMessage {
  private String templateKey;
  private String originService;
  private String receiverUserId;
  private String referenceType;
  private String referenceId;
  private Map<String, String> metadata;
}