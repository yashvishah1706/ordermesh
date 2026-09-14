package com.ordermesh.analyticsservice.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "event_audit_log", indexes = @Index(columnList = "order_id"))
public class EventAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String eventId;
    private String eventType;
    @Column(name = "order_id")
    private String orderId;
    private String topic;
    private int partition;
    private long offset;
    @Column(columnDefinition = "TEXT")
    private String rawPayload;
    private Instant receivedAt;

    @PrePersist
    public void prePersist() { receivedAt = Instant.now(); }

    public Long getId() { return id; }
    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public int getPartition() { return partition; }
    public void setPartition(int partition) { this.partition = partition; }
    public long getOffset() { return offset; }
    public void setOffset(long offset) { this.offset = offset; }
    public String getRawPayload() { return rawPayload; }
    public void setRawPayload(String rawPayload) { this.rawPayload = rawPayload; }
    public Instant getReceivedAt() { return receivedAt; }
}
