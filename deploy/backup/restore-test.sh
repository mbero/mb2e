#!/bin/sh
# Restores the newest dump into a throw-away PostgreSQL container and compares the number of
# deployments with the live database. The live database is only read.
#   sh deploy/backup/restore-test.sh [dump-file]
set -eu
BACKUP_DIR="${BACKUP_DIR:-/var/backups/mb2e}"
CONTAINER="${CONTAINER:-mb2e-postgres-1}"
IMAGE="$(docker inspect "$CONTAINER" --format '{{.Config.Image}}')"
file="${1:-$(ls -1t "$BACKUP_DIR"/apps-*.dump | head -n 1)}"
test_container="mb2e-restore-test-$$"

trap 'docker rm -f "$test_container" >/dev/null 2>&1 || true' EXIT
docker run -d --name "$test_container" --network none -m 256m \
    -e POSTGRES_HOST_AUTH_METHOD=trust -e POSTGRES_DB=apps "$IMAGE" >/dev/null
until docker exec "$test_container" pg_isready -U postgres -d apps >/dev/null 2>&1; do sleep 1; done
sleep 2  # the image restarts the server once after its first initialisation
until docker exec "$test_container" pg_isready -U postgres -d apps >/dev/null 2>&1; do sleep 1; done

# The roles of the live database do not exist here: restore without owners and grants.
docker exec -i "$test_container" pg_restore -U postgres -d apps --no-owner --no-privileges < "$file"

count() { docker exec "$1" psql -U postgres -d apps -tAc 'SELECT count(*) FROM mb2e.deployments'; }
restored="$(count "$test_container")"
live="$(count "$CONTAINER")"
echo "dump=$(basename "$file") restored=$restored live=$live"
[ "$restored" -gt 0 ] && [ "$restored" -le "$live" ] && echo "outcome=passed" || { echo "outcome=failed"; exit 1; }
