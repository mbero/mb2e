#!/bin/sh
# Dumps the database "apps" (schemas mb2e and mbve) into BACKUP_DIR and keeps KEEP_DAYS days of dumps.
# When the Mikrus backup key exists, it also sends the folder to the Strych backup server with rsnappush.
# Run it from cron as root: see mb2e-backup.cron beside this file.
# The dump holds no role passwords: they are global objects, and pg_dump of one database skips them.
set -eu
BACKUP_DIR="${BACKUP_DIR:-/var/backups/mb2e}"
KEEP_DAYS="${KEEP_DAYS:-14}"
CONTAINER="${CONTAINER:-mb2e-postgres-1}"
# Set KUBE_NAMESPACE (for example "mb2e") when PostgreSQL runs as the pod postgres-0 of the k3s cluster.
KUBE_NAMESPACE="${KUBE_NAMESPACE:-}"
STRYCH_KEY="${STRYCH_KEY:-/backup_key}"
STRYCH_TARGET="${STRYCH_TARGET:-strych.mikr.us:~/mb2e-db/}"

log() { logger -t mb2e-backup "$*"; echo "$*"; }
fail() { log "outcome=failed reason=\"$*\""; exit 1; }

umask 077
mkdir -p "$BACKUP_DIR"
file="$BACKUP_DIR/apps-$(date -u +%Y%m%dT%H%M%SZ).dump"

# The local socket of the container trusts the superuser, so no password is needed.
if [ -n "$KUBE_NAMESPACE" ]; then
    k3s kubectl -n "$KUBE_NAMESPACE" exec postgres-0 -- pg_dump -U postgres -d apps -Fc > "$file.part" \
        || { rm -f "$file.part"; fail "pg_dump"; }
else
    docker exec "$CONTAINER" pg_dump -U postgres -d apps -Fc > "$file.part" || { rm -f "$file.part"; fail "pg_dump"; }
fi
# A custom-format dump starts with "PGDMP"; anything else is an error message.
[ "$(head -c 5 "$file.part")" = "PGDMP" ] || { rm -f "$file.part"; fail "not a dump"; }
mv "$file.part" "$file"
find "$BACKUP_DIR" -name 'apps-*.dump' -mtime +"$KEEP_DAYS" -delete

remote=skipped
if [ -r "$STRYCH_KEY" ] && command -v rsnappush >/dev/null 2>&1; then
    rsnappush "$BACKUP_DIR" "$STRYCH_TARGET" >/dev/null 2>&1 && remote=sent || fail "rsnappush"
fi
log "outcome=done file=$(basename "$file") bytes=$(wc -c < "$file") remote=$remote"
