#!/bin/sh
# Deploys one commit of mb2e to the k3s cluster and rolls back when the new version is not healthy.
# Runs as root through sudo from mb2e-deploy-gate.sh; install with: TARGET=k8s sh deploy/cd/install.sh "<key>"
#   mb2e-deploy <40-character commit SHA>   < tar of docker-compose.yml and deploy/ of that commit
# Steps: check the input, pull the image, back up the database, apply the overlay of the commit with the image
# of the commit, wait for the rollout and /healthz; on failure "rollout undo". One "step=cd" line per run.
set -eu
umask 077
# k3s lives in /usr/local/bin, which some callers (cron, a bare root shell) leave out of PATH.
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export PATH

DEPLOY_DIR="<deploy-dir>"
IMAGE="ghcr.io/mbero/mb2e"
# sudo drops the environment, so these overrides work only for root, for a rehearsal in another namespace.
NAMESPACE="${MB2E_DEPLOY_NAMESPACE:-mb2e}"
OVERLAY="${MB2E_DEPLOY_OVERLAY:-overlays/mb2e}"
HEALTH_WAIT_SECONDS="${MB2E_HEALTH_WAIT_SECONDS:-360}"
MAX_TAR_BYTES=20000000
K="k3s kubectl"

sha="${1:-}"
log() { logger -t mb2e-deploy "$*"; echo "$*"; }
fail() { log "step=cd outcome=failed target=k8s namespace=$NAMESPACE sha=${sha:--} reason=\"$1\""; exit 1; }

case "$sha" in *[!0-9a-f]*|"") fail "the argument is not a commit SHA" ;; esac
[ "${#sha}" -eq 40 ] || fail "the argument is not a 40-character commit SHA"
# A rehearsal may name another image, for example one that exits at start, to test the rollback.
ref="${MB2E_DEPLOY_IMAGE_REF:-$IMAGE:$sha}"

exec 9>/run/lock/mb2e-deploy.lock
flock -n 9 || fail "another deploy is running"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
head -c "$MAX_TAR_BYTES" > "$work/files.tar"
[ "$(wc -c < "$work/files.tar")" -lt "$MAX_TAR_BYTES" ] || fail "the file archive is too large"
# Only docker-compose.yml and deploy/ may arrive, with relative paths.
tar -tf "$work/files.tar" > "$work/list" || fail "the file archive cannot be read"
if grep -vE '^(docker-compose\.yml|deploy/[A-Za-z0-9._/-]*)$' "$work/list" | grep -q . \
        || grep -q '\.\.' "$work/list"; then
    fail "the file archive holds a path outside docker-compose.yml and deploy/"
fi
mkdir "$work/new" "$work/kustomize"
tar -xf "$work/files.tar" -C "$work/new"
[ -f "$work/new/deploy/k8s/$OVERLAY/kustomization.yaml" ] || fail "the file archive misses deploy/k8s/$OVERLAY"

log "step=cd outcome=started target=k8s namespace=$NAMESPACE sha=$sha"
k3s crictl pull "$ref" >/dev/null 2>&1 || fail "the image $ref cannot be pulled"

# Only production dumps go to the backup folder that leaves the host.
cd "$DEPLOY_DIR"
if [ "$NAMESPACE" = mb2e ]; then
    KUBE_NAMESPACE="$NAMESPACE" sh deploy/backup/backup-database.sh || fail "the database backup failed"
else
    KUBE_NAMESPACE="$NAMESPACE" BACKUP_DIR="/var/backups/mb2e-$NAMESPACE" STRYCH_KEY=/nonexistent \
        sh deploy/backup/backup-database.sh || fail "the database backup failed"
fi

# A one-file overlay on top of the overlay of the commit sets the image; no text replacement.
# The values are quoted: a tag such as 1.37 or an all-digit SHA would otherwise be a number.
cat > "$work/kustomize/kustomization.yaml" <<EOF
apiVersion: kustomize.config.k8s.io/v1beta1
kind: Kustomization
resources:
  - ../new/deploy/k8s/$OVERLAY
images:
  - name: "$IMAGE"
    newName: "${ref%:*}"
    newTag: "${ref##*:}"
EOF

healthy() {
    waited=0
    while [ "$waited" -lt "$HEALTH_WAIT_SECONDS" ]; do
        if $K -n "$NAMESPACE" rollout status deployment/mb2e --timeout=5s >/dev/null 2>&1; then
            version=$($K -n "$NAMESPACE" exec deploy/mb2e -- curl -fsS http://127.0.0.1:8080/healthz 2>/dev/null \
                | sed -n 's/.*"version":"\([0-9a-f]*\)".*/\1/p')
            # An empty argument accepts any version: the rollback target may run the tag "main".
            if [ -z "$1" ] || [ "$version" = "$1" ]; then return 0; fi
        fi
        # A pod that keeps restarting will not recover: stop waiting.
        restarts=$($K -n "$NAMESPACE" get pods -l app=mb2e \
            -o jsonpath='{range .items[*]}{.status.containerStatuses[0].restartCount}{"\n"}{end}' 2>/dev/null \
            | sort -n | tail -n 1)
        [ "${restarts:-0}" -gt 2 ] && return 1
        sleep 5
        waited=$((waited + 10))
    done
    return 1
}

previous=$($K -n "$NAMESPACE" get deployment mb2e -o jsonpath='{.spec.template.spec.containers[0].image}' \
    2>/dev/null || true)
$K apply -k "$work/kustomize" >/dev/null || fail "kubectl apply failed"
expected="$sha"
[ -z "${MB2E_DEPLOY_IMAGE_REF:-}" ] || expected=""
if ! healthy "$expected"; then
    log "step=cd outcome=rolling_back target=k8s namespace=$NAMESPACE sha=$sha reason=\"the new version is not healthy\""
    [ -n "$previous" ] || fail "not healthy, and no previous version exists"
    $K -n "$NAMESPACE" rollout undo deployment/mb2e >/dev/null || fail "rollout undo failed"
    if healthy ""; then
        fail "not healthy; the previous version $previous runs again"
    fi
    fail "not healthy, and the previous version is not healthy either"
fi

# Production only: the files of the running version stay on the host for the backup scripts.
if [ "$NAMESPACE" = mb2e ]; then
    tar -xf "$work/files.tar" -C "$DEPLOY_DIR"
    mkdir -p deploy-state
    [ -f deploy-state/current ] && cp deploy-state/current deploy-state/previous
    echo "$sha" > deploy-state/current
fi
log "step=cd outcome=deployed target=k8s namespace=$NAMESPACE sha=$sha"
