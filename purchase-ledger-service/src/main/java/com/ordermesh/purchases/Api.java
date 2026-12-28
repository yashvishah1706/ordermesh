package com.ordermesh.purchases;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import com.datastax.oss.driver.api.core.CqlSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class Api {
    public record PurchaseReq(String account, String country, String currency, String category, String product, long priceMinor, Instant at) {}
    public record RefundReq(long amountMinor, Instant at) {}
    public record SubReq(String account, String country, String currency, String category, String product, long priceMinor, int periodDays, Instant at) {}

    private final Ledger ledger; private final Subscriptions subs; private final Reconciler recon; private final CqlSession cql;
    public Api(Ledger ledger, Subscriptions subs, Reconciler recon, CqlSession cql) { this.ledger = ledger; this.subs = subs; this.recon = recon; this.cql = cql; }

    @PostMapping("/purchases")
    public ResponseEntity<Ledger.Recorded> purchase(@RequestHeader("Idempotency-Key") String key, @RequestBody PurchaseReq r) {
        var out = ledger.purchase(key, r.account(), r.country(), r.currency(), r.category(), r.product(), r.priceMinor(), r.at() == null ? Instant.now() : r.at());
        return ResponseEntity.status(out.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(out);
    }

    @PostMapping("/purchases/{id}/refunds")
    public ResponseEntity<Ledger.Recorded> refund(@RequestHeader("Idempotency-Key") String key, @PathVariable long id, @RequestBody RefundReq r) {
        var out = ledger.refund(key, id, r.amountMinor(), r.at() == null ? Instant.now() : r.at());
        return ResponseEntity.status(out.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(out);
    }

    @PostMapping("/subscriptions")
    public Map<String, Long> subscribe(@RequestHeader("Idempotency-Key") String key, @RequestBody SubReq r) {
        return Map.of("subscriptionId", subs.start(key, r.account(), r.country(), r.currency(), r.category(), r.product(), r.priceMinor(), r.periodDays(),
                r.at() == null ? Instant.now() : r.at()));
    }

    /** Purchase history from Cassandra, newest first. */
    @GetMapping("/accounts/{account}/purchases")
    public List<Map<String, Object>> history(@PathVariable String account, @RequestParam(defaultValue = "20") int limit) {
        return cql.execute(cql.prepare("SELECT purchase_id, occurred_at, kind, product, gross_minor, currency FROM purchases_by_account WHERE account = ? LIMIT ?")
                .bind(account, Math.min(limit, 100))).all().stream()
                .map(r -> Map.<String, Object>of("purchaseId", r.getLong(0), "at", r.getInstant(1).toString(), "kind", r.getString(2),
                        "product", r.getString(3), "gross", r.getLong(4), "currency", r.getString(5))).toList();
    }

    @GetMapping("/reconcile")
    public Reconciler.Report reconcile() { return recon.run(); }

    @ExceptionHandler({Ledger.Rejected.class, IllegalArgumentException.class})
    public ResponseEntity<Map<String, String>> bad(RuntimeException e) { return ResponseEntity.unprocessableEntity().body(Map.of("error", e.getMessage())); }
}
