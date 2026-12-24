package com.ordermesh.orderservice.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.UUID;

@Repository
public interface OrderRepository extends JpaRepository<Order, UUID> {
    java.util.Optional<Order> findByRequestKey(String requestKey);
}
