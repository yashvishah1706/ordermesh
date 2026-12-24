#!/usr/bin/env bash
# Install release 1.0.0 and run every release test. Run as root on a disposable Ubuntu machine,
# container or virtual machine that can reach PostgreSQL and Kafka on localhost.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p /run/lock /var/log/ordermesh
release/setup.sh
release/tests/releases.sh
python3 -m pytest -p no:cacheprovider release/tests
echo "machine=$(uname -m) virtualization=$(systemd-detect-virt 2>/dev/null || true) probe=$(ordermesh-probe -n 20 -c 2)"
