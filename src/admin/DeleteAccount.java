package admin;

public final class DeleteAccount {
    public static void main(String[] args) {
        var console = System.console();
        if (console == null) {
            System.err.println("Open the grocery-store service Console to manage accounts.");
            return;
        }
        var dao = new JdbcAdminDAO(System.getenv("GROCERY_DB_URL"),
                System.getenv("GROCERY_DB_USER"), System.getenv("GROCERY_DB_PASSWORD"));
        try {
            var accounts = dao.findAccounts();
            for (var account : accounts) {
                console.printf("%d   %s   %s   %s%n", account.id(), account.role(),
                        account.username(), account.active() ? "Active" : "Disabled");
            }
            String selection = console.readLine("Account ID to delete (Enter to cancel): ");
            if (selection == null || selection.isBlank()) return;
            var target = accounts.stream().filter(a -> Integer.toString(a.id()).equals(selection.strip()))
                    .findFirst();
            if (target.isEmpty()) {
                console.printf("Account ID not found.%n");
                return;
            }
            var account = target.get();
            console.printf("Delete %s (%s)? Order history is kept; unfinished deliveries will be unassigned.%n",
                    account.username(), account.role());
            if (!account.username().equals(console.readLine("Confirm by typing the exact username: "))) return;
            console.printf("%s%n", dao.deleteAccount(account.id()) ? "Account deleted." : "Account already removed.");
        } catch (IllegalStateException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }
}