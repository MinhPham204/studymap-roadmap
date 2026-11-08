package com.techmap.roadmap.audit;

import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AdminAuditRabbitConfig {
    @Bean("adminAuditRabbitTemplate")
    RabbitTemplate adminAuditRabbitTemplate(ConnectionFactory connectionFactory) {
        if (!(connectionFactory instanceof CachingConnectionFactory caching)) {
            throw new IllegalStateException("Admin audit outbox requires publisher confirms");
        }
        caching.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        caching.setPublisherReturns(true);
        RabbitTemplate template = new RabbitTemplate(caching);
        template.setMandatory(true);
        return template;
    }
}
