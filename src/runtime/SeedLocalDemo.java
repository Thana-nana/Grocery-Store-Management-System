package runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class SeedLocalDemo {
    private static final Pattern DEMO_URL = Pattern.compile(
            "jdbc:mysql://127\\.0\\.0\\.1:[0-9]{1,5}/grocery_store_demo");
    private static final String LOCK_NAME = "grocery_store_demo_initial_seed";
    private static final List<String> ORIGINAL_TABLES =
            List.of("users", "categories", "products", "inventory_batches", "orders", "order_items");
    private static final Pattern INSERT = Pattern.compile(
            "INSERT INTO ([a-z_]+)\\s*\\([^;]+?\\)\\s+VALUES\\s*\\(.*\\)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private SeedLocalDemo() {}

    public static void main(String[] args) throws IOException, SQLException {
        String url = System.getenv("GROCERY_DB_URL");
        if (args.length != 1 || url == null || !DEMO_URL.matcher(url).matches()) {
            throw new IllegalArgumentException(
                    "Provide the original seed file and use only the local grocery_store_demo database.");
        }

        List<String> inserts = readOriginalSeed(Path.of(args[0]));
        try (var connection = DriverManager.getConnection(url,
                    System.getenv("GROCERY_DB_USER"), System.getenv("GROCERY_DB_PASSWORD"));
             var statement = connection.createStatement()) {
            if (scalar(statement, "SELECT GET_LOCK('" + LOCK_NAME + "', 10)") != 1) {
                throw new SQLException("Could not reserve the demo database for initialization.");
            }

            connection.setAutoCommit(false);
            try {
                if (!isEmpty(statement)) {
                    connection.rollback();
                    System.out.println("Existing local demo data kept. Sample data is loaded only into an empty database.");
                    return;
                }
                for (String insert : inserts) {
                    statement.executeUpdate(insert);
                }
                // The original seed stored expiry on the product. The current checkout
                // tracks expiry and received quantity on each inventory batch.
                statement.executeUpdate("""
                        UPDATE inventory_batches b JOIN products p ON p.product_id = b.product_id
                        SET b.expiration_date = p.expiration_date,
                            b.received_quantity = b.quantity,
                            p.low_stock_threshold = b.low_stock_threshold
                        """);
                connection.commit();
                System.out.println("Loaded original sample accounts, products and orders into grocery_store_demo.");
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
            // Closing the dedicated connection releases the initialization lock.
        }
    }

    private static boolean isEmpty(Statement statement) throws SQLException {
        return scalar(statement, """
                SELECT EXISTS (SELECT 1 FROM accounts)
                    OR EXISTS (SELECT 1 FROM users)
                    OR EXISTS (SELECT 1 FROM staff)
                    OR EXISTS (SELECT 1 FROM categories)
                    OR EXISTS (SELECT 1 FROM products)
                    OR EXISTS (SELECT 1 FROM inventory_batches)
                    OR EXISTS (SELECT 1 FROM orders)
                    OR EXISTS (SELECT 1 FROM order_items)
                """) == 0;
    }

    private static int scalar(Statement statement, String sql) throws SQLException {
        try (var rows = statement.executeQuery(sql)) {
            if (!rows.next()) throw new SQLException("No result returned by MySQL.");
            return rows.getInt(1);
        }
    }

    static List<String> readOriginalSeed(Path seedPath) throws IOException {
        String source = Files.readString(seedPath).replaceFirst("^\\uFEFF", "")
                .replaceAll("(?m)^\\s*--[^\\r\\n]*", "");
        var inserts = new ArrayList<String>();
        for (String part : source.split(";")) {
            String statement = part.strip();
            if (statement.isEmpty() || statement.equalsIgnoreCase("USE grocery_store")) {
                continue;
            }
            var match = INSERT.matcher(statement);
            int index = inserts.size();
            if (!match.matches() || index >= ORIGINAL_TABLES.size()
                    || !match.group(1).equalsIgnoreCase(ORIGINAL_TABLES.get(index))) {
                throw new IllegalArgumentException("The original seed has an unexpected SQL statement.");
            }
            if (index == 0) {
                statement = statement.substring(0, match.start(1)) + "accounts"
                        + statement.substring(match.end(1));
            }
            inserts.add(statement);
        }
        if (inserts.size() != ORIGINAL_TABLES.size()) {
            throw new IllegalArgumentException("The original seed is missing one or more data sections.");
        }
        return inserts;
    }
}
