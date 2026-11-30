package grocerystore.dao.jdbc;

import grocerystore.dao.DataAccessException;

import grocerystore.model.order.OrderStatus;
import grocerystore.model.order.InsufficientStockException;

import grocerystore.model.order.Order;
import grocerystore.model.order.OrderContact;
import grocerystore.dao.OrderDAO;

import grocerystore.model.order.PlaceOrderRequest;
import grocerystore.model.product.Product;

import java.math.BigDecimal;
import java.sql.Connection;
import javax.sql.DataSource;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;

public class JdbcOrderDAO implements OrderDAO {
    private static final DateTimeFormatter ORDER_DATE_TIME =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");

    private final DataSource dataSource;

    public JdbcOrderDAO(DataSource dataSource) {
        this.dataSource = dataSource;
    }
    private int insertOrder(
            Connection connection,
            int customerId,
            BigDecimal total,
            String deliveryAddress
    ) throws SQLException {
        String sql = """
                INSERT INTO orders (customer_id, total_amount, delivery_address)
                VALUES (?, ?, ?)
                """;

        try (var statement = connection.prepareStatement(
                sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setInt(1, customerId);
            statement.setBigDecimal(2, total);
            statement.setString(3, deliveryAddress);
            statement.executeUpdate();

            try (var keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
                throw new SQLException("MySQL did not return an order ID.");
            }
        }
    }
        private record OrderLine(int productId, int qty, BigDecimal unitPrice) {}

    private void insertOrderItems(
            Connection connection,
            int orderId,
            List<OrderLine> lines
    ) throws SQLException {
        String sql = """
                INSERT INTO order_items (order_id, product_id, quantity, unit_price)
                VALUES (?, ?, ?, ?)
                """;

        try (var statement = connection.prepareStatement(sql)) {
            for (OrderLine line : lines) {
                statement.setInt(1, orderId);
                statement.setInt(2, line.productId());
                statement.setInt(3, line.qty());
                statement.setBigDecimal(4, line.unitPrice());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private OrderLine consumeOrderLine(Connection connection, PlaceOrderRequest.Item item)
            throws SQLException {
        BigDecimal price;
        try (var product = connection.prepareStatement(
                "SELECT price FROM products WHERE product_id = ? AND active = TRUE FOR UPDATE")) {
            product.setInt(1, item.productId());
            try (var row = product.executeQuery()) {
                if (!row.next()) {
                    throw new IllegalArgumentException("Product is no longer available: " + item.productId());
                }
                price = row.getBigDecimal("price");
            }
        }

        String select = """
                SELECT batch_id, quantity FROM inventory_batches
                WHERE product_id = ? AND quantity > 0 AND discarded_at IS NULL
                  AND (expiration_date IS NULL OR expiration_date >= CURRENT_DATE)
                ORDER BY expiration_date IS NULL, expiration_date, batch_id
                FOR UPDATE
                """;
        String update = "UPDATE inventory_batches SET quantity = quantity - ? WHERE batch_id = ?";
        int remaining = item.qty();
        try (var batches = connection.prepareStatement(select);
             var decrement = connection.prepareStatement(update)) {
            batches.setInt(1, item.productId());
            try (var rows = batches.executeQuery()) {
                while (remaining > 0 && rows.next()) {
                    int taken = Math.min(remaining, rows.getInt("quantity"));
                    decrement.setInt(1, taken);
                    decrement.setInt(2, rows.getInt("batch_id"));
                    decrement.addBatch();
                    remaining -= taken;
                }
            }
            if (remaining > 0) {
                throw new InsufficientStockException(item.productId());
            }
            decrement.executeBatch();
        }
        return new OrderLine(item.productId(), item.qty(), price);
    }

    public int createOrder(int customerId, PlaceOrderRequest request) {
        request.validate();

        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);

            try {
                String address = findCustomerAddress(connection, customerId);
                var lines = new ArrayList<OrderLine>();
                BigDecimal total = BigDecimal.ZERO;

                var items = request.items().stream()
                        .sorted(java.util.Comparator.comparingInt(
                                PlaceOrderRequest.Item::productId))
                        .toList();

                for (var item : items) {
                    OrderLine line = consumeOrderLine(connection, item);
                    lines.add(line);
                    total = total.add(line.unitPrice()
                            .multiply(BigDecimal.valueOf(line.qty())));
                }

                int orderId = insertOrder(connection, customerId, total, address);
                insertOrderItems(connection, orderId, lines);


                connection.commit();
                return orderId;
            } catch (SQLException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not save the order.", e);
        }
    }

    public List<Order> viewMyOrders(int customerId) {
        return readOrders(customerId, null);
    }

    public List<Order> findAll() {
        return readOrders(null, null);
    }

    public List<Order> findForDeliveryman(int deliverymanId) {
        return readOrders(null, deliverymanId);
    }

    public List<OrderContact> findOrderContacts(boolean deliverymen) {
        String sql = """
                SELECT user_id, name, username, staff_id FROM accounts
                WHERE active = TRUE AND role = ?
                  AND (role = 'DELIVERYMAN' OR NULLIF(TRIM(address), '') IS NOT NULL)
                ORDER BY name, user_id
                """;
        var contacts = new ArrayList<OrderContact>();
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(sql)) {
            statement.setString(1, deliverymen ? "DELIVERYMAN" : "CUSTOMER");
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    contacts.add(new OrderContact(rows.getInt("user_id"), rows.getString("name"),
                            rows.getString("username"), rows.getString("staff_id")));
                }
            }
            return contacts;
        } catch (SQLException e) {
            throw new DataAccessException("Could not load order contacts.", e);
        }
    }

