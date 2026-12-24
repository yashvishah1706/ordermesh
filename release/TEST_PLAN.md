# Test plan: OrderMesh releases

## Levels
| Level | What it covers | Where |
|---|---|---|
| Unit | Gate thresholds, log triage rules, latency percentiles, ARM build | tests/test_unit.py, probe/main_test.go |
| Integration | Health, repeated request keys, outbox delivery, database effects | tests/test_services.py |
| End to end | An order passing through payment and inventory | gate.smoke, tests/test_services.py |
| Release | Good release, three kinds of bad release, missing dependency, two deployments at once | tests/test_deploy.py |

## Cases per service
| Service | Must work | Edge cases |
|---|---|---|
| order | Creates and returns orders | Same key sent 16 times at once; unknown id; database unreachable; slow release |
| payment | Handles each new order | Message broker unreachable while health still says UP |
| inventory | Reserves stock after payment | Covered by the end-to-end order |
| shipping | Starts and stays healthy | Shipment contents are not yet checked |

## Release gates (all must pass)
1. apt can resolve every dependency.
2. The service reports healthy within 90 s.
3. A test order completes within 30 s.
4. No failed requests, and 95th percentile latency no more than 2x the pre-release value (or 50 ms above it).

A failed gate 2, 3 or 4 reinstalls the previous version and repeats gates 2 and 3.

## Rollback requirements
- The previous package stays in the repository.
- Settings ship inside the package, so they roll back with the code.
- Database changes must be backward compatible. This is a review rule; no test enforces it.

## Not covered
Several hosts, network partitions, database migrations, security testing, shipment contents.
