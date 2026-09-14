#!/bin/bash
set -e

echo "============================================"
echo "  OrderMesh — Event-Driven Platform"
echo "============================================"

# 1. Build all services
echo ""
echo "▶ Building services (mvn package -DskipTests)..."
mvn -f pom.xml clean package -DskipTests -q
echo "✓ Build complete"

# 2. Start infrastructure
echo ""
echo "▶ Starting infrastructure (Kafka, Postgres, Kafka-UI)..."
docker compose up -d zookeeper kafka postgres-order postgres-payment postgres-shipping postgres-analytics
echo "✓ Infrastructure started"

# 3. Wait for Kafka
echo ""
echo "▶ Waiting for Kafka to be ready..."
until docker exec kafka kafka-broker-api-versions --bootstrap-server localhost:29092 &>/dev/null; do
  sleep 2
  printf "."
done
echo ""
echo "✓ Kafka ready"

# 4. Start all microservices
echo ""
echo "▶ Starting microservices..."
docker compose up -d order-service payment-service inventory-service \
                      notification-service shipping-service analytics-service kafka-ui
echo "✓ All services started"

echo ""
echo "============================================"
echo "  Services running:"
echo "    Order Service     → http://localhost:8081"
echo "    Payment Service   → http://localhost:8082"
echo "    Inventory Service → http://localhost:8083"
echo "    Notification Svc  → http://localhost:8084"
echo "    Shipping Service  → http://localhost:8085"
echo "    Analytics Service → http://localhost:8086"
echo "    Kafka UI          → http://localhost:8080"
echo ""
echo "  Generate 100,000 events:"
echo "    python scripts/generate_events.py --count 100000 --workers 20"
echo ""
echo "  Run integration tests:"
echo "    mvn test -pl order-service"
echo "============================================"
