#!/bin/sh
# Creates the PostgreSQL role "grafana", or sets its password again. The role may only read the
# deployment history of mb2e. Run it on the host after the mb2e compose runs:
#   sh deploy/observability/create-grafana-role.sh
# The password comes from ./secrets/grafana_db_password on standard input, never on a command line.
set -eu
cd "$(dirname "$0")"
password_file=secrets/grafana_db_password
[ -s "$password_file" ] || { echo "missing $password_file" >&2; exit 1; }

# The first input line is the password; psql reads the SQL that follows it.
{ head -n 1 "$password_file"; echo; cat <<'SQL'; } |
DO $$ BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'grafana') THEN
    CREATE ROLE grafana LOGIN;
  END IF;
END $$;
ALTER ROLE grafana PASSWORD :'password';
ALTER ROLE grafana SET default_transaction_read_only = on;
GRANT CONNECT ON DATABASE apps TO grafana;
GRANT USAGE ON SCHEMA mb2e TO grafana;
GRANT SELECT ON mb2e.deployments TO grafana;
SQL
    docker exec -i mb2e-postgres-1 sh -c \
        'IFS= read -r pw; exec psql -q -v ON_ERROR_STOP=1 -U postgres -d apps --set=password="$pw" -f -'
echo "role grafana ready"
