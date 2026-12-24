package com.ordermesh.orderservice.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ordermesh.orderservice.domain.Order.OrderStatus;
import com.ordermesh.orderservice.service.OrderService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import java.util.Map;
import java.util.UUID;

/** Without this an order stayed PENDING for ever: nothing read the replies. */
@Component
public class StatusConsumer {
    private final OrderService orders;
    private final ObjectMapper json;

    public StatusConsumer(OrderService orders, ObjectMapper json) {
        this.orders = orders;
        this.json = json;
    }

    @KafkaListener(topics = {"payment.events", "inventory.events"}, groupId = "order-status-group",
            properties = "auto.offset.reset=earliest")
    public void on(String payload) throws Exception {
        Map<?, ?> event = json.readValue(payload, Map.class);
        OrderStatus next = switch (String.valueOf(event.get("eventType"))) {
            case "PAYMENT_SUCCEEDED" -> OrderStatus.CONFIRMED;
            case "PAYMENT_FAILED" -> OrderStatus.PAYMENT_FAILED;
            case "INVENTORY_RESERVED" -> OrderStatus.INVENTORY_RESERVED;
            default -> null;
        };
        if (next != null) orders.advance(UUID.fromString((String) event.get("orderId")), next);
    }
}
