package com.ordermesh.paymentservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private final KafkaTemplate<String, String> kafkaTemplate;

    public PaymentService(KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void processPayment(String orderId, Map<?, ?> orderEvent) {
        String totalStr = orderEvent.get("totalAmount") != null ? orderEvent.get("totalAmount").toString() : "0";
        BigDecimal amount = new BigDecimal(totalStr);
        boolean success = Math.random() > 0.05;
        String resultEvent = String.format(
            "{\"eventId\":\"%s\",\"eventType\":\"%s\",\"orderId\":\"%s\",\"amount\":%s,\"status\":\"%s\",\"timestamp\":\"%s\"}",
            UUID.randomUUID(), success ? "PAYMENT_SUCCEEDED" : "PAYMENT_FAILED",
            orderId, amount, success ? "SUCCESS" : "FAILED", Instant.now()
        );
        kafkaTemplate.send("payment.events", orderId, resultEvent);
        log.info("Payment {} for order {}", success ? "SUCCEEDED" : "FAILED", orderId);
    }
}
