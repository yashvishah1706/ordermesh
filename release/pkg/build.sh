#!/usr/bin/env bash
# Build Debian packages into a local apt repository. Usage: build.sh VERSION [FAULT] [SERVICE...]
# FAULT creates a deliberately bad release for the deployment tests: none, db, events, slow, dependency.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); root=$here/../..
repo=${REPO:-/var/lib/ordermesh/repo}
version=$1 fault=${2:-none}
shift $(( $# > 1 ? 2 : 1 ))
services=("$@"); [[ ${#services[@]} -gt 0 ]] || services=(order payment inventory shipping)
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
chmod 755 "$work"; mkdir -p "$repo"

deb() {  # name arch depends dir
  mkdir -p "$4/DEBIAN"
  printf 'Package: %s\nVersion: %s\nArchitecture: %s\nMaintainer: Yashvi Shah <yashvishah1921@gmail.com>\nDepends: %s\nDescription: OrderMesh %s\n' \
    "$1" "$version" "$2" "$3" "$1" > "$4/DEBIAN/control"
  dpkg-deb --root-owner-group --build "$4" "$repo/$1_${version}_$2.deb" >/dev/null
}

declare -A port=([order]=8081 [payment]=8082 [inventory]=8083 [shipping]=8085)
for svc in "${services[@]}"; do
  d=$work/$svc; mkdir -p "$d/opt/ordermesh"
  cp "$root/$svc-service/target/$svc-service-1.0.0.jar" "$d/opt/ordermesh/$svc.jar"
  {
    echo "SERVER_PORT=${port[$svc]}"
    echo 'JAVA_OPTS="-Xmx300m -XX:+UseSerialGC"'
    echo 'LOGGING_LEVEL_COM_ORDERMESH=INFO'
    case $fault in
      db) echo 'DB_HOST=db.invalid' ;;
      events) echo 'KAFKA_BOOTSTRAP=localhost:1' ;;
      slow) echo 'SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE=1'; echo 'SERVER_TOMCAT_THREADS_MAX=1'; echo 'SPRING_JPA_SHOWSQL=true'; echo 'JAVA_OPTS="-Xmx300m -Xint"' ;;
    esac
  } > "$d/opt/ordermesh/$svc.env"
  depends='openjdk-21-jre-headless, ordermesh-ctl'
  [[ $fault == dependency ]] && depends+=', ordermesh-schema (>= 9.0)'
  deb "ordermesh-$svc" all "$depends" "$d"
done

if [[ ! -e $repo/ordermesh-ctl_1.0.0_all.deb ]]; then
  want=$version; version=1.0.0
  install -Dm755 "$here/ordermeshctl" "$work/ctl/usr/bin/ordermeshctl"
  deb ordermesh-ctl all 'bash, util-linux' "$work/ctl"
  for arch in amd64 arm64; do
    (cd "$here/../probe" && CGO_ENABLED=0 GOOS=linux GOARCH=$arch go build -trimpath -o "$work/probe-$arch/usr/bin/ordermesh-probe" .)
    deb ordermesh-probe "$arch" '' "$work/probe-$arch"
  done
  version=$want
fi

(cd "$repo" && dpkg-scanpackages --multiversion . 2>/dev/null > Packages)
