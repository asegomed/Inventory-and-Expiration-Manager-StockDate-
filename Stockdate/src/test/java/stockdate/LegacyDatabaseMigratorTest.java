package stockdate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import stockdate.config.LegacyDatabaseMigrator;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class LegacyDatabaseMigratorTest {

    @TempDir
    Path tempDir;

    @Test
    void upgradesOldDatabaseAndKeepsMovementLinkedToItsBatch() throws SQLException {
        try (Connection connection = open("legacy.db")) {
            run(connection,
                    "CREATE TABLE users (id INTEGER PRIMARY KEY AUTOINCREMENT, username TEXT NOT NULL UNIQUE,"
                            + " password_hash TEXT NOT NULL, role TEXT NOT NULL)",
                    "INSERT INTO users (username, password_hash, role) VALUES ('admin', 'hash', 'ADMIN')",
                    "CREATE TABLE batch (id INTEGER PRIMARY KEY AUTOINCREMENT, product_name TEXT NOT NULL,"
                            + " category TEXT NOT NULL, quantity INTEGER NOT NULL, storage_location TEXT NOT NULL,"
                            + " expiration_date TEXT NOT NULL, expiration_date_type TEXT NOT NULL)",
                    "INSERT INTO batch VALUES (1, 'Rice', 'Dry goods', 10, 'Shelf A', '2027-01-31', 'USE_BY')",
                    "INSERT INTO batch VALUES (2, 'Milk', 'Dairy', 4, 'Fridge', '2026-12-20', 'BEST_BEFORE')",
                    "CREATE TABLE stock_movement (id INTEGER PRIMARY KEY AUTOINCREMENT, batch_id INTEGER NOT NULL,"
                            + " user_id INTEGER NOT NULL, type TEXT NOT NULL CHECK (type IN ('DISPATCH', 'DISCARD')),"
                            + " quantity INTEGER NOT NULL CHECK (quantity > 0), reason TEXT,"
                            + " created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)",
                    "INSERT INTO stock_movement (batch_id, user_id, type, quantity) VALUES (2, 1, 'DISPATCH', 1)");

            LegacyDatabaseMigrator.migrate(connection);

            assertEquals("TEXT", queryString(connection,
                    "SELECT type FROM pragma_table_info('batch') WHERE name = 'id'"));
            assertEquals("2", queryString(connection, "SELECT count(*) FROM category"));
            assertEquals("Milk|Dairy", queryString(connection,
                    "SELECT b.product_name || '|' || c.name FROM stock_movement m"
                            + " JOIN batch b ON b.id = m.batch_id JOIN category c ON c.id = b.category_id"));
            assertEquals("1", queryString(connection, "SELECT active FROM users WHERE username = 'admin'"));
        }
    }

    @Test
    void leavesCurrentDatabaseUnchanged() throws SQLException {
        try (Connection connection = open("current.db")) {
            run(connection,
                    "CREATE TABLE category (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)",
                    "INSERT INTO category (name) VALUES ('Dry goods')",
                    "CREATE TABLE batch (id TEXT PRIMARY KEY NOT NULL, product_name TEXT NOT NULL,"
                            + " category_id INTEGER NOT NULL, quantity INTEGER NOT NULL,"
                            + " storage_location TEXT NOT NULL, expiration_date TEXT NOT NULL,"
                            + " expiration_date_type TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1)",
                    "INSERT INTO batch VALUES ('b-1', 'Rice', 1, 10, 'Shelf A', '2027-01-31', 'USE_BY', 1)",
                    "CREATE TABLE stock_movement (id INTEGER PRIMARY KEY AUTOINCREMENT, batch_id TEXT NOT NULL,"
                            + " user_id INTEGER NOT NULL,"
                            + " type TEXT NOT NULL CHECK (type IN ('ENTRY', 'DISPATCH', 'DISCARD', 'ADJUSTMENT')),"
                            + " quantity INTEGER NOT NULL CHECK (quantity >= 0), reason TEXT,"
                            + " created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)",
                    "INSERT INTO stock_movement (batch_id, user_id, type, quantity) VALUES ('b-1', 1, 'ENTRY', 10)");

            LegacyDatabaseMigrator.migrate(connection);

            assertEquals("b-1", queryString(connection, "SELECT id FROM batch"));
            assertEquals("b-1", queryString(connection, "SELECT batch_id FROM stock_movement"));
        }
    }

    @Test
    void rollsBackEverythingWhenAMovementPointsToAMissingBatch() throws SQLException {
        try (Connection connection = open("broken.db")) {
            run(connection,
                    "CREATE TABLE category (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)",
                    "INSERT INTO category (name) VALUES ('Dry goods')",
                    "CREATE TABLE batch (id INTEGER PRIMARY KEY AUTOINCREMENT, product_name TEXT NOT NULL,"
                            + " category_id INTEGER NOT NULL, quantity INTEGER NOT NULL,"
                            + " storage_location TEXT NOT NULL, expiration_date TEXT NOT NULL,"
                            + " expiration_date_type TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1)",
                    "INSERT INTO batch VALUES (1, 'Rice', 1, 10, 'Shelf A', '2027-01-31', 'USE_BY', 1)",
                    "CREATE TABLE stock_movement (id INTEGER PRIMARY KEY AUTOINCREMENT, batch_id INTEGER NOT NULL,"
                            + " user_id INTEGER NOT NULL, type TEXT NOT NULL, quantity INTEGER NOT NULL,"
                            + " reason TEXT, created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)",
                    "INSERT INTO stock_movement (batch_id, user_id, type, quantity) VALUES (99, 1, 'DISPATCH', 1)");

            SQLException error = assertThrows(SQLException.class, () -> LegacyDatabaseMigrator.migrate(connection));

            assertTrue(error.getMessage().contains("missing batch"));
            assertEquals("INTEGER", queryString(connection,
                    "SELECT type FROM pragma_table_info('batch') WHERE name = 'id'"));
            assertEquals("0", queryString(connection,
                    "SELECT count(*) FROM sqlite_master WHERE name IN ('batch_new', 'stock_movement_new')"));
            assertEquals("1", queryString(connection, "PRAGMA foreign_keys"));
            assertTrue(connection.getAutoCommit());
        }
    }

    private Connection open(String fileName) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + tempDir.resolve(fileName));
    }

    private static void run(Connection connection, String... sqlStatements) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String sql : sqlStatements) {
                statement.execute(sql);
            }
        }
    }

    private static String queryString(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            if (!resultSet.next()) {
                fail("No row returned for: " + sql);
            }
            return resultSet.getString(1);
        }
    }
}
