package com.techmap.roadmap.service.impl;

import com.memap.grpc.profile.UserProfileResponse;
import com.techmap.roadmap.dto.request.comment.CreateCommentRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Comment;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.repository.impl.CommentRepository;
import com.techmap.roadmap.repository.impl.ReactionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoadmapInteractionPublicAccessTest {
    private final CommentRepository comments = mock(CommentRepository.class);
    private final ReactionRepository reactions = mock(ReactionRepository.class);
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final IProfileGrpcClient profiles = mock(IProfileGrpcClient.class);
    private final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    private final RoadmapInteractionService service = new RoadmapInteractionService(comments, reactions, roadmaps, profiles, versions);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void learnerCanReadAndCommentOnPublishedNodeButCannotTargetDraftOnlyNode() {
        authenticate("student");
        RoadMap roadmap = roadmap(EAccessStatusRoadmap.PUBLIC, List.of(Node.builder().nodeId("draft-only").build()));
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").nodes(List.of(Node.builder().nodeId("published-node").build())).build());
        when(comments.findAllByRoadmapIdAndNodeIdAndReplyToIsNullAndIsDeletedFalse(eq("roadmap"), eq("published-node"), any()))
                .thenReturn(new PageImpl<>(List.of()));
        when(comments.save(any(Comment.class))).thenAnswer(invocation -> {
            Comment saved = invocation.getArgument(0);
            saved.setId("comment");
            return saved;
        });
        when(profiles.getUserProfile("student")).thenReturn(UserProfileResponse.newBuilder().setFound(false).build());

        assertThat(service.getNodeComments("roadmap", "published-node", 1, 10).getData()).isEmpty();
        assertThat(service.createNodeComment("roadmap", "published-node", new CreateCommentRequest(null, "Question"))
                .getNodeId()).isEqualTo("published-node");

        assertThatThrownBy(() -> service.getNodeComments("roadmap", "draft-only", 1, 10))
                .isInstanceOfSatisfying(AppException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NODE_NOT_EXISTED));
        verify(comments, never()).findAllByRoadmapIdAndNodeIdAndReplyToIsNullAndIsDeletedFalse(eq("roadmap"), eq("draft-only"), any());
    }

    @Test
    void publicVisibilityDoesNotGrantAccessToPrivateGroupRoadmap() {
        authenticate("student");
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap"))
                .thenReturn(Optional.of(roadmap(EAccessStatusRoadmap.GROUP, List.of(Node.builder().nodeId("node").build()))));

        assertThatThrownBy(() -> service.getNodeComments("roadmap", "node", 1, 10))
                .isInstanceOfSatisfying(AppException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CANNOT_ACCESS_RESOURCE));
        verify(versions, never()).getCurrent(any());
    }

    private static RoadMap roadmap(EAccessStatusRoadmap scope, List<Node> nodes) {
        RoadMap roadmap = new RoadMap();
        roadmap.setId("roadmap");
        roadmap.setOwnerId("owner");
        roadmap.setScope(scope);
        roadmap.setNodes(nodes);
        return roadmap;
    }

    private static void authenticate(String subject) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").claim("sub", subject).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));
    }
}
