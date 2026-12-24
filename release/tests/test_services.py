"""Integration and end-to-end tests against the installed, running services."""
import time
import urllib.error
import uuid
from concurrent.futures import ThreadPoolExecutor

import pytest

import gate
from conftest import sql

ORDERS = "http://127.0.0.1:8081/api/orders"


def order(key=None):
    return {"requestKey": key or f"t-{uuid.uuid4()}", "customerId": "pytest", "productId": "SKU-1",
            "quantity": 1, "totalAmount": 10}


@pytest.mark.parametrize("service", ["order", "payment", "inventory", "shipping"])
def test_healthy(service):
    assert gate.wait_healthy(service, timeout=10)


def test_order_reaches_payment_and_inventory():
    ok, order_id = gate.smoke()
    assert ok
    assert sql("paymentdb", "select count(*) from processed_events") != "0"


def test_same_key_sent_together_makes_one_order():
    key = f"t-{uuid.uuid4()}"
    with ThreadPoolExecutor(8) as pool:
        ids = {r[1]["id"] for r in pool.map(lambda _: gate.call(ORDERS, order(key)), range(16))}
    assert len(ids) == 1
    assert sql("orderdb", f"select count(*) from orders where request_key='{key}'") == "1"


def test_unknown_order_is_404():
    with pytest.raises(urllib.error.HTTPError) as err:
        gate.call(f"{ORDERS}/{uuid.uuid4()}")
    assert err.value.code == 404


def test_outbox_is_emptied():
    gate.call(ORDERS, order())
    deadline = time.time() + 60
    query = "select count(*) from outbox_messages where not published"
    while time.time() < deadline and sql("orderdb", query) != "0":
        time.sleep(1)
    assert sql("orderdb", query) == "0"
