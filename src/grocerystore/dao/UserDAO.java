package grocerystore.dao;

import grocerystore.model.user.User;

import java.util.Optional;

public interface UserDAO {
    boolean isActive(int id);
    Optional<User> authenticate(String username, String password);

    boolean insert(String name, String username, String phone, String address, String password);
}