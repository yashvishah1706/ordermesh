#!/usr/bin/env python3
"""
OrderMesh — Synthetic Event Generator
Produces 100,000 events via the Order Service REST API.

Usage:
    pip install requests tqdm
    python scripts/generate_events.py --count 100000 --workers 20
"""

import argparse
import json
import random
import time
import uuid
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass, asdict
from decimal import Decimal

import requests
from tqdm import tqdm

ORDER_SERVICE_URL = "http://localhost:8081/api/orders"

PRODUCTS = [f"PROD-{i:04d}" for i in range(1, 51)]
CUSTOMERS = [f"CUST-{i:06d}" for i in range(1, 10001)]


@dataclass
class OrderRequest:
    customerId: str
    productId: str
    quantity: int
    totalAmount: str


def random_order() -> OrderRequest:
    qty = random.randint(1, 10)
    unit_price = round(random.uniform(5.0, 500.0), 2)
    return OrderRequest(
        customerId=random.choice(CUSTOMERS),
        productId=random.choice(PRODUCTS),
        quantity=qty,
        totalAmount=str(round(qty * unit_price, 2)),
    )


def send_order(session: requests.Session, stats: dict) -> bool:
    order = random_order()
    try:
        resp = session.post(
            ORDER_SERVICE_URL,
            json=asdict(order),
            timeout=5,
        )
        if resp.status_code == 201:
            order_id = resp.json().get("id")
            # Randomly confirm or cancel
            action = random.choices(["confirm", "cancel", "none"], weights=[0.7, 0.1, 0.2])[0]
            if action == "confirm":
                session.put(f"{ORDER_SERVICE_URL}/{order_id}/confirm", timeout=5)
                stats["confirmed"] += 1
            elif action == "cancel":
                session.put(f"{ORDER_SERVICE_URL}/{order_id}/cancel", timeout=5)
                stats["cancelled"] += 1
            stats["created"] += 1
            return True
        else:
            stats["errors"] += 1
            return False
    except Exception as e:
        stats["errors"] += 1
        return False


def main():
    parser = argparse.ArgumentParser(description="OrderMesh synthetic event generator")
    parser.add_argument("--count", type=int, default=100_000, help="Number of orders to create")
    parser.add_argument("--workers", type=int, default=20, help="Parallel worker threads")
    parser.add_argument("--url", type=str, default=ORDER_SERVICE_URL, help="Order service URL")
    args = parser.parse_args()

    stats = {"created": 0, "confirmed": 0, "cancelled": 0, "errors": 0}
    start = time.time()

    print(f"\n🚀 OrderMesh Event Generator")
    print(f"   Target : {args.count:,} orders")
    print(f"   Workers: {args.workers}")
    print(f"   URL    : {args.url}\n")

    with requests.Session() as session, \
         ThreadPoolExecutor(max_workers=args.workers) as executor:

        futures = [executor.submit(send_order, session, stats) for _ in range(args.count)]

        with tqdm(total=args.count, unit="orders", desc="Generating") as pbar:
            for f in as_completed(futures):
                pbar.update(1)

    elapsed = time.time() - start
    throughput = args.count / elapsed

    print(f"\n✅ Generation complete in {elapsed:.1f}s")
    print(f"   Throughput  : {throughput:,.0f} orders/sec")
    print(f"   Created     : {stats['created']:,}")
    print(f"   Confirmed   : {stats['confirmed']:,}")
    print(f"   Cancelled   : {stats['cancelled']:,}")
    print(f"   Errors      : {stats['errors']:,}")
    print(f"\n   Total Kafka events ≈ {stats['created'] + stats['confirmed'] + stats['cancelled']:,}")
    print(f"   (order.created + order.confirmed + order.cancelled)")


if __name__ == "__main__":
    main()
