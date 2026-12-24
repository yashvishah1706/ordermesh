# OrderMesh releases: packaging, deployment gates, rollback

Debian packages for four OrderMesh services, a local apt repository, a SaltStack state for first
install, a deploy script with health, order and latency gates, automatic rollback, a Perl log triage
script, a Go load probe (x86-64 and ARM64) and Pytest suites. See TEST_PLAN.md.

## Run (Ubuntu 24.04 test machine, as root)
Needs Java 21, Maven, Go, Salt, dpkg-dev, PostgreSQL (role `ordermesh`/`ordermesh`; databases
orderdb, paymentdb, inventorydb, shippingdb) and Kafka on localhost:9092. This installs system packages.

    mvn -f ../pom.xml -DskipTests package
    ./setup.sh && tests/releases.sh
    python3 -m pytest tests
    python3 tests/mutants.py
    ./deploy.sh order 1.1.0

## Results (one 2-core x86 machine, test data)
- 26 tests pass; 11 of 11 planted bugs caught
- 4 of 4 bad releases stopped: 3 rolled back (unreachable database, unreachable broker, slow), 1 refused (missing dependency)
- 10 of 10 good deployments accepted
- Order service memory: 387/375 MB with default Java settings, 329/341 MB with the tuned ones (two rounds), p95 no worse

## Limits
- One machine, no systemd (`ordermeshctl` manages processes), no containers or virtual machines used
- Bad releases were written for these tests; all are the same application code with different settings or dependencies
- ARM64 runs under the QEMU emulator only, and only the probe is a native binary (services are Java)
- Salt was used for installation, not for upgrades or rollback
- CI: the GitHub Actions workflow passed (26 tests), and so did the Jenkinsfile, run in a temporary Jenkins on a GitHub
  runner (`ci/run-jenkinsfile.sh`); there is no standing Jenkins server
- The apt repository is local and unsigned
