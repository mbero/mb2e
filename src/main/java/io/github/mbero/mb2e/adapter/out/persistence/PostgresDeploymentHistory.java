package io.github.mbero.mb2e.adapter.out.persistence;

import io.github.mbero.mb2e.domain.model.Deployment;
import io.github.mbero.mb2e.domain.port.out.DeploymentHistory;
import io.github.mbero.mb2e.domain.port.out.StoreFailure;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

/**
 * Keeps the deployment history in the table {@code deployments} of a PostgreSQL schema and drops the entries beyond
 * the retention limit. The schema must already be migrated, see {@link DatabaseSchema}.
 */
public class PostgresDeploymentHistory implements DeploymentHistory {

    private final DataSource database;
    private final int keep;

    /** Uses a data source whose connections already point at the schema of mb2e. */
    public PostgresDeploymentHistory(DataSource database, int keep) {
        if (keep < 1) {
            throw new IllegalArgumentException("keep must be at least 1");
        }
        this.database = database;
        this.keep = keep;
    }

    @Override
    public void record(Deployment deployment) {
        try (Connection connection = database.getConnection();
                PreparedStatement insert = connection.prepareStatement("INSERT INTO deployments (finished_at, "
                        + "outcome, trigger_name, attempts, source_commit, target_commit, cause) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)");
                PreparedStatement prune = connection.prepareStatement("DELETE FROM deployments WHERE id NOT IN "
                        + "(SELECT id FROM deployments ORDER BY id DESC LIMIT ?)")) {
            insert.setObject(1, OffsetDateTime.ofInstant(deployment.finishedAt(), ZoneOffset.UTC));
            insert.setString(2, deployment.outcome());
            insert.setString(3, deployment.trigger());
            insert.setInt(4, deployment.attempts());
            insert.setString(5, deployment.sourceCommit());
            insert.setString(6, deployment.targetCommit());
            insert.setString(7, deployment.cause());
            insert.executeUpdate();
            prune.setInt(1, keep);
            prune.executeUpdate();
        } catch (SQLException failure) {
            throw new StoreFailure("The deployment history cannot be written (SQL state " + failure.getSQLState()
                    + ")", failure);
        }
    }

    @Override
    public List<Deployment> newest(int limit) {
        try (Connection connection = database.getConnection();
                PreparedStatement select = connection.prepareStatement("SELECT finished_at, outcome, trigger_name, "
                        + "attempts, source_commit, target_commit, cause FROM deployments ORDER BY id DESC LIMIT ?")) {
            select.setInt(1, Math.max(0, limit));
            List<Deployment> out = new ArrayList<>();
            try (ResultSet rows = select.executeQuery()) {
                while (rows.next()) {
                    out.add(new Deployment(rows.getObject(1, OffsetDateTime.class).toInstant(), rows.getString(2),
                            rows.getString(3), rows.getInt(4), rows.getString(5), rows.getString(6),
                            rows.getString(7)));
                }
            }
            return out;
        } catch (SQLException failure) {
            throw new StoreFailure("The deployment history cannot be read (SQL state " + failure.getSQLState() + ")",
                    failure);
        }
    }
}
