package com.ordermesh.orderservice.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int MAX_RETRIES = 3;

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public OutboxPublisher(OutboxRepository outboxRepository, KafkaTemplate<String, String> kafkaTemplate) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void publishPendingMessages() {
        List<OutboxMessage> pending = outboxRepository.findByPublishedFalseOrderByCreatedAtAsc();
        for (OutboxMessage msg : pending) {
            if (msg.getRetryCount() >= MAX_RETRIES) {
                log.warn("Message {} exceeded max retries, skipping (DLQ candidate)", msg.getId());
                continue;
            }
            try {
                String topic = resolveTopicForEventType(msg.getEventType());
                kafkaTemplate.send(topic, msg.getAggregateId(), msg.getPayload())
                        .whenComplete((result, ex) -> {
                            if (ex != null) {
                                log.error("Failed to publish outbox message {}: {}", msg.getId(), ex.getMessage());
                                msg.setRetryCount(msg.getRetryCount() + 1);
                            } else {
                                msg.setPublished(true);
                                msg.setPublishedAt(Instant.now());
                                log.debug("Published outbox message {} to topic {}", msg.getId(), topic);
                            }
                            outboxRepository.save(msg);
                        });
            } catch (Exception e) {
                log.error("Error processing outbox message {}: {}", msg.getId(), e.getMessage());
                msg.setRetryCount(msg.getRetryCount() + 1);
                outboxRepository.save(msg);
            }
        }
    }

    private String resolveTopicForEventType(String eventType) {
        return switch (eventType) {
            case "ORDER_CREATED"    -> "order.created";
            case "ORDER_CONFIRMED"  -> "order.confirmed";
            case "ORDER_CANCELLED"  -> "order.cancelled";
            case "ORDER_UPDATED"    -> "order.updated";
            default                 -> "order.events";
        };
    }
}
