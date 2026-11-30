package grocerystore.model.user;

public final class Deliveryman extends Staff {
    public Deliveryman(int id, String username, String name, String address, String staffId) {
        super(id, username, "DELIVERYMAN", name, address, staffId);
    }
}
