package runtime;

import java.sql.DriverManager;
import java.sql.SQLException;

public final class CreateLocalDatabase {
    private CreateLocalDatabase() {}

    public static void main(String[] args) throws SQLException {
        String user = System.getenv("GROCERY_DB_USER");
        String password = System.getenv("GROCERY_DB_PASSWORD");
        if (user == null || user.isBlank() || password == null) {
            throw new IllegalStateException("Set the local MySQL username and password.");
        }

        try (var connection = DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/", user, password);
             var statement = connection.createStatement()) {
            statement.executeUpdate(
                    "CREATE DATABASE IF NOT EXISTS grocery_store_demo CHARACTER SET utf8mb4");
        }
    }
}
