"""Load test: POST /purchases from many threads, then time how long until every downstream system agrees.
    python3 bench/load.py http://localhost:8090 20000 32"""
import http.client, json, sys, threading, time, urllib.parse, uuid
base, total, threads = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
u = urllib.parse.urlparse(base)
C = [("US", "USD"), ("GB", "GBP"), ("DE", "EUR"), ("JP", "JPY")]
lat, errors, lock, nxt = [], [0], threading.Lock(), [0]
run = uuid.uuid4().hex[:6]

def worker():
    con = http.client.HTTPConnection(u.hostname, u.port, timeout=30)
    while True:
        with lock:
            i = nxt[0]; nxt[0] += 1
        if i >= total: return
        c, cur = C[i % 4]
        body = json.dumps({"account": f"acct-{i % 5000}", "country": c, "currency": cur, "category": "app", "product": f"p{i % 200}",
                           "priceMinor": 99 + (i * 37) % 4000, "at": f"2027-0{1 + i % 6}-1{i % 9}T12:00:00Z"})
        t = time.perf_counter()
        con.request("POST", "/purchases", body, {"Content-Type": "application/json", "Idempotency-Key": f"load-{run}-{i}"})
        r = con.getresponse(); r.read()
        ms = (time.perf_counter() - t) * 1000
        with lock:
            lat.append(ms)
            if r.status != 201: errors[0] += 1

t0 = time.perf_counter()
ts = [threading.Thread(target=worker) for _ in range(threads)]
[t.start() for t in ts]; [t.join() for t in ts]
secs = time.perf_counter() - t0
lat.sort()
con = http.client.HTTPConnection(u.hostname, u.port, timeout=120)
t1 = time.perf_counter()
while True:
    con.request("GET", "/reconcile"); rep = json.loads(con.getresponse().read())
    if rep["ok"] or time.perf_counter() - t1 > 300: break
    time.sleep(1)
out = {"requests": total, "threads": threads, "per_second": round(total / secs), "p50_ms": round(lat[len(lat) // 2], 1),
       "p95_ms": round(lat[int(len(lat) * .95)], 1), "p99_ms": round(lat[int(len(lat) * .99)], 1), "errors": errors[0],
       "all_systems_agree_after_s": round(time.perf_counter() - t1, 1), "reconcile_ok": rep["ok"], "purchases_in_ledger": rep["purchases"]}
print(json.dumps(out))
