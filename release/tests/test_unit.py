import json
import shutil
import subprocess

import pytest

import gate
from conftest import ROOT

BASE = {"requests": 400, "errors": 0, "p95_ms": 100}


@pytest.mark.parametrize("errors,p95,passes", [
    (0, 100, True),
    (0, 200, True),    # exactly twice the baseline
    (0, 201, False),
    (1, 100, False),
])
def test_verdict(errors, p95, passes):
    now = {"requests": 400, "errors": errors, "p95_ms": p95}
    assert (gate.verdict(BASE, now) == []) is passes


def test_fast_baseline_gets_fixed_slack():
    base = {"requests": 1, "errors": 0, "p95_ms": 10}
    assert gate.verdict(base, {**base, "p95_ms": 60}) == []
    assert gate.verdict(base, {**base, "p95_ms": 61})


@pytest.mark.parametrize("line,cause", [
    ("Caused by: java.net.UnknownHostException: db.invalid", "database_host"),
    ('FATAL: password authentication failed for user "ordermesh"', "database_login"),
    ("Web server failed to start. Port 8081 was already in use.", "port_in_use"),
    ("java.lang.OutOfMemoryError: Java heap space", "out_of_memory"),
    ("WARN Connection to node -1 (localhost/127.0.0.1:1) could not be established.", "kafka_unreachable"),
])
def test_triage_names_the_cause(line, cause):
    out = subprocess.run(["perl", ROOT / "triage.pl"], input=f"INFO start\n{line}\n", capture_output=True, text=True)
    assert out.stdout.startswith(f"cause={cause} count=1")
    assert out.returncode == 0


def test_triage_unknown_log():
    out = subprocess.run(["perl", ROOT / "triage.pl"], input="INFO fine\n", capture_output=True, text=True)
    assert (out.stdout.strip(), out.returncode) == ("cause=unknown", 1)


@pytest.mark.skipif(not shutil.which("qemu-aarch64-static"), reason="needs qemu-user-static")
def test_arm64_package_runs(tmp_path):
    deb = "/var/lib/ordermesh/repo/ordermesh-probe_1.0.0_arm64.deb"
    subprocess.run(["dpkg-deb", "-x", deb, tmp_path], check=True)
    binary = tmp_path / "usr/bin/ordermesh-probe"
    assert binary.read_bytes()[18:20] == b"\xb7\x00"  # ELF machine type AArch64
    out = subprocess.run(["qemu-aarch64-static", binary, "-n", "20", "-c", "2"], capture_output=True,
                         text=True, check=True, timeout=120)
    result = json.loads(out.stdout)
    assert (result["arch"], result["requests"], result["errors"]) == ("arm64", 20, 0)
