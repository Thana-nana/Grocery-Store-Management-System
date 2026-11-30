package grocerystore.model.user;

public abstract class Staff extends User {
    private final String staffId;

    protected Staff(int id, String username, String role, String name, String address, String staffId) {
        super(id, username, role, name, address);
        this.staffId = staffId;
    }

    public String getStaffId() { return staffId; }
}
