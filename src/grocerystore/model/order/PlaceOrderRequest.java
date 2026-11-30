package grocerystore.model.order;

import java.util.List;

public record PlaceOrderRequest(List<Item> items) {
        public void validate() {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Your cart is empty.");
        }

        var productIds = new java.util.HashSet<Integer>();

        for (Item item : items) {
            if (item == null || item.productId() <= 0 || item.qty() <= 0) {
                throw new IllegalArgumentException("Invalid product or quantity.");
            }

            if (!productIds.add(item.productId())) {
                throw new IllegalArgumentException("Duplicate product in cart.");
            }
        }
    }
    public record Item(int productId, int qty) {
    }
}