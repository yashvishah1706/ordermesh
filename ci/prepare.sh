#!/usr/bin/env bash
# Tools and databases for a disposable Ubuntu 24.04 CI runner. Errors show up on the run page.
set -euo pipefail
log=$(mktemp)
trap 'code=$?; [ $code = 0 ] || tail -8 "$log" | while read -r l; do echo "::error::$l"; done' EXIT
{
  for d in paymentdb inventorydb shippingdb; do
    for _ in $(seq 30); do pg_isready -q -h localhost && break; sleep 2; done
    PGPASSWORD=ordermesh createdb -h localhost -U ordermesh $d
  done
  sudo apt-get update
  sudo apt-get install -y openjdk-21-jre-headless dpkg-dev qemu-user-static python3-pytest python3-venv
  # Salt gets its own environment so pip does not fight the runner's Debian Python packages
  sudo python3 -m venv --system-site-packages /opt/salt
  sudo /opt/salt/bin/pip install salt
  sudo ln -sf /opt/salt/bin/salt-call /usr/local/bin/salt-call
} 2>&1 | tee "$log"
