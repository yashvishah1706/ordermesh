#!/usr/bin/env bash
# Publish one good release and four deliberately bad ones for the deployment tests.
set -euo pipefail
build=$(cd "$(dirname "$0")/.." && pwd)/pkg/build.sh
"$build" 1.1.0 none
"$build" 1.2.0 db order
"$build" 1.3.0 events payment
"$build" 1.4.0 slow order
"$build" 1.5.0 dependency order
apt-get update -q -o Dir::Etc::sourcelist=/etc/apt/sources.list.d/ordermesh.list -o Dir::Etc::sourceparts=- -o APT::Get::List-Cleanup=0 >/dev/null
