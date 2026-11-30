package grocerystore.model.user;

public final class Customer extends User {
    public Customer(int id, String username, String name, String address) {
        super(id, username, "CUSTOMER", name, address);
    }
}
