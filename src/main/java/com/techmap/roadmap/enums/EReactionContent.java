package com.techmap.roadmap.enums;

public enum EReactionContent {
  LIKE("👍"),
    DISLIKE(""),
  LOVE("❤️"),
  HAHA("😂"),
  WOW("😮"),
  SAD("😢"),
  ANGRY("😡"),
  STAR("⭐");

  private final String emoji;

  EReactionContent(String emoji) {
    this.emoji = emoji;
  }

  public String getDisplayEmoji() {
    return emoji;
  }
}