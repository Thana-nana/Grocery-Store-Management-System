package grocerystore.model.product;

public record InventoryBatch(
        int id, int quantity, Integer receivedQuantity, String expirationDate,
        String restockDate, Integer daysUntilExpiry, Product.ExpiryStatus expiryStatus
) {}
