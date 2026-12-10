#!/bin/sh
# Writes the OOM kills that the kernel counted per cgroup as Prometheus text for the textfile collector of Alloy.
# cAdvisor reads OOM kills from the kernel log, which an LXC container lacks; memory.events has them for every
# cgroup: the root of the server, each Docker container and each k3s pod. A counter starts at 0 with its cgroup.
set -eu
OUT_DIR="${OUT_DIR:-/var/lib/node-exporter-textfile}"
CG=/sys/fs/cgroup
mkdir -p "$OUT_DIR"
tmp="$OUT_DIR/.oom.prom.$$"
trap 'rm -f "$tmp"' EXIT

kills() { awk '$1 == "oom_kill" { print $2 }' "$1/memory.events" 2>/dev/null || true; }
line() { n=$(kills "$2"); [ -z "$n" ] || printf 'vps_oom_kills_total{cgroup="%s"} %s\n' "$1" "$n"; }

{
    echo '# HELP vps_oom_kills_total OOM kills that the kernel counted in a cgroup of the server.'
    echo '# TYPE vps_oom_kills_total counter'
    line "/" "$CG"
    line "kubepods" "$CG/kubepods"
    if command -v docker >/dev/null 2>&1; then
        docker ps --no-trunc --format '{{.ID}} {{.Names}}' | while read -r id name; do
            line "docker/$name" "$CG/system.slice/docker-$id.scope"
        done
    fi
    if [ -x /usr/local/bin/k3s ] && [ -d "$CG/kubepods" ]; then
        /usr/local/bin/k3s kubectl get pods -A --request-timeout=5s \
            -o jsonpath='{range .items[*]}{.metadata.uid} {.metadata.namespace}/{.metadata.name}{"\n"}{end}' 2>/dev/null |
        while read -r uid pod; do
            dir=$(find "$CG/kubepods" -maxdepth 2 -type d -name "pod$uid" | head -n 1)
            [ -z "$dir" ] || line "k3s/$pod" "$dir"
        done
    fi
} > "$tmp"
chmod 644 "$tmp"
mv "$tmp" "$OUT_DIR/oom.prom"
