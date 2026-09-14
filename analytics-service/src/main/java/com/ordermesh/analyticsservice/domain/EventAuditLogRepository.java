package com.ordermesh.analyticsservice.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface EventAuditLogRepository extends JpaRepository<EventAuditLog, Long> {
    List<EventAuditLog> findByOrderIdOrderByReceivedAtAsc(String orderId);
    long countByEventType(String eventType);
}
