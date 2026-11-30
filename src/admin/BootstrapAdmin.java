package admin;

import java.sql.SQLException;
import java.util.Arrays;

public final class BootstrapAdmin {
    public static void main(String[] args) {
        var console = System.console();
        if (console == null) {
            System.err.println("Run this command in an interactive PowerShell or Windows Terminal.");
            System.exit(1);
            return;
        }

        String url = System.getenv().getOrDefault("GROCERY_DB_URL", "jdbc:mysql://localhost:3306/grocery_store");
        String dbUser = System.getenv().getOrDefault("GROCERY_DB_USER", "root");
        String configuredPassword = System.getenv("GROCERY_DB_PASSWORD");
        char[] dbPassword = configuredPassword == null
                ? console.readPassword("MySQL password for %s: ", dbUser)
                : configuredPassword.toCharArray();
        if (dbPassword == null) return;

        try {
            String name = console.readLine("Admin name: ");
            String username = console.readLine("Admin username: ");
            String phone = console.readLine("Admin phone (9-11 digits): ");
            String staffId = console.readLine("Admin staff ID: ");
            char[] password = console.readPassword("New website password: ");
            if (password == null) return;

            try {
                char[] confirmation = console.readPassword("Confirm website password: ");
                if (confirmation == null) return;
                boolean matches = Arrays.equals(password, confirmation);
                Arrays.fill(confirmation, '\0');
                if (!matches) {
                    System.err.println("The website passwords do not match.");
                    return;
                }

                var dao = new JdbcAdminDAO(url, dbUser, new String(dbPassword));
                var account = new JdbcAdminDAO.StaffAccount(
                        name, username, phone, staffId, new String(password));
                switch (dao.bootstrapAdmin(account)) {
                    case CREATED -> System.out.println("Admin account created. Log in on the website.");
                    case ADMIN_EXISTS -> System.out.println("An Admin account already exists.");
                    case DUPLICATE_ACCOUNT -> System.err.println("That username, phone number or staff ID already exists.");
                }
            } finally {
                Arrays.fill(password, '\0');
            }
        } catch (SQLException exception) {
            if (exception.getErrorCode() == 1265) {
                System.err.println("The accounts.role column must allow ADMIN. Run src/admin/migrations/add_admin_role.sql on the legacy schema before initialization.");
            } else {
                System.err.printf("MySQL error %d: %s%n", exception.getErrorCode(), exception.getMessage());
            }
        } catch (IllegalArgumentException exception) {
            System.err.println(exception.getMessage());
        } finally {
            Arrays.fill(dbPassword, '\0');
        }
    }
}
