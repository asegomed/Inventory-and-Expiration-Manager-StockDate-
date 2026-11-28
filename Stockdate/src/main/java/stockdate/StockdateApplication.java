package stockdate;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableAsync;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@SpringBootApplication
@EnableAsync
public class StockdateApplication { // application entry point. Starts Spring Boot and its web server

    private static final String MIGRATION_BEAN = "legacyDatabaseMigration";

    public static void main(String[] args) {
        SpringApplication.run(StockdateApplication.class, args);
    }

    @Bean
    static BeanFactoryPostProcessor entityManagerFactoryDependsOnMigration() {
        return beanFactory -> {
            String entityManagerFactory = "entityManagerFactory";
            if (!beanFactory.containsBeanDefinition(entityManagerFactory)) {
                return;
            }
            BeanDefinition definition = beanFactory.getBeanDefinition(entityManagerFactory);
            Set<String> dependencies = new LinkedHashSet<>();
            String[] existingDependencies = definition.getDependsOn();
            if (existingDependencies != null) {
                dependencies.addAll(Arrays.asList(existingDependencies));
            }
            dependencies.add(MIGRATION_BEAN);
            definition.setDependsOn(dependencies.toArray(String[]::new));
        };
    }

    @Bean(MIGRATION_BEAN)
    static InitializingBean migrateLegacyDatabase(DataSource dataSource) {
        return () -> {
            try (Connection connection = dataSource.getConnection()) {
                migrateLegacyBatchTable(connection);
                migrateUserActiveColumn(connection);
                migrateBatchIdentifiers(connection);
            }
        };
    }

    private static void migrateUserActiveColumn(Connection connection) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA table_info(users)")) {
            while (resultSet.next()) {
                columns.add(resultSet.getString("name"));
            }
        }
        if (!columns.isEmpty() && !columns.contains("full_name")) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE users ADD COLUMN full_name TEXT NOT NULL DEFAULT ''");
            }
        }
        if (!columns.isEmpty() && !columns.contains("active")) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE users ADD COLUMN active INTEGER NOT NULL DEFAULT 1");
            }
        }
    }

    private static void migrateBatchIdentifiers(Connection connection) throws SQLException {
        Set<String> batchColumns = new HashSet<>();
        String idType = "";
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA table_info(batch)")) {
            while (resultSet.next()) {
                String name = resultSet.getString("name");
                batchColumns.add(name);
                if ("id".equals(name)) {
                    idType = resultSet.getString("type");
                }
            }
        }
        if (batchColumns.isEmpty()) {
            return;
        }

        if (!batchColumns.contains("active")) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE batch ADD COLUMN active INTEGER NOT NULL DEFAULT 1");
            }
        }
        boolean migrateBatchIds = !"TEXT".equalsIgnoreCase(idType);
        String movementSchema = "";
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("""
                     SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'stock_movement'
                     """)) {
            if (resultSet.next()) {
                movementSchema = resultSet.getString("sql");
            }
        }
        String normalizedMovementSchema = movementSchema == null
                ? ""
                : movementSchema.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
        boolean migrateMovementSchema = !normalizedMovementSchema.contains("'entry'")
                || !normalizedMovementSchema.contains("'adjustment'")
                || !normalizedMovementSchema.contains("quantity>=0");
        if (!migrateBatchIds && !migrateMovementSchema) {
            return;
        }

        boolean originalAutoCommit = connection.getAutoCommit();
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = OFF");
            statement.execute("PRAGMA legacy_alter_table = OFF");
        }
        Map<Long, String> batchIds = new HashMap<>();
        try {
            connection.setAutoCommit(false);
            if (migrateBatchIds) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("""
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
                            """);
                }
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
                        batchIds.put(batches.getLong("id"), uuid);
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
            }

            try (Statement statement = connection.createStatement()) {
                statement.execute("""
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
                        """);
            }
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
                    String batchId;
                    if (migrateBatchIds) {
                        batchId = batchIds.get(movements.getLong("batch_id"));
                    } else {
                        batchId = movements.getString("batch_id");
                    }
                    if (batchId == null || batchId.isBlank()) {
                        throw new SQLException("Cannot migrate movement with a missing batch.");
                    }
                    insert.setLong(1, movements.getLong("id"));
                    insert.setString(2, batchId);
                    insert.setLong(3, movements.getLong("user_id"));
                    insert.setString(4, movements.getString("type"));
                    insert.setInt(5, movements.getInt("quantity"));
                    insert.setString(6, movements.getString("reason"));
                    insert.setString(7, movements.getString("created_at"));
                    insert.executeUpdate();
                }
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute("DROP TABLE stock_movement");
                if (migrateBatchIds) {
                    statement.execute("DROP TABLE batch");
                    statement.execute("ALTER TABLE batch_new RENAME TO batch");
                }
                statement.execute("ALTER TABLE stock_movement_new RENAME TO stock_movement");
            }
            connection.commit();
        } catch (SQLException | RuntimeException exception) {
            connection.rollback();
            throw exception;
        } finally {
            connection.setAutoCommit(originalAutoCommit);
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys = ON");
            }
        }
    }

    private static void migrateLegacyBatchTable(Connection connection) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA table_info(batch)")) {
            while (resultSet.next()) {
                columns.add(resultSet.getString("name"));
            }
        }
        if (columns.isEmpty() || columns.contains("category_id")) {
            return;
        }
        if (!columns.contains("category")) {
            throw new SQLException("Cannot migrate batch table: expected a category column.");
        }

        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = OFF");
            statement.execute("PRAGMA legacy_alter_table = ON");
        }

        boolean originalAutoCommit = connection.getAutoCommit();
        try {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS category (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            name TEXT NOT NULL UNIQUE
                        )
                        """);
                statement.execute("""
                        CREATE TABLE batch_new (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            product_name TEXT NOT NULL,
                            category_id INTEGER NOT NULL REFERENCES category(id),
                            quantity INTEGER NOT NULL,
                            storage_location TEXT NOT NULL,
                            expiration_date TEXT NOT NULL,
                            expiration_date_type TEXT NOT NULL
                        )
                        """);
                statement.execute("""
                        INSERT OR IGNORE INTO category (name)
                        SELECT DISTINCT category FROM batch WHERE category IS NOT NULL
                        """);
                statement.execute("""
                        INSERT INTO batch_new (
                            id, product_name, category_id, quantity,
                            storage_location, expiration_date, expiration_date_type
                        )
                        SELECT batch.id, batch.product_name, category.id, batch.quantity,
                               batch.storage_location, batch.expiration_date,
                               batch.expiration_date_type
                        FROM batch
                        JOIN category ON category.name = batch.category
                        """);
                statement.execute("DROP TABLE batch");
                statement.execute("ALTER TABLE batch_new RENAME TO batch");
            }
            connection.commit();
        } catch (SQLException | RuntimeException exception) {
            connection.rollback();
            throw exception;
        } finally {
            connection.setAutoCommit(originalAutoCommit);
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA legacy_alter_table = OFF");
                statement.execute("PRAGMA foreign_keys = ON");
            }
        }
    }

}
