package stockdate.config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static stockdate.config.SqliteStatements.execute;
import static stockdate.config.SqliteStatements.runInTransaction;

// Upgrades stockdate.db files created by older versions of the application.
// Runs once at startup, before JPA loads the entities (see StockdateApplication).
public final class LegacyDatabaseMigrator {

    private static final String CREATE_BATCH_WITH_UUID = """
            CREATE TABLE batch_new (
                id TEXT PRIMARY KEY NOT NULL,
                product_name TEXT NOT NULL,
                category_id INTEGER NOT NULL REFERENCES category(id),
                quantity INTEGER NOT NULL,
                storage_location TEXT NOT NULL,
                expiration_date TEXT NOT NULL,
                expiration_date_type TEXT NOT NULL,
                active INTEGER NOT NULL DEFAULT 1
            )
            """;

    private static final String CREATE_MOVEMENT_TABLE = """
            CREATE TABLE stock_movement_new (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                batch_id TEXT NOT NULL REFERENCES batch(id),
                user_id INTEGER NOT NULL REFERENCES users(id),
                type TEXT NOT NULL CHECK (type IN ('ENTRY', 'DISPATCH', 'DISCARD', 'ADJUSTMENT')),
                quantity INTEGER NOT NULL CHECK (quantity >= 0),
                reason TEXT,
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                CHECK (type NOT IN ('DISCARD', 'ADJUSTMENT')
                    OR (reason IS NOT NULL AND trim(reason) <> ''))
            )
            """;

    private static final String FOREIGN_KEYS_ON = "PRAGMA foreign_keys = ON";
    private static final String FOREIGN_KEYS_OFF = "PRAGMA foreign_keys = OFF";

    private LegacyDatabaseMigrator() {
    }

    public static void migrate(Connection connection) throws SQLException {
        migrateLegacyBatchTable(connection);
        migrateUserColumns(connection);
        migrateBatchIdentifiers(connection);
    }

    // Step 1: old batch table stored the category name as text in every row.
    private static void migrateLegacyBatchTable(Connection connection) throws SQLException {
        Map<String, String> columns = readColumnTypes(connection, "batch");
        if (columns.isEmpty() || columns.containsKey("category_id")) {
            return;
        }
        if (!columns.containsKey("category")) {
            throw new SQLException("Cannot migrate batch table: expected a category column.");
        }
        execute(connection, FOREIGN_KEYS_OFF, "PRAGMA legacy_alter_table = ON");
        runInTransaction(connection, () -> execute(connection,
                """
                CREATE TABLE IF NOT EXISTS category (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE
                )
                """,
                """
                CREATE TABLE batch_new (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    product_name TEXT NOT NULL,
                    category_id INTEGER NOT NULL REFERENCES category(id),
                    quantity INTEGER NOT NULL,
                    storage_location TEXT NOT NULL,
                    expiration_date TEXT NOT NULL,
                    expiration_date_type TEXT NOT NULL
                )
                """,
                """
                INSERT OR IGNORE INTO category (name)
                SELECT DISTINCT category FROM batch WHERE category IS NOT NULL
                """,
                """
                INSERT INTO batch_new (
                    id, product_name, category_id, quantity,
                    storage_location, expiration_date, expiration_date_type
                )
                SELECT batch.id, batch.product_name, category.id, batch.quantity,
                       batch.storage_location, batch.expiration_date,
                       batch.expiration_date_type
                FROM batch
                JOIN category ON category.name = batch.category
                """,
                "DROP TABLE batch",
                "ALTER TABLE batch_new RENAME TO batch"),
                "PRAGMA legacy_alter_table = OFF", FOREIGN_KEYS_ON);
    }

    // Step 2: old users table had no full_name or active columns.
    private static void migrateUserColumns(Connection connection) throws SQLException {
        Map<String, String> columns = readColumnTypes(connection, "users");
        if (columns.isEmpty()) {
            return;
        }
        if (!columns.containsKey("full_name")) {
            execute(connection, "ALTER TABLE users ADD COLUMN full_name TEXT NOT NULL DEFAULT ''");
        }
        if (!columns.containsKey("active")) {
            execute(connection, "ALTER TABLE users ADD COLUMN active INTEGER NOT NULL DEFAULT 1");
        }
    }

    // Step 3: batch ids move from INTEGER to UUID text, and stock_movement gets the current CHECK rules.
    private static void migrateBatchIdentifiers(Connection connection) throws SQLException {
        Map<String, String> batchColumns = readColumnTypes(connection, "batch");
        if (batchColumns.isEmpty()) {
            return;
        }
        if (!batchColumns.containsKey("active")) {
            execute(connection, "ALTER TABLE batch ADD COLUMN active INTEGER NOT NULL DEFAULT 1");
        }
        boolean migrateBatchIds = !"TEXT".equalsIgnoreCase(batchColumns.get("id"));
        if (!migrateBatchIds && !movementSchemaIsOutdated(connection)) {
            return;
        }
        execute(connection, FOREIGN_KEYS_OFF, "PRAGMA legacy_alter_table = OFF");
        runInTransaction(connection, () -> rebuildBatchAndMovementTables(connection, migrateBatchIds),
                FOREIGN_KEYS_ON);
    }