    public boolean assignDeliveryman(int orderId, int deliverymanId, Integer previousDeliverymanId) {
        String sql = """
                UPDATE orders o
                JOIN accounts d ON d.user_id = ? AND d.role = 'DELIVERYMAN' AND d.active = TRUE
                SET o.deliveryman_id = d.user_id
                WHERE o.order_id = ? AND o.status = 'PENDING' AND o.deliveryman_id <=> ?
                """;
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, deliverymanId);
            statement.setInt(2, orderId);
            statement.setObject(3, previousDeliverymanId, java.sql.Types.INTEGER);
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DataAccessException("Could not assign deliveryman.", e);
        }
    }

    public boolean updateStatus(int orderId, int deliverymanId, String nextStatus) {
        String previousStatus = switch (nextStatus) {
            case "BEING_DELIVERED" -> "PENDING";
            case "DELIVERED" -> "BEING_DELIVERED";
            default -> throw new IllegalArgumentException("Invalid delivery status.");
        };
        String sql = """
                UPDATE orders o JOIN accounts d ON d.user_id = o.deliveryman_id
                SET o.status = ?
                WHERE o.order_id = ? AND d.user_id = ? AND d.role = 'DELIVERYMAN'
                  AND d.active = TRUE AND o.status = ?
                """;
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(sql)) {
            statement.setString(1, nextStatus);
            statement.setInt(2, orderId);
            statement.setInt(3, deliverymanId);
            statement.setString(4, previousStatus);
            return statement.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DataAccessException("Could not update delivery status.", e);
        }
    }

    private List<Order> readOrders(Integer customerId, Integer deliverymanId) {
        String sql = """
                SELECT o.order_id, c.name AS customer_name, o.order_date,
                       o.status, o.total_amount, o.delivery_address,
                       o.deliveryman_id, d.name AS deliveryman_name, i.product_id,
                       p.product_name, i.quantity, i.unit_price
                FROM orders o
                JOIN accounts c ON c.user_id = o.customer_id
                LEFT JOIN accounts d ON d.user_id = o.deliveryman_id
                JOIN order_items i ON i.order_id = o.order_id
                JOIN products p ON p.product_id = i.product_id
                WHERE (? IS NULL OR o.customer_id = ?)
                  AND (? IS NULL OR o.deliveryman_id = ?)
                ORDER BY o.order_date DESC, o.order_id DESC, i.product_id
                """;

        var orders = new LinkedHashMap<Integer, Order>();
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, customerId, java.sql.Types.INTEGER);
            statement.setObject(2, customerId, java.sql.Types.INTEGER);
            statement.setObject(3, deliverymanId, java.sql.Types.INTEGER);
            statement.setObject(4, deliverymanId, java.sql.Types.INTEGER);

            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    int orderId = rows.getInt("order_id");
                    Order order = orders.get(orderId);

                    if (order == null) {
                        var placedAt = rows.getObject("order_date", LocalDateTime.class);
                        order = new Order(
                                orderId,
                                rows.getString("customer_name"),
                                placedAt.toLocalDate().toString(),
                                placedAt.format(ORDER_DATE_TIME),
                                OrderStatus.valueOf(rows.getString("status")),
                                rows.getBigDecimal("total_amount"),
                                rows.getString("delivery_address"),
                                rows.getObject("deliveryman_id", Integer.class),
                                rows.getString("deliveryman_name"),
                                new ArrayList<>()
                        );
                        orders.put(orderId, order);
                    }

                    order.getItems().add(new Order.Item(
                            rows.getInt("product_id"), rows.getString("product_name"),
                            rows.getInt("quantity"), rows.getBigDecimal("unit_price")
                    ));
                }
            }
            return new ArrayList<>(orders.values());
        } catch (SQLException e) {
            throw new DataAccessException("Could not load orders.", e);
        }
    }

    private String findCustomerAddress(Connection connection, int customerId)
            throws SQLException {
        String sql = """
                SELECT address FROM accounts
                WHERE user_id = ? AND role = 'CUSTOMER' AND active = TRUE
                """;

        try (var statement = connection.prepareStatement(sql)) {
            statement.setInt(1, customerId);

            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalArgumentException("Customer not found.");
                }

                String address = rows.getString("address");
                if (address == null || address.isBlank()) {
                    throw new IllegalArgumentException("Delivery address is required.");
                }

                return address;
            }
        }
    }

}