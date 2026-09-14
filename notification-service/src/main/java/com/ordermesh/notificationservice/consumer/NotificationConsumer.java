package com.ordermesh.notificationservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class NotificationConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationConsumer.class);
    private final ObjectMapper objectMapper;
    private final Set<String> processedEvents = ConcurrentHashMap.newKeySet();

    public NotificationConsumer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @RetryableTopic(attempts = "3", backoff = @Backoff(delay = 1000, multiplier = 2))
    @KafkaListener(topics = {"order.created", "order.confirmed", "order.cancelled"}, groupId = "notification-order-group")
    public void onOrderEvent(@Payload String payload, @Header(KafkaHeaders.RECEIVED_TOPIC) String topic, Acknowledgment ack) {
        handleNotification(payload, topic, ack, "ORDER");
    }

    @RetryableTopic(attempts = "3", backoff = @Backoff(delay = 1000, multiplier = 2))
    @KafkaListener(topics = "payment.events", groupId = "notification-payment-group")
    public void onPaymentEvent(@Payload String payload, @Header(KafkaHeaders.RECEIVED_TOPIC) String topic, Acknowledgment ack) {
        handleNotification(payload, topic, ack, "PAYMENT");
    }

    @RetryableTopic(attempts = "3", backoff = @Backoff(delay = 1000, multiplier = 2))
    @KafkaListener(topics = "inventory.events", groupId = "notification-inventory-group")
    public void onInventoryEvent(@Payload String payload, @Header(KafkaHeaders.RECEIVED_TOPIC) String topic, Acknowledgment ack) {
        handleNotification(payload, topic, ack, "INVENTORY");
    }

    @RetryableTopic(attempts = "3", backoff = @Backoff(delay = 1000, multiplier = 2))
    @KafkaListener(topics = "shipping.events", groupId = "notification-shipping-group")
    public void onShippingEvent(@Payload String payload, @Header(KafkaHeaders.RECEIVED_TOPIC) String topic, Acknowledgment ack) {
        handleNotification(payload, topic, ack, "SHIPPING");
    }

    private void handleNotification(String payload, String topic, Acknowledgment ack, String domain) {
        try {
            Map<?, ?> event = objectMapper.readValue(payload, Map.class);
            String eventId   = (String) event.get("eventId");
            String eventType = (String) event.get("eventType");
            String orderId   = (String) event.get("orderId");
            if (processedEvents.contains(eventId)) { ack.acknowledge(); return; }
            log.info("[NOTIFY] {} → {} for order={}", domain, eventType, orderId);
            processedEvents.add(eventId);
            ack.acknowledge();
        } catch (Exception e) {
            log.error("[{}] Notification error: {}", domain, e.getMessage(), e);
            throw new RuntimeException("Notification failed", e);
        }
    }
}