    private static boolean movementSchemaIsOutdated(Connection connection) throws SQLException {
        String schema = "";
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'stock_movement'")) {
            if (resultSet.next()) {
                schema = resultSet.getString("sql");
            }
        }
        String normalized = schema == null ? "" : schema.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        return !normalized.contains("'entry'")
                || !normalized.contains("'adjustment'")
                || !normalized.contains("quantity>=0");
    }

    private static void rebuildBatchAndMovementTables(Connection connection, boolean migrateBatchIds)
            throws SQLException {
        Map<Long, String> newBatchIds = migrateBatchIds ? copyBatchesWithUuids(connection) : null;
        execute(connection, CREATE_MOVEMENT_TABLE);
        copyMovements(connection, newBatchIds);
        if (migrateBatchIds) {
            execute(connection,
                    "DROP TABLE stock_movement",
                    "DROP TABLE batch",
                    "ALTER TABLE batch_new RENAME TO batch",
                    "ALTER TABLE stock_movement_new RENAME TO stock_movement");
        } else {
            execute(connection,
                    "DROP TABLE stock_movement",
                    "ALTER TABLE stock_movement_new RENAME TO stock_movement");
        }
    }

    private static Map<Long, String> copyBatchesWithUuids(Connection connection) throws SQLException {
        execute(connection, CREATE_BATCH_WITH_UUID);
        Map<Long, String> newBatchIds = new HashMap<>();
        try (Statement select = connection.createStatement();
             ResultSet batches = select.executeQuery("""
                     SELECT id, product_name, category_id, quantity, storage_location,
                            expiration_date, expiration_date_type, active
                     FROM batch
                     """);
             PreparedStatement insert = connection.prepareStatement("""
                     INSERT INTO batch_new (id, product_name, category_id, quantity,
                         storage_location, expiration_date, expiration_date_type, active)
                     VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                     """)) {
            while (batches.next()) {
                String uuid = UUID.randomUUID().toString();
                newBatchIds.put(batches.getLong("id"), uuid);
                insert.setString(1, uuid);
                insert.setString(2, batches.getString("product_name"));
                insert.setLong(3, batches.getLong("category_id"));
                insert.setInt(4, batches.getInt("quantity"));
                insert.setString(5, batches.getString("storage_location"));
                insert.setString(6, batches.getString("expiration_date"));
                insert.setString(7, batches.getString("expiration_date_type"));
                insert.setInt(8, batches.getInt("active"));
                insert.executeUpdate();
            }
        }
        return newBatchIds;
    }

    // newBatchIds is null when batch ids are already UUIDs and only the movement table changes.
    private static void copyMovements(Connection connection, Map<Long, String> newBatchIds) throws SQLException {
        try (Statement select = connection.createStatement();
             ResultSet movements = select.executeQuery("""
                     SELECT id, batch_id, user_id, type, quantity, reason, created_at
                     FROM stock_movement
                     """);
             PreparedStatement insert = connection.prepareStatement("""
                     INSERT INTO stock_movement_new
                         (id, batch_id, user_id, type, quantity, reason, created_at)
                     VALUES (?, ?, ?, ?, ?, ?, ?)
                     """)) {
            while (movements.next()) {
                insert.setLong(1, movements.getLong("id"));
                insert.setString(2, resolveBatchId(movements, newBatchIds));
                insert.setLong(3, movements.getLong("user_id"));
                insert.setString(4, movements.getString("type"));
                insert.setInt(5, movements.getInt("quantity"));
                insert.setString(6, movements.getString("reason"));
                insert.setString(7, movements.getString("created_at"));
                insert.executeUpdate();
            }
        }
    }

    private static String resolveBatchId(ResultSet movement, Map<Long, String> newBatchIds) throws SQLException {
        String batchId = newBatchIds == null
                ? movement.getString("batch_id")
                : newBatchIds.get(movement.getLong("batch_id"));
        if (batchId == null || batchId.isBlank()) {
            throw new SQLException("Cannot migrate movement with a missing batch.");
        }
        return batchId;
    }

    private static Map<String, String> readColumnTypes(Connection connection, String table) throws SQLException {
        Map<String, String> columns = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (resultSet.next()) {
                columns.put(resultSet.getString("name"), resultSet.getString("type"));
            }
        }
        return columns;
    }
}
