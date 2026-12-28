package com.ordermesh.purchases;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Proves the downstream systems agree with the ledger, to the cent: sales by day, country and category; tax by month
 * and country; and every account's purchase history. Also checks the ledger itself: every purchase's journal lines sum to zero.
 */
@Component
public class Reconciler {
    public record Report(boolean ok, List<String> differences, long purchases, long outboxUnsent) {}

    private final JdbcTemplate ledger, reporting, tax;
    private final CqlSession cql;
    private final PreparedStatement countByAccount;

    public Reconciler(JdbcTemplate ledger, @Qualifier("reporting") JdbcTemplate reporting, @Qualifier("taxDb") JdbcTemplate tax, CqlSession cql) {
        this.ledger = ledger; this.reporting = reporting; this.tax = tax; this.cql = cql;
        this.countByAccount = cql.prepare("SELECT count(*) FROM purchases_by_account WHERE account = ?");
    }

    public Report run() {
        List<String> diff = new ArrayList<>();
        Long unbalanced = ledger.queryForObject("SELECT count(*) FROM (SELECT purchase_id FROM journal GROUP BY purchase_id HAVING sum(amount_minor) <> 0) x", Long.class);
        if (unbalanced > 0) diff.add("journal: " + unbalanced + " purchases do not balance");
        Long noJournal = ledger.queryForObject("SELECT count(*) FROM purchase p WHERE NOT EXISTS (SELECT 1 FROM journal j WHERE j.purchase_id = p.id)", Long.class);
        if (noJournal > 0) diff.add("journal: " + noJournal + " purchases have no lines");

        compare(diff, "sales", ledger.queryForList("""
                SELECT (occurred_at AT TIME ZONE 'UTC')::date::text || '/' || country || '/' || category || '/' || currency AS k,
                  sum(CASE WHEN kind = 'REFUND' THEN -1 ELSE 1 END) || '/' || sum(net_minor) || '/' || sum(gross_minor) AS v FROM purchase GROUP BY 1"""),
            reporting.queryForList("SELECT day::text || '/' || country || '/' || category || '/' || currency AS k, units || '/' || net_minor || '/' || gross_minor AS v FROM daily_sales"));
        compare(diff, "tax", ledger.queryForList("""
                SELECT date_trunc('month', occurred_at AT TIME ZONE 'UTC')::date::text || '/' || country || '/' || currency AS k,
                  sum(net_minor) || '/' || sum(tax_minor) AS v FROM purchase GROUP BY 1"""),
            tax.queryForList("SELECT month::text || '/' || country || '/' || currency AS k, taxable_minor || '/' || tax_minor AS v FROM tax_collected"));
        for (Map<String, Object> a : ledger.queryForList("SELECT account, count(*) AS n FROM purchase GROUP BY account")) {
            long want = ((Number) a.get("n")).longValue();
            long got = cql.execute(countByAccount.bind((String) a.get("account"))).one().getLong(0);
            if (want != got) diff.add("history: " + a.get("account") + " ledger " + want + " vs history " + got);
        }
        long purchases = ledger.queryForObject("SELECT count(*) FROM purchase", Long.class);
        long unsent = ledger.queryForObject("SELECT count(*) FROM outbox WHERE sent_at IS NULL", Long.class);
        return new Report(diff.isEmpty(), diff, purchases, unsent);
    }

    private static void compare(List<String> diff, String system, List<Map<String, Object>> want, List<Map<String, Object>> got) {
        Map<String, String> w = new HashMap<>(), g = new HashMap<>();
        want.forEach(r -> w.put((String) r.get("k"), (String) r.get("v")));
        got.forEach(r -> g.put((String) r.get("k"), (String) r.get("v")));
        for (var e : w.entrySet()) if (!e.getValue().equals(g.get(e.getKey()))) diff.add(system + ": " + e.getKey() + " ledger " + e.getValue() + " vs " + g.get(e.getKey()));
        for (var k : g.keySet()) if (!w.containsKey(k)) diff.add(system + ": " + k + " not in ledger");
    }
}
