package runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class InitializeDatabase {
    public static void main(String[] args) throws IOException, SQLException {
        String url = System.getenv("GROCERY_DB_URL");
        String user = System.getenv("GROCERY_DB_USER");
        String password = System.getenv("GROCERY_DB_PASSWORD");
        if (url == null || user == null || user.isBlank() || password == null) {
            throw new IllegalStateException("Set GROCERY_DB_URL, GROCERY_DB_USER, and GROCERY_DB_PASSWORD.");
        }

        String schema = Files.readString(Path.of("database", "schema.sql"));
        String[] sections = schema.split("(?m)^DELIMITER \\$\\$[ \\t]*\\r?$", 2);
        if (sections.length != 2) {
            throw new IllegalStateException("Missing account directory section in database/schema.sql.");
        }
        try (var conn = DriverManager.getConnection(url, user, password);
             var statement = conn.createStatement()) {
            boolean legacyUsers;
            boolean hasAccounts;
            try (var state = statement.executeQuery("""
                    SELECT EXISTS(SELECT 1 FROM information_schema.tables
                                  WHERE table_schema = DATABASE() AND table_name = 'users'
                                    AND table_type = 'BASE TABLE'),
                           EXISTS(SELECT 1 FROM information_schema.tables
                                  WHERE table_schema = DATABASE() AND table_name = 'accounts')
                    """)) {
                state.next();
                legacyUsers = state.getBoolean(1);
                hasAccounts = state.getBoolean(2);
            }
            if (legacyUsers && !hasAccounts) {
                statement.executeUpdate("RENAME TABLE users TO accounts");
            }
            for (String entry : sections[0].split(";")) {
                String sql = entry.strip();
                if (sql.isEmpty()) continue;
                if (!sql.startsWith("CREATE TABLE IF NOT EXISTS ")) {
                    throw new IllegalStateException("Unexpected statement in database/schema.sql.");
                }
                statement.executeUpdate(sql);
            }
            boolean hasDeletedAt;
            try (var column = statement.executeQuery("""
                    SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
                      AND table_name = 'accounts' AND column_name = 'deleted_at'
                    """)) {
                column.next();
                hasDeletedAt = column.getInt(1) > 0;
            }
            if (!hasDeletedAt) statement.executeUpdate("ALTER TABLE accounts ADD COLUMN deleted_at TIMESTAMP NULL DEFAULT NULL");
            migrateAccountUniqueness(conn);
            boolean hasProductImage;
            try (var columns = statement.executeQuery("""
                    SELECT 1 FROM information_schema.columns
                    WHERE table_schema = DATABASE() AND table_name = 'products'
                      AND column_name = 'image_data'
                    """)) {
                hasProductImage = columns.next();
            }
            if (!hasProductImage) {
                statement.executeUpdate("ALTER TABLE products ADD COLUMN image_data MEDIUMTEXT NULL");
            }
            statement.executeUpdate("DROP VIEW IF EXISTS staff_directory, customer_directory");
            for (String table : new String[]{"users", "staff"}) {
                boolean view;
                try (var check = conn.prepareStatement("""
                        SELECT 1 FROM information_schema.views WHERE table_schema = DATABASE() AND table_name = ?
                        """)) {
                    check.setString(1, table);
                    try (var rows = check.executeQuery()) { view = rows.next(); }
                }
                if (view) statement.executeUpdate("DROP VIEW " + table);
            }
            String directorySql = sections[1].replaceFirst("(?m)^DELIMITER ;[ \\t]*\\r?$", "");
            for (String command : directorySql.split("\\$\\$")) {
                if (!command.isBlank()) statement.execute(command.strip());
            }
            try (var checks = statement.executeQuery("""
                    SELECT (SELECT COUNT(*) FROM information_schema.key_column_usage
                            WHERE table_schema = DATABASE() AND table_name = 'orders'
                              AND column_name IN ('customer_id', 'deliveryman_id')
                              AND referenced_table_name = 'accounts' AND referenced_column_name = 'user_id'),
                           (SELECT COUNT(*) FROM users WHERE role <> 'CUSTOMER'),
                           (SELECT COUNT(*) FROM staff WHERE role NOT IN ('MANAGER','DELIVERYMAN')),
                           (SELECT COUNT(*) FROM accounts WHERE password IS NULL)
                    """)) {
                checks.next();
                if (checks.getInt(1) != 2 || checks.getLong(2) != 0
                        || checks.getLong(3) != 0 || checks.getLong(4) != 0) {
                    throw new SQLException("Account schema verification failed.");
                }
            }
            try (var counts = statement.executeQuery("""
                    SELECT (SELECT COUNT(*) FROM staff),
                           (SELECT COUNT(*) FROM users)
                    """)) {
                counts.next();
                System.out.printf("Directories verified: %d staff, %d customers.%n",
                        counts.getLong(1), counts.getLong(2));
            }
        }
        System.out.println("Hosted schema initialized.");
    }

    // NULL allows archived identities to repeat. Disabled accounts still reserve their identifiers.
    private static void migrateAccountUniqueness(java.sql.Connection connection) throws SQLException {
        var changes = new java.util.ArrayList<String>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
                     AND table_name = 'accounts' AND column_name = 'identity_reserved'
                     """)) {
            rows.next();
            if (rows.getInt(1) == 0) {
                changes.add("ADD COLUMN identity_reserved TINYINT GENERATED ALWAYS AS "
                        + "(IF(deleted_at IS NULL, 1, NULL)) VIRTUAL");
            }
        }
        var fields = java.util.List.of("username", "phone_number", "staff_id");
        var scoped = new java.util.HashSet<String>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS fields
                     FROM information_schema.statistics WHERE table_schema = DATABASE()
                     AND table_name = 'accounts' AND non_unique = 0 GROUP BY index_name
                     """)) {
            while (rows.next()) {
                String columns = rows.getString("fields");
                for (String field : fields) {
                    if (field.equals(columns)) {
                        changes.add("DROP INDEX `" + rows.getString("index_name").replace("`", "``") + "`");
                    } else if ((field + ",identity_reserved").equals(columns)) {
                        scoped.add(field);
                    }
                }
            }
        }
        for (String field : fields) {
            if (!scoped.contains(field)) {
                changes.add("ADD UNIQUE KEY uq_reserved_" + field + " (" + field + ", identity_reserved)");
            }
        }
        if (!changes.isEmpty()) {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("ALTER TABLE accounts " + String.join(", ", changes));
            }
        }
    }}
