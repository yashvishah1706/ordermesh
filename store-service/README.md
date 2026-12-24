# OrderMesh Store

A shop on top of OrderMesh: `storefront/` (React) -> `store-service/` (Quarkus, Hibernate, PostgreSQL)
-> `order-service/` (Spring Boot) -> Kafka -> payment and inventory services.

## What it does
- Search and filter products, fill a cart, place an order, watch its status.
- Prices come from the server. Stock is taken with one conditional update, so it cannot be oversold.
- Each cart carries an Idempotency-Key; the order service also takes a request key, so re-sending is safe.
- If the order service is down, lines are kept and re-sent. A declined payment returns the stock once.

## Two existing defects fixed
- payment-service: the column name `offset` is reserved in PostgreSQL, so its table was never created.
- order-service: nothing read payment or inventory replies, so orders stayed PENDING.

## Run
PostgreSQL (databases orderdb, paymentdb, inventorydb, storedb; user ordermesh) and Kafka on localhost.

    mvn package -DskipTests && java -jar order-service/target/order-service-1.0.0.jar   # also payment, inventory
    cd store-service && mvn package && java -jar target/quarkus-app/quarkus-run.jar
    cd storefront && npm install && npm run build && npx vite preview

## Checks (run on one 2-core machine, test data)
- 10 store tests (need a `storetest` database), 2 order status tests, 5 React tests, 16/16 planted bugs caught
  (`python3 store-service/test-tools/mutants.py`).
- `storefront/e2e/run.py`: full run in Chrome, including a phone-width check.
- `storefront/e2e/load.py`: 1,000 buyers, each request sent twice, order service killed and restarted: no
  duplicate or lost orders, no oversell, in 3 of 3 runs after the check itself was corrected.

## Limits
No sign-in, no real payments (payment-service declines about 5% at random), not deployed.
The older OrderMeshIntegrationTest needs Docker and was not run.
