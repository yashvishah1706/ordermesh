#!/usr/bin/env bash
# Create the service databases on the CI runner's PostgreSQL.
set -euo pipefail
for d in paymentdb inventorydb shippingdb; do
  for _ in $(seq 30); do pg_isready -q -h localhost && break; sleep 2; done
  PGPASSWORD=ordermesh createdb -h localhost -U ordermesh $d
done
