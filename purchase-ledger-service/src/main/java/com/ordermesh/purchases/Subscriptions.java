package com.ordermesh.purchases;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Subscriptions: the first period is charged at start; each renewal is its own purchase, taxed by the rule in force that day. */
@Service
public class Subscriptions {
    private final JdbcTemplate db;
    private final Ledger ledger;
    private final TransactionTemplate tx;
    public Subscriptions(JdbcTemplate db, Ledger ledger, TransactionTemplate tx) { this.db = db; this.ledger = ledger; this.tx = tx; }

    public Long start(String idemKey, String account, String country, String currency, String category, String product,
                      long priceMinor, int periodDays, Instant at) {
        return tx.execute(t -> {
        Long existing = db.query("SELECT subscription_id FROM purchase WHERE idem_key = ?", rs -> rs.next() ? rs.getLong(1) : null, idemKey);
        if (existing != null) return existing;
        long id = db.queryForObject("""
            INSERT INTO subscription (account, country, currency, category, product, price_minor, period_days, status, started_at, next_renewal_at)
            VALUES (?,?,?,?,?,?,?,'ACTIVE',?,?) RETURNING id""", Long.class, account, country, currency, category, product, priceMinor,
            periodDays, Timestamp.from(at), Timestamp.from(at.plus(Duration.ofDays(periodDays))));
        ledger.purchase(idemKey, account, country, currency, category, product, priceMinor, at, "SUB_START", id);
        return id;                                       // subscription and first charge commit together
        });
    }

    public void cancel(long id) { db.update("UPDATE subscription SET status = 'CANCELLED' WHERE id = ?", id); }

    /**
     * Charges every renewal that is due by asOf. Safe to run twice or on two machines at once: renewal n of
     * subscription s always uses the key "sub-s-n", so it can only be charged once.
     */
    public int renewDue(Instant asOf) {
        int charged = 0;
        while (true) {
            List<Map<String, Object>> due = db.queryForList("""
                SELECT * FROM subscription WHERE status = 'ACTIVE' AND next_renewal_at <= ? ORDER BY next_renewal_at LIMIT 500""", Timestamp.from(asOf));
            if (due.isEmpty()) return charged;
            for (Map<String, Object> s : due) {
                long id = ((Number) s.get("id")).longValue();
                int n = ((Number) s.get("renewals")).intValue() + 1;
                Instant when = ((Timestamp) s.get("next_renewal_at")).toInstant();
                boolean fresh = Boolean.TRUE.equals(tx.execute(t -> {
                Ledger.Recorded r = ledger.purchase("sub-" + id + "-" + n, (String) s.get("account"), (String) s.get("country"),
                        (String) s.get("currency"), (String) s.get("category"), (String) s.get("product"),
                        ((Number) s.get("price_minor")).longValue(), when, "RENEWAL", id);
                db.update("UPDATE subscription SET renewals = ?, next_renewal_at = ? WHERE id = ? AND renewals = ?",
                        n, Timestamp.from(when.plus(Duration.ofDays(((Number) s.get("period_days")).intValue()))), id, n - 1);
                return !r.duplicate();                       // the charge and the move to the next period commit together
                }));
                if (fresh) charged++;
            }
        }
    }
}
