package grocerystore.model.order;

import java.math.BigDecimal;
import java.util.List;

public record Order(
        int id, String customerName, String date, String dateTime, OrderStatus status,
        BigDecimal total, String address, Integer deliverymanId, String deliverymanName,
        List<Order.Item> items
) {
    public int getOrderID() { return id; }

    public OrderStatus getStatus() { return status; }

    public List<Item> getItems() { return items; }

    public record Item(
            int productId, String name, int qty, BigDecimal unitPrice
    ) {}
}
