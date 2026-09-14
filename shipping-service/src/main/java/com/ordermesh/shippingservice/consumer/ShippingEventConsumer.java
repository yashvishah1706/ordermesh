package com.ordermesh.shippingservice.consumer;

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
public class ShippingEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(ShippingEventConsumer.class);
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final Set<String> processedEvents = ConcurrentHashMap.newKeySet();

    public ShippingEventConsumer(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @RetryableTopic(attempts = "3", backoff = @Backoff(delay = 2000, multiplier = 2), dltTopicSuffix = ".dlq")
    @KafkaListener(topics = "inventory.events", groupId = "shipping-consumer-group")
    public void onInventoryEvent(@Payload String payload, @Header(KafkaHeaders.RECEIVED_TOPIC) String topic, Acknowledgment ack) {
        try {
            Map<?, ?> event = objectMapper.readValue(payload, Map.class);
            String eventId   = (String) event.get("eventId");
            String eventType = (String) event.get("eventType");
            String orderId   = (String) event.get("orderId");
            if (processedEvents.contains(eventId)) { ack.acknowledge(); return; }
            if ("INVENTORY_RESERVED".equals(eventType)) {
                String tracking = "TRACK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
                String shippingEvent = String.format(
                    "{\"eventId\":\"%s\",\"eventType\":\"ORDER_SHIPPED\",\"orderId\":\"%s\",\"trackingNumber\":\"%s\",\"timestamp\":\"%s\"}",
                    UUID.randomUUID(), orderId, tracking, Instant.now()
                );
                kafkaTemplate.send("shipping.events", orderId, shippingEvent);
                log.info("Shipment created for order {}, tracking={}", orderId, tracking);
                processedEvents.add(eventId);
            }
            ack.acknowledge();
        } catch (Exception e) {
            log.error("Shipping error: {}", e.getMessage(), e);
            throw new RuntimeException("Shipping failed", e);
        }
    }
}
