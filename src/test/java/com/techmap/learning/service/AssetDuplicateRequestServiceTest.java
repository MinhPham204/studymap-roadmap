package com.techmap.learning.service;

import com.techmap.learning.entity.LearningAssetDuplicateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssetDuplicateRequestServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final AssetDuplicateRequestService service = new AssetDuplicateRequestService(mongo);

    @Test
    void replaysCompletedRequestForTheSameActorAndPayload() {
        var first = service.reserve("QUIZ", "source", "teacher", "Copy", "request-1");
        LearningAssetDuplicateRequest stored = LearningAssetDuplicateRequest.builder().id(first.id())
                .assetType("QUIZ").sourceAssetId("source").actorId("teacher").title("Copy")
                .status("COMPLETED").assetId("copy-1").build();
        doThrow(new DuplicateKeyException("duplicate")).when(mongo).insert(any(LearningAssetDuplicateRequest.class));
        when(mongo.findById(first.id(), LearningAssetDuplicateRequest.class)).thenReturn(stored);

        var retry = service.reserve("QUIZ", "source", "teacher", "Copy", "request-1");

        assertThat(retry.isReplay()).isTrue();
        assertThat(retry.existingAssetId()).isEqualTo("copy-1");
    }

    @Test
    void rejectsRequestIdReusedWithDifferentAssetPayload() {
        var first = service.reserve("ASSIGNMENT", "source", "teacher", "Copy one", "request-2");
        LearningAssetDuplicateRequest stored = LearningAssetDuplicateRequest.builder().id(first.id())
                .assetType("ASSIGNMENT").sourceAssetId("source").actorId("teacher").title("Copy one")
                .status("COMPLETED").assetId("copy-2").build();
        doThrow(new DuplicateKeyException("duplicate")).when(mongo).insert(any(LearningAssetDuplicateRequest.class));
        when(mongo.findById(first.id(), LearningAssetDuplicateRequest.class)).thenReturn(stored);

        assertThatThrownBy(() -> service.reserve("ASSIGNMENT", "source", "teacher", "Copy two", "request-2"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void replaysSaveCopyWhenTheRequestIdAndEditedPayloadHashMatch() {
        var first = service.reserve("QUIZ", "source", "teacher", "Edited copy", "save-1", "hash-a");
        LearningAssetDuplicateRequest stored = LearningAssetDuplicateRequest.builder().id(first.id())
                .assetType("QUIZ").sourceAssetId("source").actorId("teacher").title("Edited copy")
                .payloadHash("hash-a").status("COMPLETED").assetId("quiz-copy").build();
        doThrow(new DuplicateKeyException("duplicate")).when(mongo).insert(any(LearningAssetDuplicateRequest.class));
        when(mongo.findById(first.id(), LearningAssetDuplicateRequest.class)).thenReturn(stored);

        var retry = service.reserve("QUIZ", "source", "teacher", "Edited copy", "save-1", "hash-a");

        assertThat(retry.isReplay()).isTrue();
        assertThat(retry.existingAssetId()).isEqualTo("quiz-copy");
    }

    @Test
    void rejectsSaveCopyRequestIdReusedWithEditedPayload() {
        var first = service.reserve("QUIZ", "source", "teacher", "Edited copy", "save-2", "hash-a");
        LearningAssetDuplicateRequest stored = LearningAssetDuplicateRequest.builder().id(first.id())
                .assetType("QUIZ").sourceAssetId("source").actorId("teacher").title("Edited copy")
                .payloadHash("hash-a").status("COMPLETED").assetId("quiz-copy").build();
        doThrow(new DuplicateKeyException("duplicate")).when(mongo).insert(any(LearningAssetDuplicateRequest.class));
        when(mongo.findById(first.id(), LearningAssetDuplicateRequest.class)).thenReturn(stored);

        assertThatThrownBy(() -> service.reserve("QUIZ", "source", "teacher", "Edited copy", "save-2", "hash-b"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
    }
}
