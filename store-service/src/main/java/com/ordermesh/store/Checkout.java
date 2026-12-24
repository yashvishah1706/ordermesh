package com.ordermesh.store;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** One customer checkout. The id is the caller's Idempotency-Key, so a repeat finds the same row. */
@Entity
@Table(name = "checkouts")
public class Checkout extends PanacheEntityBase {
    @Id public String id;
    public String customerId;
    public BigDecimal total;
    public Instant createdAt;

    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    @JoinColumn(name = "checkout_id")
    @OrderBy("productId")
    public List<Line> lines = new ArrayList<>();

    @Entity
    @Table(name = "checkout_lines")
    public static class Line extends PanacheEntityBase {
        @Id @GeneratedValue public Long id;
        public String productId;
        public int quantity;
        public BigDecimal amount;
        /** Set once the order service has accepted this line. Null means it still has to be sent. */
        public String orderId;
        /** True once the order's payment result is known, so stock is returned at most once. */
        public boolean settled;
    }
}
