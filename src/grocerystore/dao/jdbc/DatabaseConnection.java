package grocerystore.dao.jdbc;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

public final class DatabaseConnection implements AutoCloseable {
    private final HikariDataSource dataSource;

    private DatabaseConnection() {
        dataSource = createDataSource();
    }

    private static class Instance {
        private static final DatabaseConnection CONNECTION = new DatabaseConnection();
    }

    public static DatabaseConnection getInstance() {
        return Instance.CONNECTION;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    @Override
    public void close() {
        dataSource.close();
    }

    private static HikariDataSource createDataSource() {
        DatabaseConfig db = databaseConfig();
        var config = new HikariConfig();
        config.setJdbcUrl(db.url());
        config.setUsername(db.user());
        config.setPassword(db.password());
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(12000);
        config.setKeepaliveTime(0);
        config.setInitializationFailTimeout(-1);
        config.addDataSourceProperty("connectTimeout", "8000");
        return new HikariDataSource(config);
    }

    private record DatabaseConfig(String url, String user, String password) {}

    private static DatabaseConfig databaseConfig() {
        String url = System.getenv().getOrDefault(
                "GROCERY_DB_URL", "jdbc:mysql://localhost:3306/grocery_store");
        String user = System.getenv("GROCERY_DB_USER");
        String password = System.getenv("GROCERY_DB_PASSWORD");

        if (user == null || user.isBlank() || password == null) {
            throw new IllegalStateException(
                    "Set GROCERY_DB_USER and GROCERY_DB_PASSWORD before starting the server.");
        }

        return new DatabaseConfig(url, user, password);
    }
}
