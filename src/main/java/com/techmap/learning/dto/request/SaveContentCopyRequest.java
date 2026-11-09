package com.techmap.learning.dto.request;

import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.enums.QuestionType;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Editable content fields accepted when a teacher materializes a local working copy. */
public record SaveContentCopyRequest(
        @NotNull RoadmapActivityAttachment.AssetType type,
        @NotBlank @Size(max = 100) String sourceAssetId,
        @NotBlank @Size(max = 100) String requestId,
        @NotBlank @Size(max = 255) String title,
        @Size(max = 2000) String description,
        EAssignmentType assignmentType,
        Integer durationMinutes,
        Integer maxAttempts,
        @Valid List<QuestionCopy> questions,
        @Valid List<FlashcardCopy> cards) {

    public record QuestionCopy(
            @NotBlank @Size(max = 4000) String questionText,
            @NotNull QuestionType questionType,
            @Size(max = 4000) String codeSnippet,
            @Size(max = 2000) String imageUrl,
            @Size(max = 4000) String explanation,
            @NotBlank @Size(max = 2000) String correctAnswer,
            @NotNull Integer points,
            @Valid @Size(max = 8) List<@Valid OptionCopy> options) { }

    public record OptionCopy(
            @NotBlank @Size(max = 2000) String optionText,
            @Size(max = 500) String imageUrl,
            @NotNull Boolean isCorrect,
            @NotNull Integer orderIndex) { }

    public record FlashcardCopy(
            @NotBlank @Size(max = 4000) String frontContent,
            @NotBlank @Size(max = 4000) String backContent,
            @Size(max = 1000) String hint) { }
}
