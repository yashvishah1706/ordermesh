package com.ordermesh.purchases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datastax.oss.driver.api.core.CqlSession;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Runs against real PostgreSQL, Kafka and Cassandra (see README for local setup). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LedgerIT {
    static final String TOPIC = "purchases-test-" + UUID.randomUUID();   // computed once: the supplier below is read many times

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("ledger.topic", () -> TOPIC);                                   // a fresh topic, so every run starts clean
        r.add("ledger.password", () -> System.getenv().getOrDefault("DB_PASSWORD", "postgres"));
    }

    @Autowired Ledger ledger; @Autowired Subscriptions subs; @Autowired Tax tax; @Autowired Reconciler recon;
    @Autowired Downstream downstream; @Autowired OutboxRelay relay; @Autowired KafkaListenerEndpointRegistry listeners;
    @Autowired JdbcTemplate db; @Autowired @Qualifier("reporting") JdbcTemplate reporting; @Autowired @Qualifier("taxDb") JdbcTemplate taxDb;
    @Autowired CqlSession cql; @Autowired TestRestTemplate http;

    static final Instant JAN = Instant.parse("2027-01-15T10:00:00Z");

    @BeforeAll
    static void noop() {}

    @BeforeEach
    void clean() {
        if (db.queryForObject("SELECT count(*) FROM tax_rule", Long.class) > 0 && Boolean.TRUE.equals(cleaned)) return;
        db.execute("TRUNCATE outbox, journal, purchase, subscription, tax_rule RESTART IDENTITY CASCADE");
        reporting.execute("TRUNCATE daily_sales, applied"); taxDb.execute("TRUNCATE tax_collected, applied");
        cql.execute("TRUNCATE purchases_by_account");
        LocalDate start = LocalDate.parse("2020-01-01");
        // Test rates for illustration, not legal advice.
        tax.addRule("US", "app", 725, false, start, "sales tax added at checkout");
        tax.addRule("GB", "app", 2000, true, start, "VAT included in price");
        tax.addRule("GB", "music", 2000, true, start, "VAT included in price");
        tax.addRule("DE", "app", 1900, true, start, "VAT included in price");
        tax.addRule("JP", "app", 1000, true, start, "consumption tax included");
        tax.addRule("IN", "music", 1800, true, start, "GST included");
        cleaned = true;
    }
    static Boolean cleaned = false;

    @Test @Order(1)
    void tax_is_split_to_the_cent_for_added_and_included_taxes() {
        assertThat(Tax.split(999, new Tax.Rule(0, 725, false))).isEqualTo(new Tax.Split(999, 72, 1071));     // 72.4275 -> 72
        assertThat(Tax.split(99, new Tax.Rule(0, 2000, true))).isEqualTo(new Tax.Split(82, 17, 99));          // 82.5 -> 82 (half-even)
        assertThat(Tax.split(250, new Tax.Rule(0, 1000, true))).isEqualTo(new Tax.Split(227, 23, 250));
        for (long p = 1; p < 20_000; p += 7) {                                                               // pieces always add up
            Tax.Split s = Tax.split(p, new Tax.Rule(0, 1900, true));
            assertThat(s.net() + s.tax()).isEqualTo(s.gross());
        }
    }

    @Test @Order(2)
    void a_law_change_applies_only_from_its_effective_date_including_renewals() {
        tax.addRule("GB", "music", 2200, true, LocalDate.parse("2027-02-01"), "rate change");
        var before = ledger.purchase("law-1", "acct-law", "GB", "GBP", "music", "album", 1200, Instant.parse("2027-01-31T23:59:59Z"));
        var after = ledger.purchase("law-2", "acct-law", "GB", "GBP", "music", "album", 1200, Instant.parse("2027-02-01T00:00:00Z"));
        assertThat(before.tax()).isEqualTo(200);         // 1200 incl. 20%
        assertThat(after.tax()).isEqualTo(216);          // 1200 incl. 22% = 983.6 net -> 984, tax 216
        long sub = subs.start("law-sub", "acct-law", "GB", "GBP", "music", "music-plan", 1099, 30, JAN);
        subs.renewDue(Instant.parse("2027-02-20T00:00:00Z"));
        var taxes = db.queryForList("SELECT tax_minor FROM purchase WHERE subscription_id = ? ORDER BY occurred_at", Long.class, sub);
        assertThat(taxes).containsExactly(183L, 198L);   // started at 20%, renewed on Feb 14 at 22%
    }

    @Test @Order(3)
    void repeating_a_purchase_request_charges_once() {
        var a = ledger.purchase("dup-1", "acct-d", "US", "USD", "app", "game", 499, JAN);
        var b = ledger.purchase("dup-1", "acct-d", "US", "USD", "app", "game", 499, JAN);
        assertThat(b.duplicate()).isTrue();
        assertThat(b.purchaseId()).isEqualTo(a.purchaseId());
        assertThat(db.queryForObject("SELECT count(*) FROM purchase WHERE idem_key = 'dup-1'", Long.class)).isEqualTo(1);
    }

    @Test @Order(4)
    void refunds_never_exceed_the_purchase_and_tax_nets_to_zero() throws Exception {
        var p = ledger.purchase("ref-1", "acct-r", "DE", "EUR", "app", "pro", 1999, JAN);    // 1999 incl. 19%: net 1680, tax 319
        ledger.refund("ref-1-a", p.purchaseId(), 700, JAN.plusSeconds(60));
        assertThatThrownBy(() -> ledger.refund("ref-1-b", p.purchaseId(), 1300, JAN.plusSeconds(120))).hasMessageContaining("exceeds");
        ledger.refund("ref-1-c", p.purchaseId(), 1299, JAN.plusSeconds(180));
        var sums = db.queryForMap("SELECT sum(net_minor) n, sum(tax_minor) t, sum(gross_minor) g FROM purchase WHERE id = ? OR refund_of = ?", p.purchaseId(), p.purchaseId());
        assertThat(((Number) sums.get("n")).longValue()).isZero();
        assertThat(((Number) sums.get("t")).longValue()).isZero();
        assertThat(((Number) sums.get("g")).longValue()).isZero();

        var q = ledger.purchase("ref-2", "acct-r", "US", "USD", "app", "pro", 1000, JAN);       // 10 people try to refund 300 at once
        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Future<Boolean>> tries = new ArrayList<>();
        for (int i = 0; i < 10; i++) { int n = i; tries.add(pool.submit(() -> { try { ledger.refund("race-" + n, q.purchaseId(), 300, JAN); return true; } catch (Ledger.Rejected e) { return false; } })); }
        int ok = 0; for (var f : tries) if (f.get()) ok++;
        pool.shutdown();
        assertThat(ok).isEqualTo(3);                     // 3 x 300 = 900 of 1072 gross; a 4th would exceed
    }

    @Test @Order(5)
    void renewals_charge_once_even_when_two_workers_run_together_and_stop_after_cancel() throws Exception {
        long a = subs.start("s-a", "acct-s", "JP", "JPY", "app", "cloud", 400, 30, JAN);
        long b = subs.start("s-b", "acct-s", "JP", "JPY", "app", "cloud", 400, 30, JAN);
        subs.cancel(b);
        db.update("UPDATE subscription SET status = 'CANCELLED' WHERE id NOT IN (?, ?)", a, b);   // only a and b take part here
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Instant asOf = JAN.plusSeconds(86_400L * 100);       // three renewals due for a
        var f1 = pool.submit(() -> subs.renewDue(asOf)); var f2 = pool.submit(() -> subs.renewDue(asOf));
        int charged = f1.get() + f2.get(); pool.shutdown();
        assertThat(charged).isEqualTo(3);
        assertThat(db.queryForObject("SELECT count(*) FROM purchase WHERE subscription_id = ? AND kind = 'RENEWAL'", Long.class, a)).isEqualTo(3);
        assertThat(db.queryForObject("SELECT count(*) FROM purchase WHERE subscription_id = ? AND kind = 'RENEWAL'", Long.class, b)).isZero();
    }

    @Test @Order(6)
    void downstream_systems_catch_up_after_outages_and_agree_to_the_cent() throws Exception {
        listeners.getListenerContainer("purchase-history").pause();     // history store down
        downstream.taxFailures.set(25);                                 // tax database fails the next 25 attempts
        String[] c = {"US", "GB", "DE", "JP"}, cur = {"USD", "GBP", "EUR", "JPY"};
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            int k = i % 4;
            ids.add(ledger.purchase("bulk-" + i, "acct-" + (i % 150), c[k], cur[k], "app", "item-" + (i % 30), 99 + (i * 37) % 4000,
                    JAN.plusSeconds(i * 600L)).purchaseId());
        }
        for (int i = 0; i < 300; i++) ledger.refund("bulk-r-" + i, ids.get(i * 5), 50, JAN.plusSeconds(1_300_000L + i));
        Thread.sleep(3000);
        var during = recon.run();
        assertThat(during.ok()).isFalse();                              // history is behind while it is down
        listeners.getListenerContainer("purchase-history").resume();
        long t0 = System.currentTimeMillis();
        Reconciler.Report r = recon.run();
        while (!r.ok() && System.currentTimeMillis() - t0 < 60_000) { Thread.sleep(500); r = recon.run(); }
        System.out.printf("CATCHUP purchases=%d differences_while_down=%d caught_up_ms=%d%n", r.purchases(), during.differences().size(), System.currentTimeMillis() - t0);
        assertThat(r.differences()).isEmpty();
        assertThat(downstream.taxFailures.get()).isZero();               // every failed attempt was retried, nothing skipped
    }

    @Test @Order(7)
    void events_sent_twice_are_not_counted_twice() throws Exception {
        assertThat(recon.run().ok()).isTrue();
        int again = db.update("UPDATE outbox SET sent_at = NULL WHERE id IN (SELECT id FROM outbox ORDER BY random() LIMIT 500)");
        assertThat(again).isEqualTo(500);                                // as if the relay crashed after sending, before marking
        long t0 = System.currentTimeMillis();
        while (db.queryForObject("SELECT count(*) FROM outbox WHERE sent_at IS NULL", Long.class) > 0 && System.currentTimeMillis() - t0 < 30_000) Thread.sleep(200);
        Thread.sleep(3000);
        assertThat(recon.run().differences()).isEmpty();
    }

    @Test @Order(8)
    void reconciler_notices_a_changed_report_and_an_unbalanced_journal() {
        var row = reporting.queryForMap("SELECT day, country, category, currency FROM daily_sales LIMIT 1");
        String where = " WHERE day = ? AND country = ? AND category = ? AND currency = ?";
        Object[] k = {row.get("day"), row.get("country"), row.get("category"), row.get("currency")};
        reporting.update("UPDATE daily_sales SET gross_minor = gross_minor + 1" + where, k);
        assertThat(recon.run().differences()).anyMatch(d -> d.startsWith("sales:"));
        reporting.update("UPDATE daily_sales SET gross_minor = gross_minor - 1" + where, k);
        db.update("UPDATE journal SET amount_minor = amount_minor + 1 WHERE id = 1");
        assertThat(recon.run().differences()).anyMatch(d -> d.startsWith("journal:"));
        db.update("UPDATE journal SET amount_minor = amount_minor - 1 WHERE id = 1");
        assertThat(recon.run().ok()).isTrue();
    }

    @Test @Order(9)
    void rest_api_repeats_safely_returns_history_newest_first_and_refuses_unknown_tax() throws Exception {
        HttpHeaders h = new HttpHeaders(); h.setContentType(MediaType.APPLICATION_JSON); h.set("Idempotency-Key", "api-1");
        String body = "{\"account\":\"acct-api\",\"country\":\"GB\",\"currency\":\"GBP\",\"category\":\"app\",\"product\":\"x\",\"priceMinor\":499,\"at\":\"2027-03-01T00:00:00Z\"}";
        assertThat(http.postForEntity("/purchases", new HttpEntity<>(body, h), String.class).getStatusCode().value()).isEqualTo(201);
        assertThat(http.postForEntity("/purchases", new HttpEntity<>(body, h), String.class).getStatusCode().value()).isEqualTo(200);
        h.set("Idempotency-Key", "api-2");
        http.postForEntity("/purchases", new HttpEntity<>(body.replace("2027-03-01", "2027-03-02"), h), String.class);
        Thread.sleep(2000);
        var hist = http.getForObject("/accounts/acct-api/purchases", List.class);
        assertThat(hist).hasSize(2);
        assertThat(((java.util.Map<?, ?>) hist.get(0)).get("at").toString()).startsWith("2027-03-02");
        h.set("Idempotency-Key", "api-3");
        assertThat(http.postForEntity("/purchases", new HttpEntity<>(body.replace("\"GB\"", "\"FR\""), h), String.class).getStatusCode().value()).isEqualTo(422);
    }
}
