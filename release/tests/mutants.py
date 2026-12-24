"""Plant one bug at a time and check that the matching tests fail. Run after setup.sh and releases.sh."""
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
U = "tests/test_unit.py"
D = "tests/test_deploy.py::"
M = [
    ("gate.py", 'if now["errors"]:', "if False:", U),
    ("gate.py", 'now["p95_ms"] > limit', 'now["p95_ms"] >= limit', U),
    ("gate.py", "factor=2.0", "factor=3.0", U),
    ("gate.py", "slack_ms=50", "slack_ms=500", U),
    ("triage.pl", "UnknownHostException|", "", U),
    ("triage.pl", "password authentication failed", "password rejected", U),
    ("triage.pl", "exit 1;", "exit 0;", U),
    ("deploy.sh", '[[ -n $failed ]] || smoke || failed="a test order did not complete"', "", D + "test_bad_release_is_rolled_back[payment-1.3.0-test order did not complete-kafka_unreachable]"),
    ("deploy.sh", '|| failed="speed or error gate failed"', "|| true", D + "test_bad_release_is_rolled_back[order-1.4.0-speed or error gate-unknown]"),
    ("deploy.sh", 'apt_install "$previous" && restart', "restart", D + "test_bad_release_is_rolled_back[order-1.2.0-did not become healthy-database_host]"),
    ("deploy.sh", "flock -n 9 ||", "true ||", D + "test_second_deploy_is_refused_while_one_runs"),
]
caught = 0
for i, (name, old, new, test) in enumerate(M):
    path = ROOT / name
    original = path.read_text()
    assert original.count(old) == 1, f"mutant {i} does not apply"
    try:
        path.write_text(original.replace(old, new))
        p = subprocess.run(["python3", "-m", "pytest", "-q", "-p", "no:cacheprovider", test], cwd=ROOT,
                           capture_output=True, text=True, timeout=400)
        killed = p.returncode == 1  # tests ran and failed
    except subprocess.TimeoutExpired:
        killed = True
    finally:
        path.write_text(original)
    caught += killed
    print(f"{i:2} {'caught' if killed else 'SURVIVED'} {name}: {old[:40]!r}", flush=True)
print(f"{caught}/{len(M)} planted bugs caught")
