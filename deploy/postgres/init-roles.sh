#!/bin/sh
# Runs once, when the PostgreSQL volume is empty. It creates one role and one schema per service in the
# database "apps". Each password comes from a file, so no password is in the compose file or in this script.
set -eu

create() {
    role="$1"
    password="$(cat "$2")"
    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
        --set=role="$role" --set=password="$password" <<'SQL'
CREATE ROLE :"role" LOGIN PASSWORD :'password';
CREATE SCHEMA :"role" AUTHORIZATION :"role";
ALTER ROLE :"role" SET search_path = :"role";
REVOKE ALL ON SCHEMA public FROM :"role";
SQL
}

create mb2e /run/secrets/mb2e_db_password
if [ -f /run/secrets/mbve_db_password ]; then
    create mbve /run/secrets/mbve_db_password
fi
