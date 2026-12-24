package com.ordermesh.orderservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ordermesh.orderservice.domain.Order;
import com.ordermesh.orderservice.domain.Order.OrderStatus;
import com.ordermesh.orderservice.domain.OrderRepository;
import com.ordermesh.orderservice.outbox.OutboxRepository;
import com.ordermesh.orderservice.service.OrderService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;

class StatusTest {
    final OrderRepository repo = Mockito.mock(OrderRepository.class);
    final OutboxRepository outbox = Mockito.mock(OutboxRepository.class);
    final OrderService service = new OrderService(repo, outbox, new ObjectMapper().findAndRegisterModules());

    OrderStatus after(OrderStatus start, OrderStatus next) {
        Order o = new Order();
        o.setId(UUID.randomUUID());
        o.setStatus(start);
        Mockito.when(repo.findById(o.getId())).thenReturn(Optional.of(o));
        Mockito.when(repo.save(any())).thenReturn(o);
        service.advance(o.getId(), next);
        return o.getStatus();
    }

    @Test void statusOnlyMovesForward() {
        assertEquals(OrderStatus.CONFIRMED, after(OrderStatus.PENDING, OrderStatus.CONFIRMED));
        assertEquals(OrderStatus.PAYMENT_FAILED, after(OrderStatus.PENDING, OrderStatus.PAYMENT_FAILED));
        assertEquals(OrderStatus.INVENTORY_RESERVED, after(OrderStatus.CONFIRMED, OrderStatus.INVENTORY_RESERVED));
        assertEquals(OrderStatus.INVENTORY_RESERVED, after(OrderStatus.INVENTORY_RESERVED, OrderStatus.CONFIRMED));
        assertEquals(OrderStatus.CANCELLED, after(OrderStatus.CANCELLED, OrderStatus.CONFIRMED));
    }

    @Test void aRepeatedRequestKeyReturnsTheFirstOrder() {
        Order first = new Order();
        Mockito.when(repo.findByRequestKey("k")).thenReturn(Optional.of(first));
        Order again = new Order();
        again.setRequestKey("k");
        assertEquals(first, service.createOrder(again));
        Mockito.verify(repo, Mockito.never()).save(any());
    }
}
