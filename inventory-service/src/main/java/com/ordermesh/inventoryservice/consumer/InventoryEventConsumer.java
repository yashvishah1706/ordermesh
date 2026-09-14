package com.ordermesh.inventoryservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class InventoryEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(InventoryEventConsumer.class);
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final Set<String> processedEvents = ConcurrentHashMap.newKeySet();

    public InventoryEventConsumer(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @RetryableTopic(attempts = "3", backoff = @Backoff(delay = 2000, multiplier = 2), dltTopicSuffix = ".dlq")
    @KafkaListener(topics = "payment.events", groupId = "inventory-consumer-group")
    public void onPaymentEvent(@Payload String payload,
                               @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
                               Acknowledgment ack) {
        try {
            Map<?, ?> event = objectMapper.readValue(payload, Map.class);
            String eventId   = (String) event.get("eventId");
            String eventType = (String) event.get("eventType");
            String orderId   = (String) event.get("orderId");

            if (processedEvents.contains(eventId)) {
                log.info("Duplicate inventory event {} skipped", eventId);
                ack.acknowledge();
                return;
            }

            if ("PAYMENT_SUCCEEDED".equals(eventType)) {
                log.info("Reserving inventory for order {}", orderId);
                String inventoryEvent = String.format(
                    "{\"eventId\":\"%s\",\"eventType\":\"INVENTORY_RESERVED\",\"orderId\":\"%s\",\"timestamp\":\"%s\"}",
                    UUID.randomUUID(), orderId, Instant.now()
                );
                kafkaTemplate.send("inventory.events", orderId, inventoryEvent);
                processedEvents.add(eventId);
            }
            ack.acknowledge();
        } catch (Exception e) {
            log.error("Inventory processing error: {}", e.getMessage(), e);
            throw new RuntimeException("Inventory processing failed", e);
        }
    }
}
