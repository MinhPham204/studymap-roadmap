package com.techmap.learning.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record QuizContentResponse(QuizDetailResponse quiz, List<QuestionResponse> questions) { }
