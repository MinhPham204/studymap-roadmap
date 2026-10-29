package com.techmap.roadmap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

@SpringBootTest
class RoadmapServiceApplicationTests {

    private static final String TEST_SUFFIX = UUID.randomUUID().toString().replace("-", "");
    private static final String TEST_DATABASE = "roadmap_service_context_test_" + TEST_SUFFIX;
    private static final String TEST_STREAM = "roadmap-document-updates-test-" + TEST_SUFFIX;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @DynamicPropertySource
    static void isolateExternalResources(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> "mongodb://"
                + System.getenv().getOrDefault("ROADMAP_TEST_MONGO_HOST", "localhost")
                + ":27017/" + TEST_DATABASE);
        registry.add("app.redis.stream.key", () -> TEST_STREAM);
        registry.add("app.redis.stream.consumer-group", () -> "roadmap-test-group-" + TEST_SUFFIX);
        registry.add("app.redis.stream.consumer-name", () -> "roadmap-test-consumer-" + TEST_SUFFIX);
        registry.add("grpc.server.port", () -> "0");
    }

    @Test
    void contextLoads() {
    }

    @AfterEach
    void cleanupIsolatedResources() {
        mongoTemplate.getDb().drop();
        redisTemplate.delete(TEST_STREAM);
    }

}
