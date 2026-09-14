package com.ordermesh.orderservice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ordermesh.orderservice.domain.Order;
import com.ordermesh.orderservice.domain.OrderRepository;
import com.ordermesh.orderservice.event.OrderEvent;
import com.ordermesh.orderservice.outbox.OutboxMessage;
import com.ordermesh.orderservice.outbox.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public OrderService(OrderRepository orderRepository, OutboxRepository outboxRepository, ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Order createOrder(Order order) {
        Order saved = orderRepository.save(order);
        writeOutbox(saved, "ORDER_CREATED");
        log.info("Order {} created", saved.getId());
        return saved;
    }

    @Transactional
    public Order confirmOrder(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        order.setStatus(Order.OrderStatus.CONFIRMED);
        Order saved = orderRepository.save(order);
        writeOutbox(saved, "ORDER_CONFIRMED");
        return saved;
    }

    @Transactional
    public Order cancelOrder(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        order.setStatus(Order.OrderStatus.CANCELLED);
        Order saved = orderRepository.save(order);
        writeOutbox(saved, "ORDER_CANCELLED");
        return saved;
    }

    @Transactional
    public Order updateOrderStatus(UUID orderId, Order.OrderStatus newStatus) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        order.setStatus(newStatus);
        Order saved = orderRepository.save(order);
        writeOutbox(saved, "ORDER_UPDATED");
        return saved;
    }

    private void writeOutbox(Order order, String eventType) {
        try {
            OrderEvent event = OrderEvent.of(eventType, order);
            OutboxMessage msg = new OutboxMessage();
            msg.setAggregateType("Order");
            msg.setAggregateId(order.getId().toString());
            msg.setEventType(eventType);
            msg.setPayload(objectMapper.writeValueAsString(event));
            outboxRepository.save(msg);
        } catch (Exception e) {
            throw new RuntimeException("Failed to write outbox for order " + order.getId(), e);
        }
    }
}
