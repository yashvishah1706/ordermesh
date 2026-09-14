package com.ordermesh.orderservice.event;

import com.ordermesh.orderservice.domain.Order;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class OrderEvent {
    private String eventId;
    private String eventType;
    private String orderId;
    private String customerId;
    private String productId;
    private Integer quantity;
    private BigDecimal totalAmount;
    private String status;
    private Instant timestamp;
    private int version;

    public static OrderEvent of(String eventType, Order order) {
        OrderEvent e = new OrderEvent();
        e.setEventId(UUID.randomUUID().toString());
        e.setEventType(eventType);
        e.setOrderId(order.getId().toString());
        e.setCustomerId(order.getCustomerId());
        e.setProductId(order.getProductId());
        e.setQuantity(order.getQuantity());
        e.setTotalAmount(order.getTotalAmount());
        e.setStatus(order.getStatus().name());
        e.setTimestamp(Instant.now());
        e.setVersion(1);
        return e;
    }

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    public String getProductId() { return productId; }
    public void setProductId(String productId) { this.productId = productId; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
}
