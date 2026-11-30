package admin;

import java.io.Console;
import java.util.Arrays;

public final class CreateStaff {
    public static void main(String[] args) {
        Console console = System.console();
        if (console == null) {
            System.err.println("Open an interactive terminal and run this command again.");
            System.exit(1);
            return;
        }

        String selection = args.length == 0
                ? console.readLine("Role (1 = Manager, 2 = Deliveryman): ")
                : args[0];
        if (selection == null) return;
        String role = switch (selection.strip().toUpperCase(java.util.Locale.ROOT)) {
            case "1", "MANAGER" -> "MANAGER";
            case "2", "DELIVERYMAN" -> "DELIVERYMAN";
            default -> "";
        };
        if (role.isEmpty() || args.length > 1) {
            System.err.println("Choose 1 for Manager or 2 for Deliveryman.");
            System.exit(1);
            return;
        }

        String url = System.getenv().getOrDefault("GROCERY_DB_URL", "jdbc:mysql://localhost:3306/grocery_store");
        String dbUser = System.getenv().getOrDefault("GROCERY_DB_USER", "root");
        String configuredPassword = System.getenv("GROCERY_DB_PASSWORD");
        char[] dbPassword = configuredPassword != null ? configuredPassword.toCharArray() : console.readPassword("MySQL password for %s: ", dbUser);
        if (dbPassword == null) return;

        try {
            String name = console.readLine("Staff name: ");
            String username = console.readLine("New staff username: ");
            String phone = console.readLine("Phone (9-11 digits): ");
            String staffId = console.readLine("Staff ID: ");
            char[] password = console.readPassword("New website password: ");
            if (password == null) return;

            try {
                char[] confirmation = console.readPassword("Confirm new website password: ");
                if (confirmation == null) return;
                boolean matches = Arrays.equals(password, confirmation);
                Arrays.fill(confirmation, '\0');
                if (!matches) {
                    System.err.println("The website passwords do not match.");
                    return;
                }

                var dao = new JdbcAdminDAO(url, dbUser, new String(dbPassword));
                var account = new JdbcAdminDAO.StaffAccount(name, username, phone, staffId, new String(password));
                if (dao.createStaff(account, role)) {
                    System.out.println(role + " account created. Log in with the new website credentials.");
                } else {
                    System.err.println("That username, phone number or staff ID already exists.");
                }
            } finally {
                Arrays.fill(password, '\0');
            }
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
        } catch (IllegalStateException e) {
            if (e.getCause() instanceof java.sql.SQLException sql) {
                System.err.printf("MySQL error %d: %s%n", sql.getErrorCode(), sql.getMessage());
            } else {
                System.err.println(e.getMessage());
            }
        } finally {
            Arrays.fill(dbPassword, '\0');
        }
    }
}
