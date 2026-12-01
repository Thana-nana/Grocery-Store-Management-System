package grocerystore.model.product;

import java.math.BigDecimal;

public record CreateProductRequest(
        String name,
        int categoryId,
        BigDecimal price,
        int quantity,
        int lowStockThreshold,
        String expirationDate,
        String image
) {
    public void validate() {
        if (name == null || name.isBlank() || name.strip().length() > 150) {
            throw new IllegalArgumentException("Enter a product name of up to 150 characters.");
        }
        if (categoryId <= 0) {
            throw new IllegalArgumentException("Choose a valid category.");
        }
        if (price == null || price.signum() < 0
                || price.compareTo(new BigDecimal("99999999.99")) > 0
                || price.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Enter a valid price with up to two decimal places.");
        }
        if (quantity < 0 || lowStockThreshold < 0) {
            throw new IllegalArgumentException("Quantity and stock threshold cannot be negative.");
        }
    }
}