-- The deployment history of the server mode. Flyway runs this in the schema of mb2e.
CREATE TABLE deployments (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    finished_at   TIMESTAMPTZ NOT NULL,
    outcome       TEXT        NOT NULL,
    trigger_name  TEXT        NOT NULL,
    attempts      INTEGER     NOT NULL,
    source_commit TEXT,
    target_commit TEXT,
    cause         TEXT
);
