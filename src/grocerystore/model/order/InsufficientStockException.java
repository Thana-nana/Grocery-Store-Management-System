package grocerystore.model.order;

public final class InsufficientStockException extends IllegalArgumentException {
    public InsufficientStockException(int productId) {
        super("Not enough unexpired stock for product: " + productId);
    }
}
