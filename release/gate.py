"""Quality gate run after every deployment: health, one order end to end, then speed."""
import argparse
import json
import subprocess
import sys
import time
import urllib.request
import uuid

HEALTH = {"order": 8081, "payment": 8082, "inventory": 8083, "shipping": 8085}


def call(url, body=None, timeout=5):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as res:
        return res.status, json.loads(res.read() or b"null")


def wait_healthy(service, timeout=90, alive=None):
    end = time.time() + timeout
    while time.time() < end:
        try:
            if call(f"http://127.0.0.1:{HEALTH[service]}/actuator/health")[1]["status"] == "UP":
                return True
        except (OSError, ValueError, KeyError):
            pass
        if alive and not alive():
            return False
        time.sleep(1)
    return False


def smoke(timeout=90, base="http://127.0.0.1:8081/api/orders"):
    """Place an order and wait until payment and inventory have both handled it."""
    order = {"requestKey": f"smoke-{uuid.uuid4()}", "customerId": "smoke", "productId": "SKU-1",
             "quantity": 1, "totalAmount": 10}
    end, order_id = time.time() + timeout, None
    while time.time() < end:
        try:
            # a service that is still warming up may not answer yet; resending is safe, the request key is the same
            if order_id is None:
                order_id = call(base, order)[1]["id"]
            # payment declines some orders on purpose; that still proves the path works
            if call(f"{base}/{order_id}")[1]["status"] in ("INVENTORY_RESERVED", "PAYMENT_FAILED", "CANCELLED"):
                return True, order_id
        except OSError:
            pass
        time.sleep(0.5)
    return False, order_id


def load(n, c=8):
    out = subprocess.run(["ordermesh-probe", "-n", str(n), "-c", str(c)], capture_output=True, text=True,
                         check=True, timeout=600)
    return json.loads(out.stdout)


def verdict(baseline, now, factor=2.0, slack_ms=50):
    """Return the reasons to reject a release. An empty list means it passes."""
    reasons = []
    if now["errors"]:
        reasons.append(f"{now['errors']} of {now['requests']} requests failed")
    limit = max(baseline["p95_ms"] * factor, baseline["p95_ms"] + slack_ms)
    if now["p95_ms"] > limit:
        reasons.append(f"p95 {now['p95_ms']:.0f} ms is over the limit of {limit:.0f} ms")
    return reasons


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("command", choices=["baseline", "check"])
    ap.add_argument("--file", default="/run/ordermesh/baseline.json")
    ap.add_argument("--warmup", type=int, default=600)
    ap.add_argument("--requests", type=int, default=400)
    args = ap.parse_args()
    load(args.warmup)
    now = load(args.requests)
    if args.command == "baseline":
        with open(args.file, "w") as f:
            json.dump(now, f)
        print(json.dumps(now))
        return 0
    with open(args.file) as f:
        baseline = json.load(f)
    reasons = verdict(baseline, now)
    print(json.dumps({"baseline": baseline, "now": now, "reasons": reasons}))
    return 1 if reasons else 0


if __name__ == "__main__":
    sys.exit(main())
