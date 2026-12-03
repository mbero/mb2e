package io.github.mbero.mb2e.adapter.out.persistence;

import io.github.mbero.mb2e.domain.port.out.StoreFailure;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;

/** Brings the schema of mb2e in a PostgreSQL database to the newest migration in {@code db/migration}. */
public final class DatabaseSchema {

    private DatabaseSchema() {
    }

    /**
     * Creates the schema when it is missing and applies every migration that it does not have yet.
     *
     * @throws StoreFailure when the database cannot be reached or a migration fails
     */
    public static void migrate(DataSource dataSource, String schema) {
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                    .locations("classpath:db/migration").load().migrate();
        } catch (FlywayException failure) {
            throw new StoreFailure("The schema '" + schema + "' cannot be migrated", failure);
        }
    }
}
