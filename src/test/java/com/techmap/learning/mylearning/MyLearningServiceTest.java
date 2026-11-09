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
