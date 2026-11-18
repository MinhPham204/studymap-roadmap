package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.service.impl.VideoQuizGateService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClassPositionVideoGateTest {
    @Test void sameQuizPositionsKeepTheirOwnVideoRequirements() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        var current = new RoadmapPublishedCurrent();
        current.setNodes(List.of());
        current.setAttachments(List.of(
                RoadmapActivityAttachment.builder().logicalActivityId("free-position").assetId("quiz")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).requiredVideoResourceIds(List.of()).build(),
                RoadmapActivityAttachment.builder().logicalActivityId("gated-position").assetId("quiz")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).requiredVideoResourceIds(List.of("missing-video")).build()));
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(current);
        var service = new VideoQuizGateService(mongo, mock(IStorageGrpcClient.class), mock(ClassRoadmapAllocationService.class));
        assertThat(service.requirements("roadmap", "quiz", "allocation", "free-position")).isEmpty();
        assertThatThrownBy(() -> service.requirements("roadmap", "quiz", "allocation", "gated-position"))
                .isInstanceOf(VideoQuizGateService.UnusableConfiguredVideo.class);
    }
}
