package com.ordermesh.purchases;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The system of record. A purchase, its double-entry journal lines and the event for downstream systems are
 * written in one transaction, so a purchase is never recorded without being reported, or reported without being
 * recorded. Every write carries an idempotency key; repeating a request returns the first result.
 */
@Service
public class Ledger {
    public record Recorded(long purchaseId, boolean duplicate, long net, long tax, long gross) {}
    public static class Rejected extends RuntimeException { public Rejected(String m) { super(m); } }

    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Tax tax;
    private final ObjectMapper json = new ObjectMapper();
    private final String topic;

    public Ledger(JdbcTemplate db, TransactionTemplate tx, Tax tax, @Value("${ledger.topic}") String topic) {
        this.db = db; this.tx = tx; this.tax = tax; this.topic = topic;
    }

    public Recorded purchase(String idemKey, String account, String country, String currency, String category, String product,
                             long listMinor, Instant at) {
        return purchase(idemKey, account, country, currency, category, product, listMinor, at, "ONE_TIME", null);
    }

    Recorded purchase(String idemKey, String account, String country, String currency, String category, String product,
                      long listMinor, Instant at, String kind, Long subscriptionId) {
        if (listMinor <= 0) throw new Rejected("price must be positive");
        return tx.execute(s -> {
            // No look-up first: the insert below reports a repeated key, saving a database round trip per purchase.
            Tax.Rule rule = tax.ruleFor(country, category, at.atZone(ZoneOffset.UTC).toLocalDate());
            Tax.Split sp = Tax.split(listMinor, rule);
            List<Long> ins = db.queryForList("""
                INSERT INTO purchase (idem_key, account, country, currency, category, product, kind, net_minor, tax_minor, gross_minor,
                  tax_rule_id, subscription_id, occurred_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (idem_key) DO NOTHING RETURNING id""",
                Long.class, idemKey, account, country, currency, category, product, kind, sp.net(), sp.tax(), sp.gross(), rule.id(),
                subscriptionId, Timestamp.from(at));
            if (ins.isEmpty()) return existing(idemKey);    // the same request committed in parallel a moment ago
            long id = ins.get(0);
            post(id, country, currency, sp.net(), sp.tax(), sp.gross());
            emit(id, account, country, currency, category, product, kind, sp.net(), sp.tax(), sp.gross(), at);
            return new Recorded(id, false, sp.net(), sp.tax(), sp.gross());
        });
    }

    /** Refunds all or part of a purchase. Tax is refunded in the same proportion it was charged. */
    public Recorded refund(String idemKey, long purchaseId, long grossMinor, Instant at) {
        if (grossMinor <= 0) throw new Rejected("refund must be positive");
        return tx.execute(s -> {
            Recorded prior = existing(idemKey);
            if (prior != null) return prior;
            Map<String, Object> p = db.queryForList("SELECT * FROM purchase WHERE id = ? AND kind <> 'REFUND' FOR UPDATE", purchaseId)
                    .stream().findFirst().orElseThrow(() -> new Rejected("no such purchase"));
            long gross = ((Number) p.get("gross_minor")).longValue(), taxCharged = ((Number) p.get("tax_minor")).longValue();
            long done = -db.queryForObject("SELECT coalesce(sum(gross_minor), 0) FROM purchase WHERE refund_of = ?", Long.class, purchaseId);
            if (done + grossMinor > gross) throw new Rejected("refund exceeds what is left (" + (gross - done) + ")");
            long rTax = grossMinor == gross - done
                    ? taxCharged + db.queryForObject("SELECT coalesce(sum(tax_minor), 0) FROM purchase WHERE refund_of = ?", Long.class, purchaseId)
                    : Math.round((double) taxCharged * grossMinor / gross);        // the last refund takes the remainder, so tax nets to zero exactly
            long rNet = grossMinor - rTax;
            String country = (String) p.get("country"), currency = (String) p.get("currency");
            Long id = db.queryForObject("""
                INSERT INTO purchase (idem_key, account, country, currency, category, product, kind, net_minor, tax_minor, gross_minor,
                  tax_rule_id, refund_of, occurred_at) VALUES (?,?,?,?,?,?,'REFUND',?,?,?,?,?,?) RETURNING id""",
                Long.class, idemKey, p.get("account"), country, currency, p.get("category"), p.get("product"), -rNet, -rTax, -grossMinor,
                p.get("tax_rule_id"), purchaseId, Timestamp.from(at));
            post(id, country, currency, -rNet, -rTax, -grossMinor);
            emit(id, (String) p.get("account"), country, currency, (String) p.get("category"), (String) p.get("product"), "REFUND",
                 -rNet, -rTax, -grossMinor, at);
            return new Recorded(id, false, -rNet, -rTax, -grossMinor);
        });
    }

    private Recorded existing(String idemKey) {
        List<Recorded> r = db.query("SELECT id, net_minor, tax_minor, gross_minor FROM purchase WHERE idem_key = ?",
                (rs, i) -> new Recorded(rs.getLong(1), true, rs.getLong(2), rs.getLong(3), rs.getLong(4)), idemKey);
        return r.isEmpty() ? null : r.get(0);
    }

    private void post(long id, String country, String currency, long net, long tax, long gross) {
        db.batchUpdate("INSERT INTO journal (purchase_id, account_code, currency, amount_minor) VALUES (?,?,?,?)", List.of(
                new Object[]{id, "cash", currency, gross},
                new Object[]{id, "revenue", currency, -net},
                new Object[]{id, "tax_payable:" + country, currency, -tax}));
    }

    private void emit(long id, String account, String country, String currency, String category, String product, String kind,
                      long net, long tax, long gross, Instant at) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("purchaseId", id); e.put("account", account); e.put("country", country); e.put("currency", currency);
        e.put("category", category); e.put("product", product); e.put("kind", kind); e.put("net", net); e.put("tax", tax);
        e.put("gross", gross); e.put("occurredAt", at.toString());
        try {
            db.update("INSERT INTO outbox (topic, msg_key, payload) VALUES (?,?,?)", topic, account, json.writeValueAsString(e));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }
}
