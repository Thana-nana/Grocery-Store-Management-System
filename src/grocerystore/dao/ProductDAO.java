package grocerystore.dao;

import grocerystore.model.product.Category;
import grocerystore.model.product.Product;
import grocerystore.model.product.CreateProductRequest;

import java.util.List;

public interface ProductDAO {
    List<Product> findAll();
    List<Product> findForManager();
    int insert(CreateProductRequest request);
    boolean update(int id, CreateProductRequest request);
    boolean updateStock(int productId, int quantity, String expirationDate);
    boolean delete(int id);
    boolean discardBatch(int productId, int batchId);
    List<Category> findCategories();
    void insertCategory(String name, String description);
    boolean deleteCategory(int id, Integer replacementId, String replacementName);
}
