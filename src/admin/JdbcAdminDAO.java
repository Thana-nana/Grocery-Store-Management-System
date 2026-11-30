package admin;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.mindrot.jbcrypt.BCrypt;

public class JdbcAdminDAO {
    private final String databaseUrl;
    private final String databaseUser;
    private final String databasePassword;

    public JdbcAdminDAO(String databaseUrl, String databaseUser, String databasePassword) {
        this.databaseUrl = databaseUrl;
        this.databaseUser = databaseUser;
        this.databasePassword = databasePassword;
    }

    public record StaffAccount(
            String name, String username, String phone, String staffId, String password
    ) {
        public StaffAccount validated() {
            String cleanName = name == null ? "" : name.strip();
            String cleanUsername = username == null ? "" : username.strip();
            String cleanPhone = phone == null ? "" : phone.strip();
            String cleanStaffId = staffId == null ? "" : staffId.strip();

            if (cleanName.isEmpty() || cleanName.length() > 100
                    || cleanUsername.isEmpty() || cleanUsername.length() > 50
                    || !cleanPhone.matches("[0-9]{9,11}")
                    || !cleanStaffId.matches("[A-Za-z0-9_-]{1,20}")) {
                throw new IllegalArgumentException("Check the name, username, phone and staff ID.");
            }
            if (password == null || password.isBlank() || password.length() < 8
                    || password.getBytes(StandardCharsets.UTF_8).length > 72) {
                throw new IllegalArgumentException("Use a password of at least 8 characters and at most 72 UTF-8 bytes.");
            }
            return new StaffAccount(cleanName, cleanUsername, cleanPhone, cleanStaffId, password);
        }
    }

    public enum BootstrapResult { CREATED, ADMIN_EXISTS, DUPLICATE_ACCOUNT }

    public boolean createStaff(StaffAccount account, String role) {
        if (!"MANAGER".equals(role) && !"DELIVERYMAN".equals(role)) {
            throw new IllegalArgumentException("Choose Manager or Deliveryman.");
        }
        StaffAccount staff = account.validated();
        try (var connection = connect()) {
            return insertAccount(connection, staff, role);
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not create the staff account.", exception);
        }
    }

    BootstrapResult bootstrapAdmin(StaffAccount account) throws SQLException {
        StaffAccount admin = account.validated();
        try (var connection = connect()) {
            try (var lock = connection.prepareStatement(
                    "SELECT GET_LOCK(CONCAT(LEFT(DATABASE(), 48), ':first-admin'), 5)");
                 var result = lock.executeQuery()) {
                if (!result.next() || result.getInt(1) != 1) {
                    throw new SQLException("Could not acquire the first-admin setup lock.");
                }
            }

            try (var statement = connection.prepareStatement(
                    "SELECT 1 FROM accounts WHERE role = 'ADMIN' AND deleted_at IS NULL LIMIT 1");
                 var result = statement.executeQuery()) {
                if (result.next()) {
                    return BootstrapResult.ADMIN_EXISTS;
                }
            }

            return insertAccount(connection, admin, "ADMIN")
                    ? BootstrapResult.CREATED : BootstrapResult.DUPLICATE_ACCOUNT;
        }
    }

    public record ManagedAccount(int id, String name, String username, String role, String staffId, boolean active) {}

    public List<ManagedAccount> findAccounts() {
        String sql = """
                SELECT user_id, name, username, role, staff_id, active
                FROM accounts WHERE deleted_at IS NULL ORDER BY name, user_id
                """;
        try (var connection = connect();
             var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            var accounts = new ArrayList<ManagedAccount>();
            while (rows.next()) {
                accounts.add(new ManagedAccount(rows.getInt("user_id"), rows.getString("name"),
                        rows.getString("username"), rows.getString("role"), rows.getString("staff_id"),
                        rows.getBoolean("active")));
            }
            return accounts;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load accounts.", e);
        }
    }

    public boolean setAccountActive(int id, boolean active) {
        return updateDirectory(id, active);
    }

    public boolean deleteAccount(int id) {
        return updateDirectory(id, null);
    }

    private boolean updateDirectory(int id, Boolean active) {
        try (var connection = connect();
             var query = connection.prepareStatement("SELECT role FROM accounts WHERE user_id = ? AND deleted_at IS NULL")) {
            query.setInt(1, id);
            String role;
            try (var rows = query.executeQuery()) {
                if (!rows.next()) return false;
                role = rows.getString(1);
            }
            String table = switch (role) {
                case "CUSTOMER" -> "users";
                case "MANAGER", "DELIVERYMAN" -> "staff";
                default -> "accounts";
            };
            if ("accounts".equals(table) && active != null) return false;
            String sql;
            if (active != null) sql = "UPDATE " + table + " SET active = ? WHERE user_id = ?";
            else if ("accounts".equals(table)) sql = "UPDATE accounts SET active = FALSE, deleted_at = CURRENT_TIMESTAMP WHERE user_id = ? AND deleted_at IS NULL";
            else sql = "DELETE FROM " + table + " WHERE user_id = ?";
            try (var change = connection.prepareStatement(sql)) {
                int param = 1;
                if (active != null) change.setBoolean(param++, active);
                change.setInt(param, id);
                return change.executeUpdate() == 1;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not update the account.", e);
        }
    }
    private Connection connect() throws SQLException {
        return DriverManager.getConnection(databaseUrl, databaseUser, databasePassword);
    }

    private boolean insertAccount(Connection connection, StaffAccount account, String role)
            throws SQLException {
        String sql = """
                INSERT INTO accounts (name, username, phone_number, staff_id, password, role)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, account.name());
            statement.setString(2, account.username());
            statement.setString(3, account.phone());
            statement.setString(4, account.staffId());
            statement.setString(5, BCrypt.hashpw(account.password(), BCrypt.gensalt(12)));
            statement.setString(6, role);
            statement.executeUpdate();
            return true;
        } catch (SQLException exception) {
            if (exception.getErrorCode() == 1062) {
                return false;
            }
            throw exception;
        }
    }
}
