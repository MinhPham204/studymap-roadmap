package com.techmap.learning.mylearning;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.techmap.learning.mylearning.MyLearningDtos.*;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.*;
import com.techmap.shared.exception.*;
import java.time.LocalDateTime;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;

class MyLearningServiceTest {
    MyLearningAccess access=mock(MyLearningAccess.class);
    MongoTemplate mongo=mock(MongoTemplate.class);
    MyLearningItemRepository items=mock(MyLearningItemRepository.class);
    MyLearningService service=new MyLearningService(access,mongo,items,mock(com.techmap.roadmap.repository.impl.RoadmapNoteRepository.class));
    Map<String,MyLearningItem> stored=new HashMap<>();
    Node node=Node.builder().nodeId("n").label("Node").resources(List.of(ResourceNode.builder().title("Docs").url("https://docs").build())).build();
    @BeforeEach void setup() {
        when(access.load(anyString(),eq("r"),any())).thenReturn(new MyLearningAccess.Source(RoadmapPublishedResponse.builder().name("Roadmap").publishEventId("v1").nodes(List.of(node)).build(),null));
        when(access.node(any(),eq("n"))).thenReturn(node);
        when(mongo.findAndModify(any(Query.class),any(Update.class),any(FindAndModifyOptions.class),eq(MyLearningItem.class))).thenAnswer(i->{
            var q=((Query)i.getArgument(0)).getQueryObject();String id=q.getString("id");
            var update=((Update)i.getArgument(1)).getUpdateObject();boolean insert=!stored.containsKey(id);
            var item=stored.computeIfAbsent(id,k->{var value=new MyLearningItem();value.setId(k);return value;});
            if(insert)apply(item,(Document)update.get("$setOnInsert"));apply(item,(Document)update.get("$set"));return item;
        });
        when(items.findByIdAndUserId(anyString(),anyString())).thenAnswer(i->Optional.ofNullable(stored.get(i.getArgument(0))).filter(v->Objects.equals(v.getUserId(),i.getArgument(1))));
        when(mongo.findAndRemove(any(Query.class),eq(MyLearningItem.class))).thenAnswer(i->{
            var q=((Query)i.getArgument(0)).getQueryObject();var item=stored.get(q.getString("id"));
            if(item==null||q.containsKey("user_id")&&!Objects.equals(item.getUserId(),q.getString("user_id")))return null;
            if(q.containsKey("bookmarked")&&(Boolean.TRUE.equals(item.getBookmarked())||Boolean.TRUE.equals(item.getNeedsReview())||!item.getNote().isEmpty()))return null;
            return stored.remove(item.getId());
        });
    }
    void apply(MyLearningItem i,Document d){if(d==null)return;d.forEach((k,v)->{switch(k){
        case "user_id"->i.setUserId((String)v);case "roadmap_id"->i.setRoadmapId((String)v);case "node_id"->i.setNodeId((String)v);
        case "target_type"->i.setTargetType((MyLearningTargetType)v);case "resource_url"->i.setResourceUrl((String)v);case "resource_title"->i.setResourceTitle((String)v);
        case "allocation_id"->i.setAllocationId((String)v);case "class_id"->i.setClassId((String)v);case "roadmap_name"->i.setRoadmapName((String)v);case "node_label"->i.setNodeLabel((String)v);
        case "source_publish_event_id"->i.setSourcePublishEventId((String)v);case "bookmarked"->i.setBookmarked((Boolean)v);case "needs_review"->i.setNeedsReview((Boolean)v);case "note"->i.setNote((String)v);case "updated_at"->i.setUpdatedAt((LocalDateTime)v);default->{}
    }});}
    SaveRequest request(Boolean bookmark,Boolean review,String note){return new SaveRequest("r","n",null,null,bookmark,review,note);}
    @Test void startUsesStableUserRoadmapKeyAndChecksAccess() {
        service.startRoadmap("u", "r"); service.startRoadmap("u", "r");
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).upsert(query.capture(), any(Update.class), eq("PersonalLearningRoadmap"));
        assertEquals(query.getAllValues().get(0).getQueryObject(), query.getAllValues().get(1).getQueryObject());
        verify(access, times(2)).load("u", "r", null);
    }
    @Test void allocationStartUsesIndependentStableIdentityAndChecksLearnerAccess() {
        service.startRoadmap("u", "r", "a1"); service.startRoadmap("u", "r", "a1");
        var queries = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).upsert(queries.capture(), any(Update.class), eq("PersonalLearningRoadmap"));
        assertEquals(queries.getAllValues().get(0).getQueryObject(), queries.getAllValues().get(1).getQueryObject());
        assertNotEquals(MyLearningItemId.of("u", "r", "", MyLearningTargetType.NODE, null, null),
                MyLearningItemId.of("u", "r", "", MyLearningTargetType.NODE, null, "a1"));
        verify(access, times(2)).load("u", "r", "a1");
    }
    @Test void racingAllocationStartIsIdempotentWhenTheOtherRequestWinsInsert() {
        when(mongo.upsert(any(Query.class), any(Update.class), eq("PersonalLearningRoadmap")))
                .thenThrow(new org.springframework.dao.DuplicateKeyException("concurrent insert"));
        when(mongo.exists(any(Query.class), eq("PersonalLearningRoadmap"))).thenReturn(true);
        assertDoesNotThrow(() -> service.startRoadmap("u", "r", "a1"));
    }
    @Test void legacyProgressDoesNotImplyThatLearningWasStarted() {
        when(mongo.exists(any(Query.class), eq("PersonalLearningRoadmap"))).thenReturn(false);
        assertFalse(service.hasStartedRoadmap("u", "r"));
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).exists(query.capture(), eq("PersonalLearningRoadmap"));
        assertEquals("u", query.getValue().getQueryObject().getString("userId"));
        verify(access).load("u", "r", null);
    }
    @Test void deniedStartDoesNotWrite() {
        when(access.load("u", "private", null)).thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        assertThrows(AppException.class, () -> service.startRoadmap("u", "private"));
        verify(mongo, never()).upsert(any(Query.class), any(Update.class), eq("PersonalLearningRoadmap"));
    }
    @Test void emptyPublishedGraphCanStillBeStartedWithoutInventingProgressRows() {
        when(access.load("u", "empty", null)).thenReturn(new MyLearningAccess.Source(
                RoadmapPublishedResponse.builder().name("Empty").nodes(List.of()).build(), null));
        service.startRoadmap("u", "empty");
        verify(mongo).upsert(any(Query.class), any(Update.class), eq("PersonalLearningRoadmap"));
    }
    @Test void unavailableRoadmapHidesPrivateMetadata() {
        when(mongo.find(any(Query.class), eq(Document.class), eq("PersonalLearningRoadmap")))
                .thenReturn(List.of(new Document("_id", "marker").append("roadmapId", "private")));
        when(access.load("u", "private", null)).thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        var result = service.learningRoadmaps("u");
        assertEquals(1, result.size()); assertFalse(result.get(0).available());
        assertNull(result.get(0).roadmapId()); assertNull(result.get(0).name());
    }
    @Test void availableRoadmapIncludesPublishedCategoryAndAuthorizedThumbnail() {
        var published = RoadmapPublishedResponse.builder().name("Roadmap").nodes(List.of(node))
                .category(com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse.builder().name("Science").build()).build();
        when(access.load("u", "r", null)).thenReturn(new MyLearningAccess.Source(published, null, "/roadmap-cover.png"));
        when(mongo.find(any(Query.class), eq(Document.class), eq("PersonalLearningRoadmap")))
                .thenReturn(List.of(new Document("_id", "marker").append("roadmapId", "r")));
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        var item = service.learningRoadmaps("u").get(0);
        assertEquals("/roadmap-cover.png", item.imageUrl());
        assertEquals("Science", item.categoryName());
    }
    @Test void classRoadmapsExposePerAllocationStartAndProgress() {
        var published = RoadmapPublishedResponse.builder().name("Roadmap").nodes(List.of(node)).build();
        when(access.load("u", "r", "a1")).thenReturn(new MyLearningAccess.Source(published, "c", "/cover.png"));
        when(access.classRoadmaps("u")).thenReturn(List.of(com.techmap.roadmap.dto.response.roadmap.RoadmapResponse.builder()
                .id("r").allocationId("a1").classId("c").className("Biology").name("Roadmap")
                .progress(com.techmap.roadmap.dto.response.roadmap.RoadmapProgressResponse.builder().done(2).total(5).build()).build()));
        when(mongo.exists(any(Query.class), eq("PersonalLearningRoadmap"))).thenReturn(true);
        var item = service.classLearningRoadmaps("u").get(0);
        assertEquals("a1", item.allocationId()); assertTrue(item.started());
        assertEquals("Biology", item.className()); assertEquals(2, item.completedNodes()); assertEquals(5, item.totalNodes());
    }
    @Test void marksRemainIndependent(){var first=service.saveState("u",request(true,null,null));var next=service.saveState("u",request(null,null,"My note"));assertEquals(first.id(),next.id());assertTrue(next.bookmarked());assertEquals("My note",next.note());assertFalse(next.needsReview());}
    @Test void updateContainsOnlySentFlagsAndExplicitDates(){service.saveState("u",request(true,null,null));var captor=org.mockito.ArgumentCaptor.forClass(Update.class);verify(mongo).findAndModify(any(Query.class),captor.capture(),any(FindAndModifyOptions.class),eq(MyLearningItem.class));var update=captor.getValue().getUpdateObject();assertEquals(Set.of("bookmarked","updated_at"),((Document)update.get("$set")).keySet());assertTrue(((Document)update.get("$setOnInsert")).containsKey("created_at"));assertFalse(((Document)update.get("$setOnInsert")).containsKey("bookmarked"));}
    @Test void resourceBelongsToPublishedNode(){var resource=service.saveState("u",new SaveRequest("r","n"," https://docs ",null,true,null,null));assertEquals(MyLearningTargetType.RESOURCE,resource.targetType());assertEquals("Docs",resource.resourceTitle());var nodeItem=service.saveState("u",request(true,null,null));assertNotEquals(resource.id(),nodeItem.id());}
    @Test void unknownResourceRejected(){assertEquals(ErrorCode.RESOURCE_NOT_FOUND,assertThrows(AppException.class,()->service.saveState("u",new SaveRequest("r","n","https://private",null,true,null,null))).getErrorCode());verify(mongo,never()).findAndModify(any(),any(),any(),eq(MyLearningItem.class));}
    @Test void allocationsHaveDifferentIds(){var a=service.saveState("u",new SaveRequest("r","n",null,"a",true,null,null));var b=service.saveState("u",new SaveRequest("r","n",null,"b",true,null,null));assertNotEquals(a.id(),b.id());assertNotEquals(a.id(),service.saveState("u",request(true,null,null)).id());}
    @Test void clearingLastMarkRemovesDocument(){var item=service.saveState("u",request(true,null,"Note"));assertNull(service.saveState("u",request(false,false,"")));assertFalse(stored.containsKey(item.id()));}
    @Test void otherUserCannotDeleteDirectId(){var item=service.saveState("student",request(true,null,"Private"));assertEquals(ErrorCode.RESOURCE_NOT_FOUND,assertThrows(AppException.class,()->service.deleteItem("teacher",item.id())).getErrorCode());assertEquals("Private",stored.get(item.id()).getNote());var query=org.mockito.ArgumentCaptor.forClass(Query.class);verify(mongo).findAndRemove(query.capture(),eq(MyLearningItem.class));assertEquals("teacher",query.getValue().getQueryObject().getString("user_id"));}
    @Test void ownerDeletesOwnItem(){var item=service.saveState("u",request(true,null,null));service.deleteItem("u",item.id());assertFalse(stored.containsKey(item.id()));}

    @Test void needsReviewOnlyTouchesPersonalItems() {
        var result=service.saveState("u",request(true,true,"Note"));assertTrue(result.needsReview());
        assertEquals(Set.of(MyLearningAccess.class,MongoTemplate.class,MyLearningItemRepository.class,com.techmap.roadmap.repository.impl.RoadmapNoteRepository.class),Set.of(MyLearningService.class.getDeclaredConstructors()[0].getParameterTypes()));
        for(var invocation:mockingDetails(mongo).getInvocations())for(var argument:invocation.getArguments())if(argument instanceof Class<?> type)assertEquals(MyLearningItem.class,type);
    }
}
