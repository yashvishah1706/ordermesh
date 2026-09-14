package com.ordermesh.analyticsservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ordermesh.analyticsservice.domain.EventAuditLog;
import com.ordermesh.analyticsservice.domain.EventAuditLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class AnalyticsConsumer {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsConsumer.class);
    private final EventAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;
    private final AtomicLong totalEvents = new AtomicLong(0);
    private final AtomicLong orderEvents = new AtomicLong(0);
    private final AtomicLong paymentEvents = new AtomicLong(0);

    public AnalyticsConsumer(EventAuditLogRepository auditLogRepository, ObjectMapper objectMapper) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
        topics = {"order.created", "order.confirmed", "order.cancelled", "order.updated", "payment.events", "inventory.events", "shipping.events"},
        groupId = "analytics-audit-group"
    )
    @Transactional
    public void onAnyEvent(@Payload String payload,
                           @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
                           @Header(KafkaHeaders.OFFSET) long offset,
                           @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                           Acknowledgment ack) {
        try {
            Map<?, ?> event = objectMapper.readValue(payload, Map.class);
            String eventId   = (String) event.get("eventId");
            String eventType = (String) event.get("eventType");
            String orderId   = (String) event.get("orderId");

            EventAuditLog entry = new EventAuditLog();
            entry.setEventId(eventId);
            entry.setEventType(eventType);
            entry.setOrderId(orderId);
            entry.setTopic(topic);
            entry.setPartition(partition);
            entry.setOffset(offset);
            entry.setRawPayload(payload);
            auditLogRepository.save(entry);

            long total = totalEvents.incrementAndGet();
            if (topic.startsWith("order")) orderEvents.incrementAndGet();
            if (topic.startsWith("payment")) paymentEvents.incrementAndGet();
            log.info("[ANALYTICS] #{} topic={} eventType={}", total, topic, eventType);
            ack.acknowledge();
        } catch (Exception e) {
            log.error("Analytics error on {}: {}", topic, e.getMessage());
            ack.acknowledge();
        }
    }

    public long getTotalEventCount() { return totalEvents.get(); }
    public long getOrderEventCount() { return orderEvents.get(); }
    public long getPaymentEventCount() { return paymentEvents.get(); }
}
