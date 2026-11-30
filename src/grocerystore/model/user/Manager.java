package grocerystore.model.user;

public final class Manager extends Staff {
    public Manager(int id, String username, String name, String address, String staffId) {
        super(id, username, "MANAGER", name, address, staffId);
    }
}
