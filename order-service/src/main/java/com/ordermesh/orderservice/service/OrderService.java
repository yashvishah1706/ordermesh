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
        if (order.getRequestKey() != null) {
            var existing = orderRepository.findByRequestKey(order.getRequestKey());
            if (existing.isPresent()) return existing.get();
        }
        order.setId(null);
        order.setStatus(null);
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

    public java.util.Optional<Order> find(UUID id) {
        return orderRepository.findById(id);
    }

    public java.util.Optional<Order> findByRequestKey(String key) {
        return orderRepository.findByRequestKey(key);
    }

    /**
     * Moves an order on when payment or inventory reports back. Status only moves forward, so a
     * late or repeated event changes nothing. No order.confirmed event is sent here, because the
     * payment service charges on that topic.
     */
    @Transactional
    public void advance(UUID orderId, Order.OrderStatus next) {
        orderRepository.findById(orderId).ifPresent(order -> {
            Order.OrderStatus now = order.getStatus();
            boolean allowed = switch (next) {
                case CONFIRMED, PAYMENT_FAILED -> now == Order.OrderStatus.PENDING;
                case INVENTORY_RESERVED -> now == Order.OrderStatus.PENDING || now == Order.OrderStatus.CONFIRMED;
                default -> false;
            };
            if (allowed) {
                order.setStatus(next);
                writeOutbox(orderRepository.save(order), "ORDER_UPDATED");
            }
        });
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
