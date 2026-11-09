package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.CreateQuizRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateAndReplaceDraftQuizRequest(
        @NotBlank @Size(max = 100) String requestId,
        @NotBlank String expectedAssetId,
        @NotBlank String expectedCheckpointId,
        @NotNull @PositiveOrZero Long expectedCheckpointSequence,
        @NotBlank String expectedNodeId,
        @NotNull @Valid CreateQuizRequest quiz,
        @NotEmpty @Valid List<CreateQuestionRequest> questions) { }
