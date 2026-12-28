package com.ordermesh.purchases;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Three downstream systems fed from the same events, each at its own pace. Each applies a purchase at most once:
 * the two SQL systems record the purchase id in the same transaction as the totals; Cassandra rows are keyed by
 * purchase, so writing one twice changes nothing.
 */
@Component
public class Downstream {
    private final ObjectMapper json = new ObjectMapper();
    private final JdbcTemplate reporting, tax;
    private final TransactionTemplate reportingTx, taxTx;
    private final CqlSession cql;
    private final PreparedStatement historyInsert;
    /** Test hook: make the tax system fail the next n deliveries, as if its database were briefly down. */
    final AtomicInteger taxFailures = new AtomicInteger();
    final ConcurrentHashMap<String, AtomicInteger> applied = new ConcurrentHashMap<>();

    public Downstream(@Qualifier("reporting") JdbcTemplate reporting, @Qualifier("reportingTx") TransactionTemplate reportingTx,
                      @Qualifier("taxDb") JdbcTemplate tax, @Qualifier("taxDbTx") TransactionTemplate taxTx, CqlSession cql) {
        this.reporting = reporting; this.reportingTx = reportingTx; this.tax = tax; this.taxTx = taxTx; this.cql = cql;
        this.historyInsert = cql.prepare("""
            INSERT INTO purchases_by_account (account, occurred_at, purchase_id, kind, product, country, currency, gross_minor)
            VALUES (?,?,?,?,?,?,?,?)""");
    }

    /** Created at start-up so all three consumers find the topic and its partitions immediately. */
    @Bean org.apache.kafka.clients.admin.NewTopic purchasesTopic(@org.springframework.beans.factory.annotation.Value("${ledger.topic}") String topic) {
        return org.springframework.kafka.config.TopicBuilder.name(topic).partitions(3).replicas(1).build();
    }

    @Bean DefaultErrorHandler retries() {
        ExponentialBackOff b = new ExponentialBackOff(50, 2.0);
        b.setMaxInterval(1_000); b.setMaxElapsedTime(Long.MAX_VALUE);   // never skip a purchase: keep retrying until the system is back
        return new DefaultErrorHandler(b);
    }

    @KafkaListener(id = "sales-reporting", topics = "${ledger.topic}", groupId = "sales-reporting")
    public void reporting(String payload) throws Exception {
        JsonNode e = json.readTree(payload);
        reportingTx.executeWithoutResult(s -> {
            if (reporting.update("INSERT INTO applied (purchase_id) VALUES (?) ON CONFLICT DO NOTHING", e.get("purchaseId").asLong()) == 0) return;
            int units = e.get("kind").asText().equals("REFUND") ? -1 : 1;
            reporting.update("""
                INSERT INTO daily_sales VALUES (?,?,?,?,?,?,?) ON CONFLICT (day, country, category, currency) DO UPDATE SET
                  units = daily_sales.units + excluded.units, net_minor = daily_sales.net_minor + excluded.net_minor,
                  gross_minor = daily_sales.gross_minor + excluded.gross_minor""",
                day(e), e.get("country").asText(), e.get("category").asText(), e.get("currency").asText(), units,
                e.get("net").asLong(), e.get("gross").asLong());
        });
        applied.computeIfAbsent("sales-reporting", k -> new AtomicInteger()).incrementAndGet();
    }

    @KafkaListener(id = "tax-reporting", topics = "${ledger.topic}", groupId = "tax-reporting")
    public void taxReport(String payload) throws Exception {
        if (taxFailures.getAndUpdate(n -> Math.max(0, n - 1)) > 0) throw new IllegalStateException("tax database unavailable");
        JsonNode e = json.readTree(payload);
        taxTx.executeWithoutResult(s -> {
            if (tax.update("INSERT INTO applied (purchase_id) VALUES (?) ON CONFLICT DO NOTHING", e.get("purchaseId").asLong()) == 0) return;
            tax.update("""
                INSERT INTO tax_collected VALUES (?,?,?,?,?) ON CONFLICT (month, country, currency) DO UPDATE SET
                  taxable_minor = tax_collected.taxable_minor + excluded.taxable_minor, tax_minor = tax_collected.tax_minor + excluded.tax_minor""",
                day(e).withDayOfMonth(1), e.get("country").asText(), e.get("currency").asText(), e.get("net").asLong(), e.get("tax").asLong());
        });
        applied.computeIfAbsent("tax-reporting", k -> new AtomicInteger()).incrementAndGet();
    }

    @KafkaListener(id = "purchase-history", topics = "${ledger.topic}", groupId = "purchase-history")
    public void history(String payload) throws Exception {
        JsonNode e = json.readTree(payload);
        cql.execute(historyInsert.bind(e.get("account").asText(), Instant.parse(e.get("occurredAt").asText()), e.get("purchaseId").asLong(),
                e.get("kind").asText(), e.get("product").asText(), e.get("country").asText(), e.get("currency").asText(), e.get("gross").asLong()));
        applied.computeIfAbsent("purchase-history", k -> new AtomicInteger()).incrementAndGet();
    }

    private static LocalDate day(JsonNode e) { return Instant.parse(e.get("occurredAt").asText()).atZone(ZoneOffset.UTC).toLocalDate(); }
}
