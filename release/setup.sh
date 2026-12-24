#!/usr/bin/env bash
# Build release 1.0.0, add the local apt repository, install and start all services.
# Needs PostgreSQL (role and databases from the README) and Kafka already running.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=${REPO:-/var/lib/ordermesh/repo}
rm -rf "$repo"
"$here/pkg/build.sh" 1.0.0
echo "deb [trusted=yes] file:$repo ./" > /etc/apt/sources.list.d/ordermesh.list
apt-get update -q -o Dir::Etc::sourcelist=/etc/apt/sources.list.d/ordermesh.list -o Dir::Etc::sourceparts=- -o APT::Get::List-Cleanup=0 >/dev/null
salt-call --local --file-root="$here/salt" --retcode-passthrough state.apply ordermesh
