import subprocess
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))


def sh(*args, **kw):
    return subprocess.run(args, capture_output=True, text=True, **kw)


def installed(pkg):
    return sh("dpkg-query", "-W", "-f=${Version}", pkg).stdout


def sql(db, query):
    return sh("psql", f"postgresql://ordermesh:ordermesh@localhost/{db}", "-tAc", query, check=True).stdout.strip()


@pytest.fixture
def host():
    """Put every service back on 1.0.0 after a test that deploys."""
    yield
    for svc in ("order", "payment"):
        if installed(f"ordermesh-{svc}") != "1.0.0":
            sh("apt-get", "install", "-y", "-q", "--allow-downgrades", f"ordermesh-{svc}=1.0.0", check=True)
            sh("ordermeshctl", "restart", svc)
            import gate
            assert gate.wait_healthy(svc)
