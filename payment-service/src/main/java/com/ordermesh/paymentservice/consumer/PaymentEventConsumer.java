package com.ordermesh.paymentservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ordermesh.paymentservice.domain.ProcessedEvent;
import com.ordermesh.paymentservice.domain.ProcessedEventRepository;
import com.ordermesh.paymentservice.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.TopicSuffixingStrategy;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Component
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);

    private final PaymentService paymentService;
    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;

    public PaymentEventConsumer(PaymentService paymentService,
                                 ProcessedEventRepository processedEventRepository,
                                 ObjectMapper objectMapper) {
        this.paymentService = paymentService;
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
    }

    @RetryableTopic(
        attempts = "3",
        backoff = @Backoff(delay = 1000, multiplier = 2),
        dltTopicSuffix = ".dlq",
        topicSuffixingStrategy = TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE
    )
    @KafkaListener(topics = {"order.created", "order.confirmed"}, groupId = "payment-consumer-group")
    @Transactional
    public void onOrderEvent(@Payload String payload,
                             @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
                             @Header(KafkaHeaders.OFFSET) long offset,
                             Acknowledgment ack) {
        try {
            Map<?, ?> event = objectMapper.readValue(payload, Map.class);
            String eventId = (String) event.get("eventId");
            String orderId = (String) event.get("orderId");

            if (processedEventRepository.existsByEventId(eventId)) {
                log.info("Duplicate event {} skipped", eventId);
                ack.acknowledge();
                return;
            }

            paymentService.processPayment(orderId, event);

            ProcessedEvent processed = new ProcessedEvent();
            processed.setEventId(eventId);
            processed.setTopic(topic);
            processed.setOffset(offset);
            processedEventRepository.save(processed);

            ack.acknowledge();
        } catch (Exception e) {
            log.error("Error processing payment event: {}", e.getMessage(), e);
            throw new RuntimeException("Payment processing failed", e);
        }
    }

    @KafkaListener(topics = "payment.events.dlq", groupId = "payment-dlq-group")
    public void onDeadLetter(@Payload String payload, @Header(KafkaHeaders.RECEIVED_TOPIC) String topic) {
        log.error("DLQ message received on {}: {}", topic, payload);
    }
}
