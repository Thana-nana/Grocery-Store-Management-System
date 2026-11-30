package grocerystore.model.user;

public abstract class User {
    private final int id;
    private final String username;
    private final String role;
    private final String name;
    private final String address;

    protected User(int id, String username, String role, String name, String address) {
        this.id = id;
        this.username = username;
        this.role = role;
        this.name = name;
        this.address = address;
    }

    public int getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getName() { return name; }

    public String getAddress() { return address; }

    public String getRole() {
        return role;
    }
}