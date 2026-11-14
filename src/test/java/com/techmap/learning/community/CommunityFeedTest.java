package com.techmap.learning.community;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import com.techmap.roadmap.repository.impl.RoadMapRepository;

class CommunityFeedTest {
    final CommunityTopicRepository topics=mock(CommunityTopicRepository.class);
    final MongoTemplate mongo=mock(MongoTemplate.class);
    final CommunityService service=new CommunityService(topics,mock(CommunityPostRepository.class),
            mock(CommunityReplyRepository.class),mock(RoadMapRepository.class),mongo,mock(CommunityReactionRepository.class));
    final List<CommunityPost> data=new ArrayList<>();
    @BeforeEach void setup() {
        var t=new CommunityTopic();t.setId("t");t.setName("Topic");
        var other=new CommunityTopic();other.setId("other");other.setName("Other");
        when(topics.findByIdAndDeletedFalse("t")).thenReturn(Optional.of(t));
        when(topics.findAllById(any())).thenReturn(List.of(t,other));
        add("a","t",CommunityPostType.POST,1,false,0);
        add("b","t",CommunityPostType.QUESTION,3,false,1);
        add("c","other",CommunityPostType.POST,3,false,1);
        add("d","t",CommunityPostType.QUESTION,99,true,2);
        when(mongo.count(any(Query.class),eq(CommunityPost.class))).thenAnswer(i->(long)filtered(i.getArgument(0)).size());
        when(mongo.find(any(Query.class),eq(CommunityPost.class))).thenAnswer(i->{
            Query q=i.getArgument(0);var values=new ArrayList<>(filtered(q));
            Comparator<CommunityPost> order=(x,y)->0;
            for(var e:q.getSortObject().entrySet()) {
                Comparator<CommunityPost> next=switch(e.getKey()) {
                    case "replyCount" -> Comparator.comparingLong(CommunityPost::getReplyCount);
                    case "createdAt" -> Comparator.comparing(CommunityPost::getCreatedAt);
                    case "id" -> Comparator.comparing(CommunityPost::getId);
                    default -> throw new AssertionError(e.getKey());
                };
                order=order.thenComparing(((Number)e.getValue()).intValue()<0?next.reversed():next);
            }
            values.sort(order);
            return values.stream().skip(q.getSkip()).limit(q.getLimit()).toList();
        });
    }
    void add(String id,String topic,CommunityPostType type,long count,boolean deleted,int day) {
        var p=new CommunityPost();p.setId(id);p.setTopicId(topic);p.setPostType(type);
        p.setReplyCount(count);p.setDeleted(deleted);p.setCreatedAt(LocalDateTime.of(2026,1,1,0,0).plusDays(day));data.add(p);
    }
    List<CommunityPost> filtered(Query q) {
        var fields=q.getQueryObject();
        return data.stream().filter(p->fields.entrySet().stream().allMatch(e->switch(e.getKey()) {
            case "deleted" -> Objects.equals(e.getValue(),p.getDeleted());
            case "topicId" -> Objects.equals(e.getValue(),p.getTopicId());
            case "postType" -> Objects.equals(e.getValue(),p.getPostType());
            case "hidden" -> { assertEquals(new org.bson.Document("$ne",true),e.getValue()); yield !p.hiddenByModerator(); }
            case "moderationStatus" -> {
                assertEquals(new org.bson.Document("$in",Arrays.asList(CommunityModerationStatus.APPROVED,null)),e.getValue());
                yield p.approved();
            }
            default -> throw new AssertionError(e.getKey());
        })).toList();
    }
    @Test void pendingRejectedAndHiddenPostsStayOutOfEveryListing() {
        add("e","t",CommunityPostType.POST,0,false,4);data.getLast().setModerationStatus(CommunityModerationStatus.PENDING);
        add("f","t",CommunityPostType.POST,0,false,5);data.getLast().setModerationStatus(CommunityModerationStatus.REJECTED);
        add("g","t",CommunityPostType.POST,0,false,6);data.getLast().setHidden(true);
        add("h","t",CommunityPostType.POST,0,false,7);data.getLast().setModerationStatus(CommunityModerationStatus.APPROVED);
        var ids=service.feed(null,null,"recent",1,50).getData().stream().map(CommunityDtos.PostView::id).toList();
        assertEquals(List.of("h","c","b","a"),ids);
        assertEquals(List.of("h","b","a"),service.listPosts("t",null,1,50).getData().stream().map(CommunityDtos.PostView::id).toList());
        assertEquals(4,service.feed(null,null,"recent",1,50).getTotalElements());
    }
    @Test void defaultsAllTopicsAndDeletedExcluded() {
        var page=service.feed(null,null,null,1,20);
        assertEquals(List.of("c","b","a"),page.getData().stream().map(CommunityDtos.PostView::id).toList());
        assertEquals(3,page.getTotalElements());
        assertEquals(List.of("Other","Topic","Topic"),page.getData().stream().map(CommunityDtos.PostView::topicName).toList());
        verify(topics,times(1)).findAllById(any());verify(topics,never()).findByIdAndDeletedFalse(any());
    }
    @Test void filtersAndCountAgree() {
        var page=service.feed("t",CommunityPostType.QUESTION,"recent",1,1);
        assertEquals(1,page.getTotalElements());assertEquals("b",page.getData().getFirst().id());
    }
    @Test void bothSortsHaveStablePagesAndTieBreakers() {
        add("z","other",CommunityPostType.POST,0,false,3);
        for(String sort:List.of("recent","replies")) {
            List<String> ids=new ArrayList<>();
            for(int page=1;page<=4;page++) ids.add(service.feed("",null,sort,page,1).getData().getFirst().id());
            assertEquals(sort.equals("recent")?List.of("z","c","b","a"):List.of("c","b","a","z"),ids);
            assertEquals(4,new HashSet<>(ids).size());
        }
    }
    @Test void missingOrDeletedTopicNameIsNull() {
        var deleted=new CommunityTopic();deleted.setId("t");deleted.setName("Hidden");deleted.setDeleted(true);
        when(topics.findAllById(any())).thenReturn(List.of(deleted));
        assertTrue(service.feed(null,null,"",1,20).getData().stream().allMatch(p->p.topicName()==null));
    }
}
