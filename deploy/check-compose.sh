#!/bin/sh
# Renders the compose files that the server runs, and checks which service receives the k3s secrets.
# CI has no .env and no secret files, so the script makes empty ones for the render and removes them again.
set -eu
cd "$(dirname "$0")/.."
made=""
cleanup() { [ -z "$made" ] || rm -f $made; }
trap cleanup EXIT
for f in .env \
    $(sed -n 's#^ *file: \./\(secrets/.*\)#\1#p' docker-compose.yml) \
    $(sed -n 's#^ *file: \./\(secrets/.*\)#deploy/observability/\1#p' deploy/observability/docker-compose.yml); do
    [ -e "$f" ] || { mkdir -p "$(dirname "$f")"; : > "$f"; made="$made $f"; }
done
docker compose -f docker-compose.yml -f deploy/docker-compose.mikrus.yml config -q
echo "mb2e compose: valid"
docker compose -f deploy/observability/docker-compose.yml config --format json | python3 -c '
import json, sys
services = json.load(sys.stdin)["services"]
holders = sorted(name for name, s in services.items()
                 if any(x["source"].startswith("k8s_") for x in s.get("secrets") or []))
print("observability compose: valid; k3s secrets in", holders)
sys.exit(0 if holders == ["alloy"] else "only alloy may receive the k3s secrets")
'
