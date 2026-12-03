package io.github.mbero.mb2e.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mbero.mb2e.domain.model.Deployment;
import io.github.mbero.mb2e.domain.port.out.StoreFailure;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

class PostgresDeploymentHistoryTest {

    private static Deployment deployment(int n, String outcome, String cause) {
        return new Deployment(Instant.parse("2026-11-26T10:00:00Z").plusSeconds(n), outcome, "webhook", 1,
                "src" + n, "dst" + n, cause);
    }

    private static PostgresDeploymentHistory migrated(PGSimpleDataSource source, int keep) {
        DatabaseSchema.migrate(source, source.getCurrentSchema());
        return new PostgresDeploymentHistory(source, keep);
    }

    @Test
    void theNewestDeploymentComesFirstWithEveryFieldIntact() {
        PostgresDeploymentHistory history = migrated(TestDatabase.freshSchema(), 500);
        history.record(deployment(1, "deployed", null));
        history.record(deployment(2, "failed", "Git failed\nłódź: token expired"));
        assertThat(history.newest(10)).containsExactly(deployment(2, "failed", "Git failed\nłódź: token expired"),
                deployment(1, "deployed", null));
    }

    @Test
    void anEmptyHistoryGivesAnEmptyListAndANegativeLimitGivesNone() {
        PostgresDeploymentHistory history = migrated(TestDatabase.freshSchema(), 500);
        assertThat(history.newest(50)).isEmpty();
        history.record(deployment(1, "deployed", null));
        assertThat(history.newest(-1)).isEmpty();
    }

    @Test
    void theLimitCutsTheList() {
        PostgresDeploymentHistory history = migrated(TestDatabase.freshSchema(), 500);
        for (int i = 1; i <= 4; i++) {
            history.record(deployment(i, "deployed", null));
        }
        assertThat(history.newest(2)).extracting(Deployment::sourceCommit).containsExactly("src4", "src3");
    }

    @Test
    void onlyTheNewestEntriesWithinTheRetentionLimitStay() {
        PostgresDeploymentHistory history = migrated(TestDatabase.freshSchema(), 3);
        for (int i = 1; i <= 6; i++) {
            history.record(deployment(i, "deployed", null));
        }
        assertThat(history.newest(100)).extracting(Deployment::sourceCommit).containsExactly("src6", "src5", "src4");
    }

    @Test
    void theHistorySurvivesANewInstanceAndASecondMigrationOnTheSameSchema() {
        String schema = TestDatabase.newSchema();
        migrated(TestDatabase.dataSource(schema), 500).record(deployment(1, "deployed", null));
        assertThat(migrated(TestDatabase.dataSource(schema), 500).newest(10)).hasSize(1);
    }

    @Test
    void theTableLivesOnlyInTheSchemaOfTheService() throws Exception {
        String schema = TestDatabase.newSchema();
        migrated(TestDatabase.dataSource(schema), 500).record(deployment(1, "deployed", null));
        try (Connection connection = TestDatabase.dataSource("public").getConnection();
                Statement query = connection.createStatement();
                var rows = query.executeQuery("SELECT table_schema FROM information_schema.tables "
                        + "WHERE table_name = 'deployments' AND table_schema = '" + schema + "'")) {
            assertThat(rows.next()).isTrue();
        }
    }

    @Test
    void aMissingTableOrAnUnreachableDatabaseFailsTheCallWithAStoreFailure() {
        PostgresDeploymentHistory notMigrated = new PostgresDeploymentHistory(TestDatabase.freshSchema(), 500);
        assertThatThrownBy(() -> notMigrated.record(deployment(1, "deployed", null)))
                .isInstanceOf(StoreFailure.class).hasMessageContaining("cannot be written");
        assertThatThrownBy(() -> notMigrated.newest(1)).isInstanceOf(StoreFailure.class)
                .hasMessageContaining("cannot be read");
        PGSimpleDataSource closed = new PGSimpleDataSource();
        closed.setUrl("jdbc:postgresql://127.0.0.1:1/none");
        closed.setConnectTimeout(1);
        assertThatThrownBy(() -> DatabaseSchema.migrate(closed, "mb2e")).isInstanceOf(StoreFailure.class)
                .hasMessageContaining("'mb2e' cannot be migrated");
    }

    @Test
    void aRetentionBelowOneIsRefused() {
        assertThatThrownBy(() -> new PostgresDeploymentHistory(TestDatabase.freshSchema(), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
