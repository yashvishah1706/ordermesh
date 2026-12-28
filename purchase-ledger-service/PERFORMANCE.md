# Measuring and tuning

Load: `bench/load.py`, 20,000 `POST /purchases` from 32 client threads, then poll `/reconcile` until the ledger,
sales report, tax report and Cassandra history all agree. Each run starts from empty stores. Java Flight Recorder
profiles are in `bench/results/*.jfr` (not committed; re-create with the commands in the run script).

| Run | Requests/s | p50 | p95 | p99 | Errors | All systems agree after |
|---|---|---|---|---|---|---|
| Relay waits for each Kafka send in turn | 415 | 72.0 ms | 133.0 ms | 177.0 ms | 0 | 121.8 s |
| Relay sends a batch and waits once | 413 | 71.5 ms | 136.8 ms | 183.0 ms | 0 | 51.3 s |
| + tax rules cached, no look-up before insert | 467 | 60.9 ms | 131.3 ms | 176.8 ms | 0 | 55.3 s |

What the profile showed: the request path spends its time waiting on the database, not on CPU (socket reads and
thread parking dominate; the busiest app frames are the downstream consumers and the reconciler). Each purchase made
five database round trips. Caching tax rules and letting the insert detect a repeated key removed two, which raised
throughput 13% and cut the median by 15%; p95 did not move, because it is set by commits and connection-pool waits.
Batching the relay cut the time for every system to catch up from 122 s to 51 s; the third run's 55 s is within noise.
"All systems agree after" includes the reconciler's own cost of about 5,000 Cassandra queries per pass.
