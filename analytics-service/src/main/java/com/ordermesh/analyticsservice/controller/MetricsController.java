package com.ordermesh.analyticsservice.controller;

import com.ordermesh.analyticsservice.consumer.AnalyticsConsumer;
import com.ordermesh.analyticsservice.domain.EventAuditLog;
import com.ordermesh.analyticsservice.domain.EventAuditLogRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/analytics")
public class MetricsController {

    private final AnalyticsConsumer analyticsConsumer;
    private final EventAuditLogRepository auditLogRepository;

    public MetricsController(AnalyticsConsumer analyticsConsumer, EventAuditLogRepository auditLogRepository) {
        this.analyticsConsumer = analyticsConsumer;
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Long>> getMetrics() {
        return ResponseEntity.ok(Map.of(
            "totalEvents",   analyticsConsumer.getTotalEventCount(),
            "orderEvents",   analyticsConsumer.getOrderEventCount(),
            "paymentEvents", analyticsConsumer.getPaymentEventCount(),
            "auditLogSize",  auditLogRepository.count()
        ));
    }

    @GetMapping("/orders/{orderId}/events")
    public ResponseEntity<List<EventAuditLog>> getOrderTimeline(@PathVariable String orderId) {
        return ResponseEntity.ok(auditLogRepository.findByOrderIdOrderByReceivedAtAsc(orderId));
    }
}
