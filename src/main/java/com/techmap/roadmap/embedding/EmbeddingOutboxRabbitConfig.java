package com.techmap.roadmap.embedding;

import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "app.embedding-sync.dispatcher-enabled", havingValue = "true")
public class EmbeddingOutboxRabbitConfig {
    @Bean("embeddingOutboxRabbitTemplate")
    RabbitTemplate embeddingOutboxRabbitTemplate(ConnectionFactory connectionFactory) {
        if (!(connectionFactory instanceof CachingConnectionFactory caching)) {
            throw new IllegalStateException("Outbox requires correlated publisher confirms");
        }
        caching.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        caching.setPublisherReturns(true);
        var template = new RabbitTemplate(caching);
        template.setMandatory(true);
        return template;
    }
}
