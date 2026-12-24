#!/usr/bin/env bash
# Run the release tests inside a container. The jars must already be built.
set -euo pipefail
docker build -q -t ordermesh-testbed -f ci/Dockerfile ci
docker run --rm --network host -v "$PWD:/src" -w /src ordermesh-testbed \
  bash -c 'ci/release-tests.sh && test -f /.dockerenv && echo "ran inside a container"'
