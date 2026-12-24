"""Release, rollback and dependency tests. Run setup.sh and tests/releases.sh first."""
import pytest

import gate
from conftest import ROOT, installed, sh


def deploy(service, version):
    return sh(ROOT / "deploy.sh", service, version, timeout=600)


def test_good_release_stays(host):
    out = deploy("order", "1.1.0")
    assert out.returncode == 0, out.stdout
    assert installed("ordermesh-order") == "1.1.0"


@pytest.mark.parametrize("service,version,reason,cause", [
    ("order", "1.2.0", "did not become healthy", "database_host"),
    ("payment", "1.3.0", "test order did not complete", "kafka_unreachable"),
    ("order", "1.4.0", "speed or error gate", "unknown"),
])
def test_bad_release_is_rolled_back(host, service, version, reason, cause):
    out = deploy(service, version)
    assert out.returncode == 1, out.stdout
    assert reason in out.stdout and f"cause={cause}" in out.stdout
    assert installed(f"ordermesh-{service}") == "1.0.0"
    assert gate.smoke()[0]


def test_missing_dependency_changes_nothing(host):
    pid = open("/run/ordermesh/order.pid").read()
    out = deploy("order", "1.5.0")
    assert out.returncode == 2, out.stdout
    assert "ordermesh-schema" in out.stdout
    assert installed("ordermesh-order") == "1.0.0"
    assert open("/run/ordermesh/order.pid").read() == pid


def test_second_deploy_is_refused_while_one_runs():
    out = sh("flock", "/run/lock/ordermesh-deploy.lock", ROOT / "deploy.sh", "order", "1.1.0", timeout=60)
    assert out.returncode == 2 and "another deployment" in out.stderr
