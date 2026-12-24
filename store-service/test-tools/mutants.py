"""Plants one bug at a time and checks that a test fails. Run from the repository root."""
import pathlib, subprocess
J = "store-service/src/main/java/com/ordermesh/store/"
O = "order-service/src/main/java/com/ordermesh/orderservice/service/OrderService.java"
A = "storefront/src/App.jsx"
STORE = "cd store-service && mvn -q -B test"
ORDER = "mvn -q -B -pl order-service test -Dtest=StatusTest"
WEB = "cd storefront && npx vitest run"
M = [
 (J+"CheckoutService.java", "where id = ?2 and stock >= ?1", "where id = ?2", STORE),
 (J+"CheckoutService.java", "if (existing != null) {", "if (false) {", STORE),
 (J+"CheckoutService.java", '.setParameter(1, key).getSingleResult();', '.setParameter(1, key + System.nanoTime()).getSingleResult();', STORE),
 (J+"CheckoutService.java", "i.quantity() > 20", "i.quantity() > 200", STORE),
 (J+"CheckoutService.java", "wanted.merge(i.productId(), i.quantity(), Integer::sum);", "wanted.put(i.productId(), i.quantity());", STORE),
 (J+"CheckoutService.java", "|| !contents(existing).equals(wanted)", "", STORE),
 (J+"Sender.java", 'status.equals("PAYMENT_FAILED")', "true", STORE),
 (J+"Sender.java", 'settled = true where id = ?1 and settled = false', "settled = false where id = ?1", STORE),
 (J+"Sender.java", "ids.forEach(this::send);", "", STORE),
 (J+"StoreResource.java", '.replace("%", "\\\\%")', "", STORE),
 (O, "now == Order.OrderStatus.PENDING;\n", "true;\n", ORDER),
 (O, "if (existing.isPresent()) return existing.get();", "", ORDER),
 (A, "key.current ||= crypto.randomUUID();", "key.current = crypto.randomUUID();", WEB),
 (A, "    key.current = null;\n    setError('');", "    setError('');", WEB),
 (A, "if (!name.trim())", "if (!name)", WEB),
 (A, "disabled={p.stock === 0}", "", WEB),
]
caught = 0
for f, a, b, cmd in M:
    p = pathlib.Path(f); src = p.read_text()
    assert a in src, (f, a)
    p.write_text(src.replace(a, b, 1))
    try:
        r = subprocess.run(cmd, shell=True, capture_output=True, timeout=400)
        ok = r.returncode != 0
        if ok and b"COMPILATION ERROR" in r.stdout: print("did not compile:", a); ok = False
    finally:
        p.write_text(src)
    caught += ok
    print("caught" if ok else "MISSED", a.strip()[:60], flush=True)
print(f"{caught}/{len(M)} planted bugs caught")
