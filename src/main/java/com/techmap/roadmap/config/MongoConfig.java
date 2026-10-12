package com.techmap.roadmap.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.config.EnableMongoAuditing;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

@Configuration
@EnableMongoAuditing
@EnableMongoRepositories(basePackages = {
                "com.techmap.roadmap.repository",
                "com.techmap.learning.repository",
                "com.techmap.roadmap.outbox"
})
public class MongoConfig {
}
