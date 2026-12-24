"""Many buyers against the whole stack, with the order service killed part way through."""
import json, os, signal, subprocess, sys, time, uuid, urllib.request, urllib.error
from concurrent.futures import ThreadPoolExecutor

API = "http://localhost:8090/api"
N = int(os.environ.get("N", "600"))

def sql(db, q):
    return subprocess.check_output(["psql", "-h", "localhost", "-U", "ordermesh", "-d", db, "-tAc", q],
                                   env={**os.environ, "PGPASSWORD": "ordermesh"}, text=True).strip()

def buy(key):
    body = json.dumps({"customerId": "load", "items": [{"productId": "load-item", "quantity": 1}]}).encode()
    req = urllib.request.Request(API + "/checkouts", body, {"Content-Type": "application/json", "Idempotency-Key": key})
    try:
        return urllib.request.urlopen(req, timeout=60).status
    except urllib.error.HTTPError as e:
        return e.code
    except OSError:
        return 0

sql("storedb", f"insert into products(id,name,category,price,stock) values ('load-item','Load item','Home',1.00,{N//2}) "
    f"on conflict (id) do update set stock={N//2}")
run = uuid.uuid4().hex[:8]
keys = [f"{run}-{i}" for i in range(N)]
with ThreadPoolExecutor(32) as pool:
    jobs = [pool.submit(buy, k) for k in keys for _ in range(2)]   # every click sent twice
    while sum(j.done() for j in jobs) < len(jobs) // 5:
        time.sleep(0.05)
    os.killpg(int(open("/tmp/om/order.pid").read()), signal.SIGKILL)
    print("order service killed")
    time.sleep(3)
    subprocess.Popen("cd /home/claude/yashvishah1706/ordermesh && setsid java -Xmx256m -jar order-service/target/order-service-1.0.0.jar "
                     "--logging.level.com.ordermesh=INFO >>/tmp/om/order2.log 2>&1 & echo $! > /tmp/om/order.pid", shell=True)
    codes = [j.result() for j in jobs]

mine = f"checkout_id like '{run}-%'"
for _ in range(180):
    time.sleep(2)
    if sql("storedb", f"select count(*) from checkout_lines where {mine} and not settled") == "0":
        break
sold = int(sql("storedb", f"select count(*) from checkout_lines where {mine}"))
failed = int(sql("orderdb", f"select count(*) from orders where request_key like '{run}-%' and status='PAYMENT_FAILED'"))
orders = int(sql("orderdb", f"select count(*) from orders where request_key like '{run}-%'"))
distinct = int(sql("orderdb", f"select count(distinct request_key) from orders where request_key like '{run}-%'"))
stock = int(sql("storedb", "select stock from products where id='load-item'"))
done = int(sql("orderdb", f"select count(*) from orders where request_key like '{run}-%' and status in ('INVENTORY_RESERVED','PAYMENT_FAILED')"))
out = dict(clicks=len(jobs), buyers=N, on_shelf=N//2, accepted=sold, orders=orders, distinct=distinct,
           finished=done, payment_failed=failed, stock_left=stock, codes={c: codes.count(c) for c in set(codes)})
print(out)
# a declined payment returns its item, which a later buyer may then take
ok = sold - failed + stock == N//2 and stock >= 0 and orders == sold and distinct == sold and done == sold
print("PASS" if ok else "FAIL")
sys.exit(0 if ok else 1)
