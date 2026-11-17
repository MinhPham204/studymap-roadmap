package com.techmap.roadmap.grpc.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.memap.grpc.roadmap.CanAccessCommunityFileRequest;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.community.CommunityFileAccess;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

/** gRPC contract of CanAccessCommunityFile: the answer maps through and every failure is a verified=false deny. */
class RoadmapGrpcCommunityFileTest {
    private final CommunityFileAccess access = mock(CommunityFileAccess.class);
    private final RoadmapGrpcService service = new RoadmapGrpcService(mock(RoadMapRepository.class),
            mock(MongoTemplate.class), mock(ClassRoadmapAllocationService.class), new ObjectMapper());

    private static class Capture implements StreamObserver<CanAccessRoadmapFileResponse> {
        final List<CanAccessRoadmapFileResponse> responses = new ArrayList<>();
        boolean completed; Throwable error;
        public void onNext(CanAccessRoadmapFileResponse value) { responses.add(value); }
        public void onError(Throwable t) { error = t; }
        public void onCompleted() { completed = true; }
    }
    private Capture ask(String file, String user) {
        var out = new Capture();
        service.canAccessCommunityFile(CanAccessCommunityFileRequest.newBuilder().setFileId(file).setUserId(user).build(), out);
        return out;
    }

    @Test void allowedAnswerIsVerifiedAndScopedToCommunity() {
        service.setCommunityFiles(access);
        when(access.canAccess("f1", "u1", false)).thenReturn(true);
        var out = ask("f1", "u1");
        assertThat(out.completed).isTrue();
        assertThat(out.responses).hasSize(1);
        assertThat(out.responses.get(0).getAllowed()).isTrue();
        assertThat(out.responses.get(0).getVerified()).isTrue();
        assertThat(out.responses.get(0).getScope()).isEqualTo("COMMUNITY");
    }
    @Test void deniedAnswerIsStillVerified() {
        service.setCommunityFiles(access);
        when(access.canAccess("f1", "", false)).thenReturn(false);
        var response = ask("f1", "").responses.get(0);
        assertThat(response.getAllowed()).isFalse();
        assertThat(response.getVerified()).isTrue();
    }
    @Test void aFailureDeniesWithoutVerification() {
        service.setCommunityFiles(access);
        when(access.canAccess("f1", "u1", false)).thenThrow(new IllegalStateException("mongo down"));
        var out = ask("f1", "u1");
        assertThat(out.error).isNull();
        assertThat(out.completed).isTrue();
        assertThat(out.responses.get(0).getAllowed()).isFalse();
        assertThat(out.responses.get(0).getVerified()).isFalse();
    }
    @Test void aMissingCommunityBeanFailsClosed() {
        var response = ask("f1", "u1").responses.get(0);
        assertThat(response.getAllowed()).isFalse();
        assertThat(response.getVerified()).isFalse();
    }
}
