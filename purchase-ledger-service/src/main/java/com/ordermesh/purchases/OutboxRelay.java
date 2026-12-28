package com.ordermesh.purchases;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves committed events to Kafka. Rows are marked sent only after Kafka acknowledges them, so a crash in between
 * means the event is sent again; every downstream system ignores purchases it has already applied.
 */
@Component
public class OutboxRelay {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String, String> kafka;
    volatile boolean batched;                        // see PERFORMANCE.md: false = wait for each send in turn

    public OutboxRelay(JdbcTemplate db, TransactionTemplate tx, KafkaTemplate<String, String> kafka,
                       @Value("${ledger.relay-batched:true}") boolean batched) { this.db = db; this.tx = tx; this.kafka = kafka; this.batched = batched; }

    @Scheduled(fixedDelay = 100)
    public void tick() { while (flush() > 0) { } }

    public int flush() {
        Integer n = tx.execute(s -> {
            List<Map<String, Object>> rows = db.queryForList(
                "SELECT id, topic, msg_key, payload FROM outbox WHERE sent_at IS NULL ORDER BY id LIMIT 1000 FOR UPDATE SKIP LOCKED");
            if (rows.isEmpty()) return 0;
            try {
                if (batched) {
                    List<CompletableFuture<SendResult<String, String>>> f = new ArrayList<>(rows.size());
                    for (var r : rows) f.add(kafka.send((String) r.get("topic"), (String) r.get("msg_key"), (String) r.get("payload")));
                    CompletableFuture.allOf(f.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
                } else {
                    for (var r : rows) kafka.send((String) r.get("topic"), (String) r.get("msg_key"), (String) r.get("payload")).get(30, TimeUnit.SECONDS);
                }
            } catch (Exception e) {
                s.setRollbackOnly();                         // nothing marked sent; the next tick retries
                return 0;
            }
            db.batchUpdate("UPDATE outbox SET sent_at = now() WHERE id = ?", rows.stream().map(r -> new Object[]{r.get("id")}).toList());
            return rows.size();
        });
        return n == null ? 0 : n;
    }
}
