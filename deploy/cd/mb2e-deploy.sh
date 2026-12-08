#!/bin/sh
# Deploys one commit of mb2e on the host and rolls back when the new version is not healthy.
# Runs as root through sudo from mb2e-deploy-gate.sh; install with deploy/cd/install.sh.
#   mb2e-deploy <40-character commit SHA>   < tar of docker-compose.yml and deploy/ of that commit
# Steps: check the input, pull the image, back up the database, install the files, start, wait for health;
# on failure the previous image and files come back. One "step=cd" line per run goes to the journal.
set -eu
umask 077

DEPLOY_DIR="<deploy-dir>"
IMAGE="ghcr.io/mbero/mb2e"
HEALTH_URL="http://127.0.0.1:8080/healthz"
HEALTH_WAIT_SECONDS="${MB2E_HEALTH_WAIT_SECONDS:-150}"
KEEP_IMAGES=3
MAX_TAR_BYTES=20000000
COMPOSE="docker compose -f docker-compose.yml -f deploy/docker-compose.mikrus.yml"

sha="${1:-}"
log() { logger -t mb2e-deploy "$*"; echo "$*"; }
fail() { log "step=cd outcome=failed sha=${sha:--} reason=\"$1\""; exit 1; }

case "$sha" in *[!0-9a-f]*|"") fail "the argument is not a commit SHA" ;; esac
[ "${#sha}" -eq 40 ] || fail "the argument is not a 40-character commit SHA"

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
mkdir "$work/new" "$work/previous"
tar -xf "$work/files.tar" -C "$work/new"
[ -f "$work/new/docker-compose.yml" ] && [ -f "$work/new/deploy/docker-compose.mikrus.yml" ] \
    || fail "the file archive misses docker-compose.yml or deploy/docker-compose.mikrus.yml"

log "step=cd outcome=started sha=$sha"
docker image inspect "$IMAGE:$sha" >/dev/null 2>&1 || docker pull -q "$IMAGE:$sha" >/dev/null \
    || fail "the image $IMAGE:$sha cannot be pulled"

cd "$DEPLOY_DIR"
sh deploy/backup/backup-database.sh || fail "the database backup failed"

previous_image=$(docker image inspect -f '{{.Id}}' mb2e:prod 2>/dev/null || true)
tar -cf "$work/previous/files.tar" docker-compose.yml deploy

healthy() {
    waited=0
    while [ "$waited" -lt "$HEALTH_WAIT_SECONDS" ]; do
        state=$(docker inspect -f '{{.State.Health.Status}}' mb2e-mb2e-1 2>/dev/null || echo missing)
        if [ "$state" = healthy ] && curl -fsS -o /dev/null "$HEALTH_URL"; then
            return 0
        fi
        # A container that keeps restarting or is marked unhealthy will not recover: stop waiting.
        restarts=$(docker inspect -f '{{.RestartCount}}' mb2e-mb2e-1 2>/dev/null || echo 0)
        if [ "$state" = unhealthy ] || [ "$restarts" -gt 2 ]; then
            return 1
        fi
        sleep 5
        waited=$((waited + 5))
    done
    return 1
}

tar -xf "$work/files.tar" -C "$DEPLOY_DIR"
docker tag "$IMAGE:$sha" mb2e:prod
$COMPOSE up -d mb2e >/dev/null 2>&1 || true
if ! healthy; then
    log "step=cd outcome=rolling_back sha=$sha reason=\"the new version is not healthy\""
    tar -xf "$work/previous/files.tar" -C "$DEPLOY_DIR"
    [ -n "$previous_image" ] && docker tag "$previous_image" mb2e:prod
    $COMPOSE up -d mb2e >/dev/null 2>&1 || true
    if healthy; then
        fail "not healthy; the previous version runs again"
    fi
    fail "not healthy, and the previous version is not healthy either"
fi

mkdir -p deploy-state
[ -f deploy-state/current ] && cp deploy-state/current deploy-state/previous
echo "$sha" > deploy-state/current

# Keep the newest images for a rollback; an image that a container uses is never removed.
docker images "$IMAGE" --format '{{.CreatedAt}}\t{{.Tag}}' | sort -r | awk -F'\t' -v keep="$KEEP_IMAGES" 'NR > keep {print $2}' \
    | while read -r old; do docker rmi "$IMAGE:$old" >/dev/null 2>&1 || true; done

log "step=cd outcome=deployed sha=$sha"
