"""Plants one bug at a time; the integration tests must fail for each.  python3 bench/mutants.py"""
import subprocess, sys
from pathlib import Path
S = Path(__file__).parent.parent / "src/main/java/com/ordermesh/purchases"
M = [("Tax.java", "RoundingMode.HALF_EVEN).longValueExact();\n            return new Split(net", "RoundingMode.HALF_UP).longValueExact();\n            return new Split(net", "inclusive tax rounds half-up"),
     ("Tax.java", "effective_to > ?) ORDER BY effective_from DESC", "effective_to >= ?) ORDER BY effective_from ASC", "old and new rule overlap on change day"),
     ("Tax.java", "        cache.clear();\n        db.update(", "        db.update(", "rule change not seen while cached"),
     ("Ledger.java", "if (done + grossMinor > gross)", "if (done + grossMinor > gross + 1000)", "refund limit loosened"),
     ("Ledger.java", "kind <> 'REFUND' FOR UPDATE", "kind <> 'REFUND'", "refunds not locked against each other"),
     ("Ledger.java", "new Object[]{id, \"tax_payable:\" + country, currency, -tax}));", "new Object[]{id, \"tax_payable:\" + country, currency, tax}));", "journal tax sign wrong"),
     ("Downstream.java", "if (reporting.update(\"INSERT INTO applied (purchase_id) VALUES (?) ON CONFLICT DO NOTHING\", e.get(\"purchaseId\").asLong()) == 0) return;", "reporting.update(\"INSERT INTO applied (purchase_id) VALUES (?) ON CONFLICT DO NOTHING\", e.get(\"purchaseId\").asLong());", "reporting counts repeats twice"),
     ("Downstream.java", "if (taxFailures.getAndUpdate(n -> Math.max(0, n - 1)) > 0) throw", "if (taxFailures.getAndSet(0) > 0) return; if (false) throw", "failed tax deliveries skipped"),
     ("Subscriptions.java", "WHERE id = ? AND renewals = ?\",", "WHERE id = ? AND renewals >= ?\",", "renewal counter can move twice"),
     ("OutboxRelay.java", "s.setRollbackOnly();", "", "failed sends marked as sent")]
caught = 0
for f, old, new, name in M:
    p = S / f; src = p.read_text(); assert src.count(old) == 1, name
    p.write_text(src.replace(old, new))
    try:
        r = subprocess.run(["mvn", "-q", "test", "-Dtest=LedgerIT"], cwd=S.parents[4], capture_output=True, text=True)
    finally:
        p.write_text(src)
    caught += r.returncode != 0
    print(("caught " if r.returncode else "MISSED ") + name, flush=True)
print(f"{caught}/{len(M)} planted bugs caught")
