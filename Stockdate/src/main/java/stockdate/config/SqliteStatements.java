package stockdate.config;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

// Small JDBC helpers used by the startup migration.
final class SqliteStatements {

    private SqliteStatements() {
    }

    /* default */ static void execute(Connection connection, String... sqlStatements) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String sql : sqlStatements) {
                statement.execute(sql);
            }
        }
    }

    // Commits the work, or rolls it back if any step throws. No generic catch is needed:
    // the original exception keeps propagating and the finally block restores the connection.
    /* default */ static void runInTransaction(Connection connection, SqlWork work, String... statementsAfter)
            throws SQLException {
        boolean originalAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        boolean committed = false;
        try {
            work.run();
            connection.commit();
            committed = true;
        } finally {
            try {
                if (!committed) {
                    connection.rollback();
                }
            } finally {
                connection.setAutoCommit(originalAutoCommit);
                execute(connection, statementsAfter);
            }
        }
    }

    /* default */ @FunctionalInterface
    interface SqlWork {
        void run() throws SQLException;
    }
}
