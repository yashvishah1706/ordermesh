# Purchase Ledger Service

Records App Store-style purchases (one-time, subscription start, renewal, refund) and accounts for each one in
several downstream systems that each catch up on their own: a sales report, a tax report, and a per-account purchase
history in Cassandra. Java 17, Spring Boot 3, PostgreSQL, Kafka, Cassandra 5.

## How it works
- **Ledger (PostgreSQL, system of record).** A purchase, its double-entry journal lines (cash, revenue, tax owed per
  country) and the event for downstream systems are written in one transaction. Every request carries an idempotency
  key; repeating it returns the first result.
- **Tax by country, with effective dates.** Each rule has a rate, says whether tax is included in the price (VAT style)
  or added on top (sales tax style), and the dates it applies. A law change added in advance applies only from its
  start date, including to subscription renewals after that date. Money is integer minor units, rounded half-even, and
  net plus tax always equals gross.
- **Refunds** are full or partial, locked so two at once cannot exceed the purchase; the last refund takes the remaining
  tax so tax nets to exactly zero.
- **Renewals** use the key `sub-<id>-<n>`, so two workers running at once charge each renewal once.
- **Eventual consistency, on purpose.** An outbox relay sends committed events to Kafka and marks them sent only after
  Kafka confirms. Three consumer groups apply them at their own pace; each applies a purchase at most once (SQL systems
  record the purchase id in the same transaction; Cassandra rows are keyed by purchase). Failed deliveries are retried
  with backoff and never skipped.
- **Reconciler** (`GET /reconcile`) proves the systems agree to the cent: sales by day, country and category; tax by month
  and country; every account's history count; and that every journal balances.
- Metrics at `/actuator/prometheus`.

## Results (one 2-CPU machine, local PostgreSQL 16, Kafka 3.7, Cassandra 5.0.6, test data)
- 9 integration tests against the real databases and broker. 10 of 10 planted bugs caught (`bench/mutants.py`).
- Outage drill: 2,000 purchases and 300 refunds while the history store was stopped and the tax database failed 25
  deliveries in a row. The reconciler reported 162 differences during the outage; after recovery all three systems
  matched the ledger to the cent within about 11 seconds, with every failed delivery retried.
- 500 events sent a second time (as if the relay crashed after sending): no totals changed.
- Load (`bench/load.py`, 20,000 purchases from 32 clients): see `PERFORMANCE.md`. 0 errors; all systems agreed afterwards.

## Limits
Test tax rates for illustration only, one region of Kafka and Cassandra, single machine, not deployed. Currencies are
not converted. Reconciling history counts one query per account, which is fine for tests but not for millions of accounts.
