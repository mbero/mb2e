#!/bin/sh
# Renders every Kustomize folder and checks that the database init script matches the compose copy.
# Needs kubectl; kubeconform, when present, also checks each object against the Kubernetes schema.
set -eu
cd "$(dirname "$0")"
cmp -s base/init-roles.sh ../postgres/init-roles.sh || { echo "base/init-roles.sh differs from deploy/postgres/init-roles.sh" >&2; exit 1; }
for dir in overlays/mb2e overlays/mb2e-staging lab monitoring; do
    out=$(kubectl kustomize "$dir")
    if command -v kubeconform >/dev/null 2>&1; then
        printf '%s\n' "$out" | kubeconform -strict -summary -
    fi
    echo "$dir: $(printf '%s\n' "$out" | grep -c '^kind:') objects"
done
