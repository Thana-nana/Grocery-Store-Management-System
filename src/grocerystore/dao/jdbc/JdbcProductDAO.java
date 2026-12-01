package grocerystore.dao.jdbc;

import grocerystore.dao.DataAccessException;

import grocerystore.model.product.Category;
import grocerystore.model.product.InventoryBatch;
import grocerystore.dao.ProductDAO;

import grocerystore.model.product.Product;
import grocerystore.model.product.CreateProductRequest;

import java.sql.Connection;
import javax.sql.DataSource;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class JdbcProductDAO implements ProductDAO {

    private final DataSource dataSource;

    public JdbcProductDAO(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    private Connection connect() throws SQLException {
        return dataSource.getConnection();
    }

    public List<Product> findAll() {
        return readProducts(false);
    }

    public List<Product> findForManager() {
        return readProducts(true);
    }

    private List<Product> readProducts(boolean manager) {
        String sql = """
                SELECT p.product_id, p.product_name, p.price, p.category_id, c.category_name, p.image_data,
                       p.active, p.low_stock_threshold, COALESCE(i.available, 0) AS quantity,
                       COALESCE(i.on_hand, 0) AS total_quantity, i.last_restock,
                       CASE WHEN i.available > 0 THEN i.next_expiry ELSE i.last_expiry END AS expiry
                FROM products p
                JOIN categories c ON c.category_id = p.category_id
                LEFT JOIN (
                    SELECT product_id, SUM(quantity) AS on_hand,
                           SUM(CASE WHEN expiration_date IS NULL OR expiration_date >= CURRENT_DATE
                                    THEN quantity ELSE 0 END) AS available,
                           MIN(CASE WHEN quantity > 0 AND expiration_date >= CURRENT_DATE
                                    THEN expiration_date END) AS next_expiry,
                           MAX(CASE WHEN quantity > 0 THEN expiration_date END) AS last_expiry,
                           MAX(restock_date) AS last_restock
                    FROM inventory_batches
                    WHERE discarded_at IS NULL
                    GROUP BY product_id
                ) i ON i.product_id = p.product_id
                WHERE p.active = TRUE OR ?
                ORDER BY p.product_name, p.product_id
                """;
        List<Product> products = new ArrayList<>();
        try (var connection = connect()) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            Map<Integer, List<InventoryBatch>> batches = manager ? readBatches(connection) : Map.of();
            LocalDate today;
            try (var statement = connection.prepareStatement("SELECT CURRENT_DATE");
                 var row = statement.executeQuery()) {
                row.next();
                today = row.getObject(1, LocalDate.class);
            }
            try (var statement = connection.prepareStatement(sql)) {
                statement.setBoolean(1, manager);
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        int id = rows.getInt("product_id");
                        LocalDate expiry = rows.getObject("expiry", LocalDate.class);
                        Integer days = expiry == null ? null : Math.toIntExact(
                                java.time.temporal.ChronoUnit.DAYS.between(today, expiry));
                        products.add(new Product(
                                id, rows.getString("product_name"), rows.getBigDecimal("price"),
                                expiry == null ? null : expiry.toString(), rows.getInt("category_id"),
                                rows.getString("category_name"), rows.getLong("quantity"),
                                rows.getInt("low_stock_threshold"), rows.getString("last_restock"),
                                days, Product.ExpiryStatus.fromDays(days), rows.getBoolean("active"),
                                rows.getLong("total_quantity"),
                                List.copyOf(batches.getOrDefault(id, List.of())), rows.getString("image_data")
                        ));
                    }
                }
            }
            connection.commit();
            return products;
        } catch (SQLException e) {
            throw new DataAccessException("Could not load products from MySQL.", e);
        }
    }

    private Map<Integer, List<InventoryBatch>> readBatches(Connection connection) throws SQLException {
        String sql = """
                SELECT batch_id, product_id, quantity, received_quantity, expiration_date,
                       restock_date, DATEDIFF(expiration_date, CURRENT_DATE) AS days_until_expiry
                FROM inventory_batches
                WHERE discarded_at IS NULL
                ORDER BY product_id, batch_id DESC
                """;
        var batches = new HashMap<Integer, List<InventoryBatch>>();
        try (var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                Integer days = rows.getObject("days_until_expiry", Integer.class);
                var batch = new InventoryBatch(
                        rows.getInt("batch_id"), rows.getInt("quantity"),
                        rows.getObject("received_quantity", Integer.class),
                        rows.getString("expiration_date"), rows.getString("restock_date"),
                        days, Product.ExpiryStatus.fromDays(days)
                );
                batches.computeIfAbsent(rows.getInt("product_id"), ignored -> new ArrayList<>()).add(batch);
            }
        }
        return batches;
    }

    public int insert(CreateProductRequest request) {
        request.validate();
        LocalDate expiry = parseExpirationDate(request.expirationDate());
        String sql = """
                INSERT INTO products (product_name, price, category_id, low_stock_threshold, image_data)
                VALUES (?, ?, ?, ?, ?)
                """;
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                int id;
                try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    bindProduct(statement, request);
                    String image = request.image();
                    statement.setString(5, image == null || image.isEmpty() ? null : image);
                    statement.executeUpdate();
                    try (var keys = statement.getGeneratedKeys()) {
                        if (!keys.next()) throw new SQLException("MySQL did not return a product ID.");
                        id = keys.getInt(1);
                    }
                }
                if (request.quantity() > 0) {
                    insertBatch(connection, id, request.quantity(), expiry);
                }
                connection.commit();
                return id;
            } catch (SQLException | RuntimeException e) {
                rollback(connection, e);
                throw e;
            }
        } catch (SQLException e) {
            throw productWriteError(e);
        }
    }

    public boolean update(int id, CreateProductRequest request) {
        request.validate();
        String sql = """
                UPDATE products SET product_name = ?, price = ?, category_id = ?, low_stock_threshold = ?,
                    image_data = CASE WHEN ? THEN ? ELSE image_data END
                WHERE product_id = ? AND active = TRUE
                """;
        try (var connection = connect(); var statement = connection.prepareStatement(sql)) {
            bindProduct(statement, request);
            String image = request.image();
            statement.setBoolean(5, image != null);
            statement.setString(6, image == null || image.isEmpty() ? null : image);
            statement.setInt(7, id);
            if (statement.executeUpdate() > 0) return true;
            try (var lookup = connection.prepareStatement(
                    "SELECT 1 FROM products WHERE product_id = ? AND active = TRUE")) {
                lookup.setInt(1, id);
                try (var rows = lookup.executeQuery()) {
                    return rows.next();
                }
            }
        } catch (SQLException e) {
            throw productWriteError(e);
        }
    }

    private void bindProduct(java.sql.PreparedStatement statement, CreateProductRequest request)
            throws SQLException {
        statement.setString(1, request.name().strip());
        statement.setBigDecimal(2, request.price());
        statement.setInt(3, request.categoryId());
        statement.setInt(4, request.lowStockThreshold());
    }

    public boolean updateStock(int productId, int quantity, String expirationDate) {
        if (productId <= 0 || quantity <= 0) {
            throw new IllegalArgumentException("Enter a valid product and a positive quantity.");
        }
        LocalDate expiry = parseExpirationDate(expirationDate);
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                if (!lockActiveProduct(connection, productId)) {
                    connection.rollback();
                    return false;
                }
                insertBatch(connection, productId, quantity, expiry);
                connection.commit();
                return true;
            } catch (SQLException | RuntimeException e) {
                rollback(connection, e);
                throw e;
            }
        } catch (SQLException e) {
            throw productWriteError(e);
        }
    }

    private void insertBatch(Connection connection, int id, int quantity, LocalDate expiry)
            throws SQLException {
        if (expiry != null) {
            try (var statement = connection.prepareStatement("SELECT CURRENT_DATE");
                 var rows = statement.executeQuery()) {
                rows.next();
                if (expiry.isBefore(rows.getObject(1, LocalDate.class))) {
                    throw new IllegalArgumentException("The new lot has already expired.");
                }
            }
        }
        String sql = """
                INSERT INTO inventory_batches
                    (product_id, quantity, received_quantity, expiration_date, restock_date)
                VALUES (?, ?, ?, ?, CURRENT_DATE)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, id);
            statement.setInt(2, quantity);
            statement.setInt(3, quantity);
            statement.setObject(4, expiry, Types.DATE);
            statement.executeUpdate();
        }
    }

    public boolean delete(int id) {
        String sql = "UPDATE products SET active = FALSE WHERE product_id = ? AND active = TRUE";
        try (var connection = connect(); var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, id);
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw productWriteError(e);
        }
    }

    public boolean discardBatch(int productId, int batchId) {
        String sql = """
                UPDATE inventory_batches SET discarded_at = CURRENT_TIMESTAMP
                WHERE product_id = ? AND batch_id = ? AND discarded_at IS NULL AND quantity > 0
                """;
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                if (!lockActiveProduct(connection, productId)) {
                    connection.rollback();
                    return false;
                }
                boolean removed;
                try (var statement = connection.prepareStatement(sql)) {
                    statement.setInt(1, productId);
                    statement.setInt(2, batchId);
                    removed = statement.executeUpdate() == 1;
                }
                connection.commit();
                return removed;
            } catch (SQLException | RuntimeException e) {
                rollback(connection, e);
                throw e;
            }
        } catch (SQLException e) {
            throw productWriteError(e);
        }
    }

    private boolean lockActiveProduct(Connection connection, int id) throws SQLException {
        try (var statement = connection.prepareStatement(
                "SELECT 1 FROM products WHERE product_id = ? AND active = TRUE FOR UPDATE")) {
            statement.setInt(1, id);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private void rollback(Connection connection, Exception original) {
        try {
            connection.rollback();
        } catch (SQLException e) {
            original.addSuppressed(e);
        }
    }

    private RuntimeException productWriteError(SQLException e) {
        return e.getErrorCode() == 1452
                ? new IllegalArgumentException("The selected category does not exist.", e)
                : new DataAccessException("Could not save the stock change.", e);
    }

    private LocalDate parseExpirationDate(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            LocalDate date = LocalDate.parse(value.strip());
            if (date.getYear() < 1000 || date.getYear() > 9999) {
                throw new IllegalArgumentException("Enter a year between 1000 and 9999.");
            }
            return date;
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Enter a valid expiration date.");
        }
    }

    public static class CategoryConflictException extends RuntimeException {
        public CategoryConflictException(String message, SQLException cause) {
            super(message, cause);
        }
    }

    public List<Category> findCategories() {
        String sql = """
                SELECT c.category_id, c.category_name, c.description,
                       (SELECT COUNT(*) FROM products p WHERE p.category_id = c.category_id) AS product_count
                FROM categories c ORDER BY c.category_name, c.category_id
                """;
        List<Category> categories = new ArrayList<>();
        try (var connection = connect(); var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                categories.add(new Category(rows.getInt("category_id"),
                        rows.getString("category_name"), rows.getString("description"),
                        rows.getLong("product_count")));
            }
            return categories;
        } catch (SQLException e) {
            throw new DataAccessException("Could not load categories.", e);
        }
    }

    public void insertCategory(String name, String description) {
        try (var connection = connect()) {
            insertCategory(connection, name, description);
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                throw new CategoryConflictException("That category already exists.", e);
            }
            throw new DataAccessException("Could not add category.", e);
        }
    }

    private int insertCategory(Connection connection, String name, String description) throws SQLException {
        String sql = "INSERT INTO categories (category_name, description) VALUES (?, ?)";
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, name);
            statement.setString(2, description);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (keys.next()) return keys.getInt(1);
            }
            throw new SQLException("MySQL did not return the category ID.");
        }
    }

    public boolean deleteCategory(int id, Integer replacementId, String replacementName) {
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                if (replacementId != null || replacementName != null) {
                    if (!lockCategory(connection, id)) {
                        connection.rollback();
                        return false;
                    }
                    int destinationId = replacementId != null ? replacementId
                            : insertCategory(connection, replacementName, null);
                    moveCategoryProducts(connection, id, destinationId);
                }

                boolean deleted;
                try (var statement = connection.prepareStatement("DELETE FROM categories WHERE category_id = ?")) {
                    statement.setInt(1, id);
                    deleted = statement.executeUpdate() == 1;
                }
                connection.commit();
                return deleted;
            } catch (SQLException e) {
                rollback(connection, e);
                throw e;
            }
        } catch (SQLException e) {
            throw switch (e.getErrorCode()) {
                case 1062 -> new CategoryConflictException("That replacement category already exists.", e);
                case 1451 -> new CategoryConflictException("Choose a category to move these products to before deleting.", e);
                case 1452 -> new CategoryConflictException("The replacement category no longer exists.", e);
                case 1205, 1213 -> new CategoryConflictException("Categories changed at the same time. Try again.", e);
                default -> new DataAccessException("Could not delete category.", e);
            };
        }
    }

    private boolean lockCategory(Connection connection, int id) throws SQLException {
        String sql = "SELECT category_id FROM categories WHERE category_id = ? FOR UPDATE";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, id);
            try (var row = statement.executeQuery()) {
                return row.next();
            }
        }
    }

    private void moveCategoryProducts(Connection connection, int sourceId, int destinationId) throws SQLException {
        String sql = "UPDATE products SET category_id = ? WHERE category_id = ?";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, destinationId);
            statement.setInt(2, sourceId);
            statement.executeUpdate();
        }
    }
}
