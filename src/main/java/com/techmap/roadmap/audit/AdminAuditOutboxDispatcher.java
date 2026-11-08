package com.techmap.roadmap.audit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
public class AdminAuditOutboxDispatcher {
    private static final String EXCHANGE = "payment.events";
    private final AdminAuditOutboxRepository repository;
    private final RabbitTemplate rabbitTemplate;
    @Value("${app.admin-audit.confirm-timeout-ms:10000}") private long confirmTimeoutMillis;

    public AdminAuditOutboxDispatcher(AdminAuditOutboxRepository repository,
            @Qualifier("adminAuditRabbitTemplate") RabbitTemplate rabbitTemplate) {
        this.repository = repository;
        this.rabbitTemplate = rabbitTemplate;
    }

    @Scheduled(fixedDelayString = "${app.admin-audit.dispatch-interval-ms:5000}")
    public void dispatchPending() {
        Instant now = Instant.now();
        List<AdminAuditOutboxDocument> pending = repository.findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc("PENDING", now);
        for (AdminAuditOutboxDocument event : pending) {
            try {
                CorrelationData correlation = new CorrelationData(event.getEventId());
                rabbitTemplate.convertAndSend(EXCHANGE, event.getRoutingKey(), event.getPayload(), message -> {
                    message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    return message;
                }, correlation);
                CorrelationData.Confirm confirm = correlation.getFuture().get(confirmTimeoutMillis, TimeUnit.MILLISECONDS);
                if (!confirm.isAck() || correlation.getReturned() != null) {
                    throw new IllegalStateException("Admin audit event was not confirmed or routed");
                }
                event.setStatus("SENT");
                repository.save(event);
            } catch (Exception failure) {
                int attempt = event.getAttemptCount() + 1;
                event.setAttemptCount(attempt);
                event.setNextAttemptAt(now.plusSeconds(Math.min(300, 1L << Math.min(attempt, 8))));
                repository.save(event);
                log.warn("Admin audit event remains queued eventId={}", event.getEventId());
            }
        }
    }
}
