package com.ordermesh.purchases;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Country tax rules with effective dates. A rule applies to purchases on or after effective_from and before
 * effective_to, so a law change added today for next month changes nothing that happened before it.
 * Inclusive rules (VAT-style) treat the price as already containing tax; exclusive rules (US sales tax style) add it.
 */
@Component
public class Tax {
    public record Rule(long id, int rateBp, boolean inclusive) {}
    public record Split(long net, long tax, long gross) {}

    private final JdbcTemplate db;
    /** Rules change rarely and are read on every purchase, so they are cached per country, category and day.
     *  addRule clears the cache; another instance's change is picked up within CACHE_MS. */
    private final ConcurrentHashMap<String, Rule> cache = new ConcurrentHashMap<>();
    private volatile long cachedAt = System.currentTimeMillis();
    static final long CACHE_MS = 60_000;
    public Tax(JdbcTemplate db) { this.db = db; }

    public Rule ruleFor(String country, String category, LocalDate day) {
        if (System.currentTimeMillis() - cachedAt > CACHE_MS) { cache.clear(); cachedAt = System.currentTimeMillis(); }
        return cache.computeIfAbsent(country + "/" + category + "/" + day, k -> load(country, category, day));
    }

    private Rule load(String country, String category, LocalDate day) {
        List<Rule> r = db.query("""
            SELECT id, rate_bp, inclusive FROM tax_rule WHERE country = ? AND category = ? AND effective_from <= ?
              AND (effective_to IS NULL OR effective_to > ?) ORDER BY effective_from DESC LIMIT 1""",
            (rs, i) -> new Rule(rs.getLong(1), rs.getInt(2), rs.getBoolean(3)), country, category, day, day);
        if (r.isEmpty()) throw new IllegalArgumentException("no tax rule for " + country + "/" + category + " on " + day);
        return r.get(0);
    }

    /** Splits a listed price into net, tax and gross, rounding half-even to the minor unit. */
    public static Split split(long listMinor, Rule r) {
        BigDecimal list = BigDecimal.valueOf(listMinor), rate = BigDecimal.valueOf(r.rateBp());
        if (r.inclusive()) {
            long net = list.multiply(BigDecimal.valueOf(10_000)).divide(rate.add(BigDecimal.valueOf(10_000)), 0, RoundingMode.HALF_EVEN).longValueExact();
            return new Split(net, listMinor - net, listMinor);
        }
        long tax = list.multiply(rate).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_EVEN).longValueExact();
        return new Split(listMinor, tax, listMinor + tax);
    }

    /** Adds a rule that starts on a date, closing the rule it replaces the day before. */
    public long addRule(String country, String category, int rateBp, boolean inclusive, LocalDate from, String note) {
        cache.clear();
        db.update("UPDATE tax_rule SET effective_to = ? WHERE country = ? AND category = ? AND effective_from < ? AND (effective_to IS NULL OR effective_to > ?)",
                from, country, category, from, from);
        return db.queryForObject("INSERT INTO tax_rule (country, category, rate_bp, inclusive, effective_from, note) VALUES (?,?,?,?,?,?) RETURNING id",
                Long.class, country, category, rateBp, inclusive, from, note);
    }
}
