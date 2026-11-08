package com.techmap.learning.mylearning;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.techmap.learning.mylearning.MyLearningDtos.*;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.repository.impl.RoadmapNoteRepository;
import com.techmap.shared.exception.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class MyLearningReadTest {
    MyLearningAccess access=mock(MyLearningAccess.class);
    MongoTemplate mongo=mock(MongoTemplate.class);
    RoadmapNoteRepository legacy=mock(RoadmapNoteRepository.class);
    MyLearningItemRepository items=mock(MyLearningItemRepository.class);
    MyLearningService service=new MyLearningService(access,mongo,items,legacy);
    MyLearningItem item;
    Node node=Node.builder().nodeId("n").label("Node").resources(List.of(ResourceNode.builder().title("Docs").url("https://docs").build())).build();
    @BeforeEach void setup(){
        item=new MyLearningItem();item.setId("item");item.setUserId("u");item.setRoadmapId("r");item.setNodeId("n");item.setTargetType(MyLearningTargetType.NODE);item.setSourcePublishEventId("v1");item.setNote("Private");item.setRoadmapName("Saved name");
        when(mongo.count(any(Query.class),eq(MyLearningItem.class))).thenReturn(1L);
        when(mongo.find(any(Query.class),eq(MyLearningItem.class))).thenReturn(List.of(item));
        source("v1",List.of(node));when(access.node(any(),eq("n"))).thenReturn(node);
    }
    void source(String event,List<Node> nodes){when(access.load("u","r",null)).thenReturn(new MyLearningAccess.Source(RoadmapPublishedResponse.builder().publishEventId(event).nodes(nodes).build(),null));}
    MyLearningSourceStatus status(){return service.list("u",Filter.ALL,null,1,20).getData().getFirst().sourceStatus();}
    @Test void availableAndChanged(){assertEquals(MyLearningSourceStatus.AVAILABLE,status());source("v2",List.of(node));assertEquals(MyLearningSourceStatus.CHANGED,status());}
    @Test void removedNode(){source("v2",List.of());assertEquals(MyLearningSourceStatus.NODE_REMOVED,status());}
    @Test void removedResourceIsChanged(){item.setTargetType(MyLearningTargetType.RESOURCE);item.setResourceUrl("https://removed");assertEquals(MyLearningSourceStatus.CHANGED,status());}
    @Test void deniedSourceKeepsOnlySavedMetadata(){when(access.load("u","r",null)).thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));var result=service.list("u",Filter.ALL,null,1,20).getData().getFirst();assertEquals(MyLearningSourceStatus.ACCESS_LOST,result.sourceStatus());assertEquals("Saved name",result.roadmapName());assertEquals("Private",result.note());assertTrue(Arrays.stream(ItemView.class.getRecordComponents()).noneMatch(c->c.getName().equals("userId")||c.getName().equals("content")));}
    @Test void unavailableRoadmapOrPublished(){for(var code:List.of(ErrorCode.ROADMAP_NOT_EXISTED,ErrorCode.ROADMAP_VERSION_NOT_FOUND)){doThrow(new AppException(code)).when(access).load("u","r",null);assertEquals(MyLearningSourceStatus.ROADMAP_UNAVAILABLE,status());}}
    @Test void searchIsQuotedAndAlwaysScopedToUser(){service.list("u",Filter.NEEDS_REVIEW,".*",1,500);var query=org.mockito.ArgumentCaptor.forClass(Query.class);verify(mongo).find(query.capture(),eq(MyLearningItem.class));var doc=query.getValue().getQueryObject();assertEquals("u",doc.getString("user_id"));assertEquals(true,doc.get("needs_review"));assertEquals(50,query.getValue().getLimit());assertTrue(doc.toString().contains("\\Q.*\\E"));}
    @Test void longSearchRejected(){assertEquals(ErrorCode.METHOD_ARGUMENT_NOT_VALID,assertThrows(AppException.class,()->service.list("u",Filter.ALL,"x".repeat(101),1,20)).getErrorCode());verifyNoInteractions(mongo);}
    @Test void sourceCacheIsPerRoadmapAllocation(){when(mongo.find(any(Query.class),eq(MyLearningItem.class))).thenReturn(List.of(item,item));service.list("u",Filter.ALL,null,1,20);verify(access,times(1)).load("u","r",null);}
    @Test void failedRoadmapDoesNotBreakOtherItems(){var other=new MyLearningItem();other.setId("other");other.setRoadmapId("missing");when(access.load("u","missing",null)).thenThrow(new AppException(ErrorCode.ROADMAP_NOT_EXISTED));when(mongo.find(any(Query.class),eq(MyLearningItem.class))).thenReturn(List.of(item,other));var result=service.list("u",Filter.ALL,null,1,20);assertEquals(MyLearningSourceStatus.AVAILABLE,result.getData().get(0).sourceStatus());assertEquals(MyLearningSourceStatus.ROADMAP_UNAVAILABLE,result.getData().get(1).sourceStatus());}
    @Test void nodeStateQueryIncludesUserAndAllocation(){service.nodeState("u","r","n",null);var query=org.mockito.ArgumentCaptor.forClass(Query.class);verify(mongo).find(query.capture(),eq(MyLearningItem.class));assertEquals("u",query.getValue().getQueryObject().getString("user_id"));assertTrue(query.getValue().getQueryObject().containsKey("allocation_id"));}
    @Test void legacyOnlyReadsCurrentUser(){when(legacy.findAllByUserIdAndIsDeletedFalse(eq("u"),any())).thenAnswer(i->new PageImpl<>(List.of(),i.getArgument(1),0));assertEquals(0,service.legacyNotes("u",1,500).getTotalElements());verify(legacy).findAllByUserIdAndIsDeletedFalse(eq("u"),argThat(p->p.getPageSize()==50));}

    @Test void nodeStateReadsPersonalNodeThroughRepository(){
        String id=MyLearningItemId.of("u","r","n",MyLearningTargetType.NODE,null,null);
        when(items.findByIdAndUserId(id,"u")).thenReturn(Optional.of(item));
        assertEquals("Private",service.nodeState("u","r","n",null).item().note());verify(items).findByIdAndUserId(id,"u");
    }
}
