package com.techmap.learning.community;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.nio.file.*;
import java.util.Date;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;

/** Explicit local-only integration test; does not use the application's database or remove data. */
class CommunityLegacyMongoIT {
    @Test void legacyMissingFormatReadsPlainThroughRealRepository() throws Exception {
        String prefix="community-forum-test-legacy-"+System.currentTimeMillis();
        String database="community_forum_test_"+System.currentTimeMillis();
        ObjectId topicId=new ObjectId(), postId=new ObjectId();
        String body="<strong>Literal legacy</strong><script>literal</script>";
        try(var client=MongoClients.create("mongodb://127.0.0.1:27017")) {
            var template=new MongoTemplate(client,database);
            template.getCollection("CommunityTopic").insertOne(new Document("_id",topicId).append("name",prefix).append("deleted",false));
            template.getCollection("CommunityPost").insertOne(new Document("_id",postId).append("topic_id",topicId.toHexString())
                    .append("title",prefix).append("body",body).append("author_id",prefix).append("deleted",false)
                    .append("reply_count",2L).append("created_at",new Date()));
            Files.writeString(Path.of("../openspec/changes/redesign-community-forum-ui/LOCAL-MONGO-LEGACY.json"),
                    "{\"database\":\""+database+"\",\"prefix\":\""+prefix+"\",\"records\":[{\"collection\":\"CommunityTopic\",\"id\":\""+topicId.toHexString()+"\"},{\"collection\":\"CommunityPost\",\"id\":\""+postId.toHexString()+"\"}]}\n");
            var factory=new MongoRepositoryFactory(template);
            var posts=factory.getRepository(CommunityPostRepository.class);
            var stored=posts.findByIdAndDeletedFalse(postId.toHexString()).orElseThrow();
            assertNull(stored.getBodyFormat());assertEquals(2L,stored.getReplyCount());assertEquals(body,stored.getBody());
            var service=new CommunityService(factory.getRepository(CommunityTopicRepository.class),posts,
                    factory.getRepository(CommunityReplyRepository.class),mock(RoadMapRepository.class),template,factory.getRepository(CommunityReactionRepository.class));
            var view=service.readPost(postId.toHexString());
            assertEquals(CommunityBodyFormat.PLAIN,view.bodyFormat());assertEquals(body,view.body());assertEquals(prefix,view.topicName());
            assertFalse(template.getCollection("CommunityPost").find(new Document("_id",postId)).first().containsKey("body_format"));
        }
    }
}
