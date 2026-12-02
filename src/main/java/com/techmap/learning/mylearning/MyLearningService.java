package com.techmap.learning.mylearning;

import static com.techmap.learning.mylearning.MyLearningDtos.*;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.regex.Pattern;
import java.util.function.Function;
import org.springframework.data.domain.*;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.repository.impl.RoadmapNoteRepository;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MyLearningService {
    private final MyLearningAccess access;
    private final MongoTemplate mongo;
    private final MyLearningItemRepository items;
    private final RoadmapNoteRepository legacy;

    private String optional(String value) {return value==null||value.isBlank()?null:value.trim();}
    private Query owned(String id,String user) {return Query.query(Criteria.where("id").is(id).and("user_id").is(user));}
    private String learningRoadmapId(String user, String roadmapId) {
        return MyLearningItemId.of(user, roadmapId, "", MyLearningTargetType.NODE, null, null);
    }
    private String learningRoadmapId(String user, String roadmapId, String allocationId) {
        return MyLearningItemId.of(user, roadmapId, "", MyLearningTargetType.NODE, null, optional(allocationId));
    }
    public boolean hasStartedRoadmap(String user, String roadmapId) {
        access.load(user, roadmapId, null);
        return mongo.exists(Query.query(Criteria.where("_id").is(learningRoadmapId(user, roadmapId))
                .and("userId").is(user)), "PersonalLearningRoadmap");
    }
    public void startRoadmap(String user, String roadmapId) {
        startRoadmap(user, roadmapId, null);
    }
    public void startRoadmap(String user, String roadmapId, String allocationId) {
        allocationId = optional(allocationId);
        access.load(user, roadmapId, allocationId);
        String id = learningRoadmapId(user, roadmapId, allocationId);
        try {
            mongo.upsert(Query.query(Criteria.where("_id").is(id)),
                    new Update().setOnInsert("userId", user).setOnInsert("roadmapId", roadmapId)
                            .setOnInsert("allocationId", allocationId)
                            .setOnInsert("startedAt", java.time.Instant.now()), "PersonalLearningRoadmap");
        } catch (org.springframework.dao.DuplicateKeyException race) {
            if (!mongo.exists(Query.query(Criteria.where("_id").is(id).and("userId").is(user)), "PersonalLearningRoadmap")) throw race;
        }
    }
    public record LearningRoadmap(String id, String roadmapId, String name, String imageUrl, String categoryName,
                                  boolean available, int completedNodes, int totalNodes) {}
    public record ClassLearningRoadmap(String roadmapId, String classId, String allocationId, String className,
                                       String name, String imageUrl, boolean started, int completedNodes, int totalNodes) {}
    public List<ClassLearningRoadmap> classLearningRoadmaps(String user) {
        var result = new java.util.ArrayList<ClassLearningRoadmap>();
        for (var item : access.classRoadmaps(user)) {
            try {
                var source = access.load(user, item.getId(), item.getAllocationId());
                boolean started = mongo.exists(Query.query(Criteria.where("_id")
                        .is(learningRoadmapId(user, item.getId(), item.getAllocationId())).and("userId").is(user)),
                        "PersonalLearningRoadmap");
                var progress = item.getProgress();
                result.add(new ClassLearningRoadmap(item.getId(), source.classId(), item.getAllocationId(),
                        item.getClassName(), source.published().name(), source.imageUrl(), started,
                        progress == null ? 0 : progress.getDone(), progress == null ? 0 : progress.getTotal()));
            } catch (AppException failure) {
                if (failure.getErrorCode() != ErrorCode.CANNOT_ACCESS_RESOURCE && failure.getErrorCode() != ErrorCode.FORBIDDEN
                        && failure.getErrorCode() != ErrorCode.ROADMAP_NOT_EXISTED && failure.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw failure;
            }
        }
        return result;
    }
    public List<LearningRoadmap> learningRoadmaps(String user) {
        var markers = mongo.find(Query.query(Criteria.where("userId").is(user).and("allocationId").is(null)).with(Sort.by(Sort.Direction.DESC, "startedAt")),
                org.bson.Document.class, "PersonalLearningRoadmap");
        return markers.stream().map(marker -> {
            String id = marker.getString("_id"), roadmapId = marker.getString("roadmapId");
            try {
                var source = access.load(user, roadmapId, null);
                var published = source.published();
                var nodes = published.nodes() == null ? List.<com.techmap.roadmap.entity.Node>of() : published.nodes();
                var ids = nodes.stream().filter(n -> n.getNodeType() == com.techmap.roadmap.enums.ENodeType.TOPIC_NODE)
                        .map(com.techmap.roadmap.entity.Node::getNodeId).collect(java.util.stream.Collectors.toSet());
                var progress = mongo.find(Query.query(Criteria.where("userId").is(user).and("roadmapId").is(roadmapId)
                        .and("allocationId").is(null).and("trackingStatus").is(com.techmap.roadmap.enums.ENodeStatus.DONE)),
                        com.techmap.roadmap.entity.NodeProgressTracking.class);
                int done = (int) progress.stream().map(com.techmap.roadmap.entity.NodeProgressTracking::getNodeId)
                        .filter(ids::contains).distinct().count();
                return new LearningRoadmap(id, roadmapId, published.name(), source.imageUrl(),
                        published.category() == null ? null : published.category().getName(), true, done, ids.size());
            } catch (AppException failure) {
                if (failure.getErrorCode() != ErrorCode.CANNOT_ACCESS_RESOURCE && failure.getErrorCode() != ErrorCode.ROADMAP_NOT_EXISTED
                        && failure.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw failure;
                return new LearningRoadmap(id, null, null, null, null, false, 0, 0);
            }
        }).toList();
    }
    public ItemView saveState(String user,SaveRequest request) {
        if(user==null||user.isBlank())throw new AppException(ErrorCode.UNAUTHENTICATED);
        if(request.roadmapId()==null||request.roadmapId().isBlank()||request.nodeId()==null||request.nodeId().isBlank()
                ||request.note()!=null&&request.note().length()>50000)throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        String allocation=optional(request.allocationId()),url=optional(request.resourceUrl());
        var source=access.load(user,request.roadmapId(),allocation);
        var node=access.node(source,request.nodeId());
        ResourceNode resource=null;
        if(url!=null)resource=(node.getResources()==null?List.<ResourceNode>of():node.getResources()).stream()
                .filter(r->Objects.equals(url,optional(r.getUrl()))).findFirst()
                .orElseThrow(()->new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        var type=url==null?MyLearningTargetType.NODE:MyLearningTargetType.RESOURCE;
        String id=MyLearningItemId.of(user,request.roadmapId(),request.nodeId(),type,url,allocation);
        var now=LocalDateTime.now();
        var update=new Update().set("updated_at",now).setOnInsert("created_at",now)
                .setOnInsert("user_id",user).setOnInsert("roadmap_id",request.roadmapId())
                .setOnInsert("node_id",request.nodeId()).setOnInsert("target_type",type)
                .setOnInsert("resource_url",url).setOnInsert("resource_title",resource==null?null:resource.getTitle())
                .setOnInsert("allocation_id",allocation).setOnInsert("class_id",source.classId())
                .setOnInsert("roadmap_name",source.published().name()).setOnInsert("node_label",node.getLabel())
                .setOnInsert("source_publish_event_id",source.published().publishEventId());
        if(request.bookmarked()!=null)update.set("bookmarked",request.bookmarked());else update.setOnInsert("bookmarked",false);
        if(request.needsReview()!=null)update.set("needs_review",request.needsReview());else update.setOnInsert("needs_review",false);
        if(request.note()!=null)update.set("note",request.note().isBlank()?"":request.note());else update.setOnInsert("note","");
        var saved=mongo.findAndModify(owned(id,user),update,FindAndModifyOptions.options().upsert(true).returnNew(true),MyLearningItem.class);
        if(saved==null)throw new IllegalStateException("My Learning update returned no document");
        if(!Boolean.TRUE.equals(saved.getBookmarked())&&!Boolean.TRUE.equals(saved.getNeedsReview())
                &&(saved.getNote()==null||saved.getNote().isBlank())) {
            var empty=owned(id,user).addCriteria(Criteria.where("bookmarked").is(false).and("needs_review").is(false).and("note").is(""));
            if(mongo.findAndRemove(empty,MyLearningItem.class)!=null)return null;
        }
        // Read through the registered repository as well as MongoTemplate's write path.
        var current=items.findByIdAndUserId(id,user).orElse(saved);
        return view(current,status(current,new SourceCheck(source,null)));
    }
    public void deleteItem(String user,String id) {
        if(mongo.findAndRemove(owned(id,user),MyLearningItem.class)==null)throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
    }
    private ItemView view(MyLearningItem i,MyLearningSourceStatus status) {
        return new ItemView(i.getId(),i.getTargetType(),i.getRoadmapId(),i.getRoadmapName(),i.getNodeId(),i.getNodeLabel(),
                i.getResourceUrl(),i.getResourceTitle(),i.getClassId(),i.getAllocationId(),Boolean.TRUE.equals(i.getBookmarked()),
                Boolean.TRUE.equals(i.getNeedsReview()),i.getNote(),i.getUpdatedAt(),status);
    }

    private record SourceKey(String roadmapId,String allocationId) {}
    private record SourceCheck(MyLearningAccess.Source source,MyLearningSourceStatus unavailable) {}
    private SourceCheck loadStatus(String user,MyLearningItem item) {
        try {return new SourceCheck(access.load(user,item.getRoadmapId(),item.getAllocationId()),null);}
        catch(AppException failure) {
            var code=failure.getErrorCode();
            return new SourceCheck(null,code==ErrorCode.ROADMAP_NOT_EXISTED||code==ErrorCode.ROADMAP_VERSION_NOT_FOUND
                    ?MyLearningSourceStatus.ROADMAP_UNAVAILABLE:MyLearningSourceStatus.ACCESS_LOST);
        }
    }
    private MyLearningSourceStatus status(MyLearningItem item,SourceCheck check) {
        if(check.unavailable()!=null)return check.unavailable();
        var published=check.source().published();
        var nodes=published.nodes()==null?List.<com.techmap.roadmap.entity.Node>of():published.nodes();
        var node=nodes.stream().filter(n->Objects.equals(n.getNodeId(),item.getNodeId())).findFirst().orElse(null);
        if(node==null)return MyLearningSourceStatus.NODE_REMOVED;
        if(!Objects.equals(published.publishEventId(),item.getSourcePublishEventId()))return MyLearningSourceStatus.CHANGED;
        if(item.getTargetType()==MyLearningTargetType.RESOURCE && (node.getResources()==null||node.getResources().stream()
                .noneMatch(r->Objects.equals(optional(r.getUrl()),item.getResourceUrl()))))return MyLearningSourceStatus.CHANGED;
        return MyLearningSourceStatus.AVAILABLE;
    }
    private Pageable paging(int page,int size,String field) {return PageRequest.of(Math.max(1,page)-1,Math.max(1,Math.min(50,size)),Sort.by(Sort.Direction.DESC,field).and(Sort.by("id")));}
    private <T,R> PageResponse<R> page(Page<T> data,Function<T,R> mapper) {
        return PageResponse.<R>builder().currentPage(data.getNumber()+1).pageSize(data.getSize()).totalElements(data.getTotalElements())
                .totalPages(data.getTotalPages()).data(data.getContent().stream().map(mapper).toList()).build();
    }
    public PageResponse<ItemView> list(String user,Filter filter,String q,int page,int size) {
        if(q!=null&&q.length()>100)throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var criteria=Criteria.where("user_id").is(user);
        if(filter==Filter.BOOKMARKED)criteria.and("bookmarked").is(true);
        if(filter==Filter.NEEDS_REVIEW)criteria.and("needs_review").is(true);
        if(filter==Filter.NOTES)criteria.and("note").nin("",null);
        if(q!=null&&!q.isBlank()) {
            var pattern=Pattern.compile(Pattern.quote(q.trim()),Pattern.CASE_INSENSITIVE);
            criteria.orOperator(Criteria.where("note").regex(pattern),Criteria.where("node_label").regex(pattern),
                    Criteria.where("roadmap_name").regex(pattern),Criteria.where("resource_title").regex(pattern));
        }
        var pageable=paging(page,size,"updated_at");
        long count=mongo.count(Query.query(criteria),MyLearningItem.class);
        var values=mongo.find(Query.query(criteria).with(pageable),MyLearningItem.class);
        Map<SourceKey,SourceCheck> cache=new HashMap<>();
        return page(new PageImpl<>(values,pageable,count),i->view(i,status(i,cache.computeIfAbsent(new SourceKey(i.getRoadmapId(),i.getAllocationId()),key->loadStatus(user,i)))));
    }
    public NodeState nodeState(String user,String roadmapId,String nodeId,String allocationId) {
        String allocation=optional(allocationId);
        var source=access.load(user,roadmapId,allocation);var node=access.node(source,nodeId);
        var query=Query.query(Criteria.where("user_id").is(user).and("roadmap_id").is(roadmapId)
                .and("node_id").is(nodeId).and("allocation_id").is(allocation));
        var values=mongo.find(query,MyLearningItem.class);
        var nodeItem=items.findByIdAndUserId(MyLearningItemId.of(user,roadmapId,nodeId,MyLearningTargetType.NODE,null,allocation),user).orElse(null);
        var resources=(node.getResources()==null?List.<ResourceNode>of():node.getResources()).stream().map(r->
            new ResourceState(r.getTitle(),optional(r.getUrl()),values.stream().anyMatch(i->i.getTargetType()==MyLearningTargetType.RESOURCE
                &&Objects.equals(i.getResourceUrl(),optional(r.getUrl()))&&Boolean.TRUE.equals(i.getBookmarked())))).toList();
        return new NodeState(nodeItem==null?null:view(nodeItem,status(nodeItem,new SourceCheck(source,null))),resources);
    }
    public PageResponse<LegacyNoteView> legacyNotes(String user,int page,int size) {
        return page(legacy.findAllByUserIdAndIsDeletedFalse(user,paging(page,size,"updatedDate")),
                n->new LegacyNoteView(n.getId(),n.getRoadmapId(),n.getContent(),n.getUpdatedDate()));
    }
}
