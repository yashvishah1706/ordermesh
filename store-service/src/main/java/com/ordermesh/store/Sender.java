package com.ordermesh.store;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;

/** Sends reserved lines to the order service, and re-sends any that did not get through. */
@ApplicationScoped
public class Sender {
    private final OrderClient orders;

    public Sender(OrderClient orders) { this.orders = orders; }

    public void send(String checkoutId) {
        Checkout c = QuarkusTransaction.requiringNew().call(() -> Checkout.findById(checkoutId));
        for (Checkout.Line l : c.lines) {
            if (l.orderId != null) continue;
            // Same key on every attempt: the order service returns the order it already made.
            orders.create(c.id + ":" + l.productId, c.customerId, l.productId, l.quantity, l.amount)
                  .ifPresent(id -> QuarkusTransaction.requiringNew().run(
                          () -> Checkout.Line.update("orderId = ?1 where id = ?2", id, l.id)));
        }
    }

    /** Puts stock back for failed payments. The "settled = false" test makes it happen once. */
    @Scheduled(every = "{sender.every}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void settle() {
        List<Checkout.Line> open = QuarkusTransaction.requiringNew().call(() -> Checkout.Line
                .find("orderId is not null and settled = false order by id").page(0, 500).list());
        for (Checkout.Line l : open) {
            String status = orders.status(l.orderId).orElse("PENDING");
            if (status.equals("PENDING")) continue;
            QuarkusTransaction.requiringNew().run(() -> {
                if (Checkout.Line.update("settled = true where id = ?1 and settled = false", l.id) == 1
                        && status.equals("PAYMENT_FAILED")) {
                    Product.update("stock = stock + ?1 where id = ?2", l.quantity, l.productId);
                }
            });
        }
    }

    @Scheduled(every = "{sender.every}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void retryUnsent() {
        List<String> ids = QuarkusTransaction.requiringNew().call(() -> Checkout.getEntityManager()
                .createQuery("select distinct c.id from Checkout c join c.lines l where l.orderId is null", String.class)
                .setMaxResults(100).getResultList());
        ids.forEach(this::send);
    }
}
