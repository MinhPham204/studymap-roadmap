package com.techmap.roadmap.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.config.EnableMongoAuditing;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

@Configuration
@EnableMongoAuditing
@EnableMongoRepositories(basePackages = {
                "com.techmap.roadmap.repository",
                "com.techmap.learning.repository",
                "com.techmap.learning.community",
                "com.techmap.learning.mylearning",
                "com.techmap.roadmap.outbox",
                "com.techmap.roadmap.audit"
})
public class MongoConfig {
        @Bean(name = "mongoTransactionManager")
        MongoTransactionManager mongoTransactionManager(MongoDatabaseFactory databaseFactory) {
                return new MongoTransactionManager(databaseFactory);
        }

}
