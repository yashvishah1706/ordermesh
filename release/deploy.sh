#!/usr/bin/env bash
# Deploy one service version, check it, and go back to the previous version if a check fails.
# Usage: deploy.sh SERVICE VERSION      Exit codes: 0 deployed, 1 rolled back, 2 nothing changed, 3 rollback failed
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
svc=$1 version=$2 pkg=ordermesh-$1
exec 9>/run/lock/ordermesh-deploy.lock
flock -n 9 || { echo "another deployment is running" >&2; exit 2; }

apt_install() {
  apt-get install -y -q --allow-downgrades -o Dpkg::Use-Pty=0 "$pkg=$1" 9>&- >"/var/log/ordermesh/apt.log" 2>&1
}
restart() {
  ordermeshctl restart "$svc" 9>&-
  python3 -c "
import sys, subprocess; sys.path.insert(0, '$here'); import gate
alive = lambda: subprocess.run(['ordermeshctl', 'status', '$svc'], capture_output=True).returncode == 0
sys.exit(0 if gate.wait_healthy('$svc', alive=alive) else 1)"
}
smoke() {
  python3 -c "import sys; sys.path.insert(0, '$here'); import gate; sys.exit(0 if gate.smoke()[0] else 1)"
}

previous=$(dpkg-query -W -f='${Version}' "$pkg")
echo "deploying $pkg $previous -> $version"
python3 "$here/gate.py" baseline >/dev/null 9>&- || { echo "current system is not healthy; not deploying"; exit 2; }
if ! apt_install "$version"; then
  echo "apt refused the release: $(grep -m1 -E 'Depends|not found|E:' /var/log/ordermesh/apt.log)"
  exit 2
fi

failed=
restart || failed="service did not become healthy"
[[ -n $failed ]] || smoke || failed="a test order did not complete"
[[ -n $failed ]] || python3 "$here/gate.py" check 9>&- >/var/log/ordermesh/gate.json || failed="speed or error gate failed"
if [[ -z $failed ]]; then
  echo "deployed $pkg $version"
  exit 0
fi

echo "FAILED: $failed"
perl "$here/triage.pl" "/var/log/ordermesh/$svc.log" || true
echo "rolling back to $previous"
apt_install "$previous" && restart && smoke || { echo "ROLLBACK FAILED"; exit 3; }
echo "rolled back to $pkg $previous"
exit 1
