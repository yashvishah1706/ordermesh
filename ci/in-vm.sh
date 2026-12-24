#!/usr/bin/env bash
# Boot a fresh Ubuntu virtual machine with KVM and run the release tests inside it.
# PostgreSQL and Kafka stay on the runner and are reached through SSH tunnels.
set -euo pipefail
work=$(mktemp -d)
curl -fsSL -o "$work/disk.img" https://cloud-images.ubuntu.com/noble/current/noble-server-cloudimg-amd64.img
qemu-img resize "$work/disk.img" 20G
ssh-keygen -q -t ed25519 -N '' -f "$work/key"
printf '#cloud-config\ndisable_root: false\nusers:\n  - name: root\n    ssh_authorized_keys: ["%s"]\n' "$(cat "$work/key.pub")" > "$work/user-data"
echo 'instance-id: ordermesh-test' > "$work/meta-data"
cloud-localds "$work/seed.img" "$work/user-data" "$work/meta-data"
sudo qemu-system-x86_64 -enable-kvm -cpu host -smp 2 -m 6144 -display none -daemonize \
  -drive "file=$work/disk.img,if=virtio" -drive "file=$work/seed.img,if=virtio,format=raw" \
  -nic user,model=virtio-net-pci,hostfwd=tcp:127.0.0.1:2222-:22 -serial "file:$work/console.log"
opts=(-i "$work/key" -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR)
for _ in $(seq 60); do ssh "${opts[@]}" -p 2222 root@127.0.0.1 true 2>/dev/null && break; sleep 5; done
ssh "${opts[@]}" -p 2222 root@127.0.0.1 'cloud-init status --wait >/dev/null || true; mkdir -p /src'
tar -C "$PWD" --exclude=.git -cz . | ssh "${opts[@]}" -p 2222 root@127.0.0.1 'tar -C /src -xz'
ssh "${opts[@]}" -p 2222 -R 5432:localhost:5432 -R 9092:localhost:9092 -o ExitOnForwardFailure=yes root@127.0.0.1 '
  set -e
  # ssh stays open while anything still uses a tunnel, so stop the services however this ends
  trap "for s in order payment inventory shipping; do ordermeshctl stop \$s 2>/dev/null || true; done" EXIT
  export DEBIAN_FRONTEND=noninteractive HOME=/root
  apt-get update -q >/dev/null
  apt-get install -y -q openjdk-21-jre-headless dpkg-dev golang-go qemu-user-static python3-pytest python3-venv python3-dev gcc postgresql-client >/dev/null
  python3 -m venv --system-site-packages /opt/salt && /opt/salt/bin/pip install -q salt && ln -s /opt/salt/bin/salt-call /usr/local/bin/salt-call
  /src/ci/release-tests.sh
  test "$(systemd-detect-virt)" = kvm && echo "ran inside a KVM virtual machine"'
