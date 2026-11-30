package grocerystore.dao;

import grocerystore.dao.jdbc.JdbcOrderDAO;
import grocerystore.dao.jdbc.JdbcProductDAO;
import grocerystore.dao.jdbc.JdbcUserDAO;

import javax.sql.DataSource;

public final class DaoFactory {
    private final UserDAO userDAO;
    private final ProductDAO productDAO;
    private final OrderDAO orderDAO;

    public DaoFactory(DataSource dataSource) {
        userDAO = new JdbcUserDAO(dataSource);
        productDAO = new JdbcProductDAO(dataSource);
        orderDAO = new JdbcOrderDAO(dataSource);
    }

    public UserDAO getUserDAO() { return userDAO; }
    public ProductDAO getProductDAO() { return productDAO; }
    public OrderDAO getOrderDAO() { return orderDAO; }
}
