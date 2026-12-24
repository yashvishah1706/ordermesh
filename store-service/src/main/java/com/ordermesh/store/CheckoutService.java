package com.ordermesh.store;

import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@ApplicationScoped
public class CheckoutService {
    public record Item(String productId, int quantity) {}

    private final EntityManager em;

    public CheckoutService(EntityManager em) { this.em = em; }

    /**
     * Takes stock and records the checkout in one transaction. Prices come from the database,
     * never from the browser. Sorting by product id stops two carts from deadlocking.
     */
    public Checkout reserve(String key, String customerId, List<Item> items) {
        if (key == null || key.isBlank() || key.length() > 80) throw new StoreException(400, "Idempotency-Key is required");
        if (customerId == null || customerId.isBlank()) throw new StoreException(400, "customerId is required");
        if (items == null || items.isEmpty()) throw new StoreException(400, "cart is empty");
        Map<String, Integer> wanted = new TreeMap<>();
        for (Item i : items) {
            if (i.productId() == null || i.quantity() < 1 || i.quantity() > 20)
                throw new StoreException(400, "quantity must be between 1 and 20");
            wanted.merge(i.productId(), i.quantity(), Integer::sum);
        }
        return QuarkusTransaction.requiringNew().call(() -> {
            // Makes requests with the same key take turns, so the second one sees the first.
            em.createNativeQuery("select 1 from (select pg_advisory_xact_lock(hashtext(?1))) t")
              .setParameter(1, key).getSingleResult();
            Checkout existing = Checkout.findById(key);
            if (existing != null) {
                if (!existing.customerId.equals(customerId) || !contents(existing).equals(wanted))
                    throw new StoreException(422, "this Idempotency-Key was used for a different cart");
                return existing;
            }
            Checkout c = new Checkout();
            c.id = key;
            c.customerId = customerId;
            c.createdAt = Instant.now();
            c.total = BigDecimal.ZERO;
            for (var e : wanted.entrySet()) {
                Product p = Product.findById(e.getKey());
                if (p == null) throw new StoreException(404, "unknown product " + e.getKey());
                // One conditional update, so the last item cannot be sold twice.
                int changed = Product.update("stock = stock - ?1 where id = ?2 and stock >= ?1", e.getValue(), p.id);
                if (changed == 0) throw new StoreException(409, "not enough stock for " + p.name);
                Checkout.Line line = new Checkout.Line();
                line.productId = p.id;
                line.quantity = e.getValue();
                line.amount = p.price.multiply(BigDecimal.valueOf(e.getValue()));
                c.lines.add(line);
                c.total = c.total.add(line.amount);
            }
            c.persist();
            return c;
        });
    }

    private static Map<String, Integer> contents(Checkout c) {
        Map<String, Integer> m = new TreeMap<>();
        c.lines.forEach(l -> m.put(l.productId, l.quantity));
        return m;
    }
}
