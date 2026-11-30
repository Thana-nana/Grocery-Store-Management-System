package grocerystore.dao;

import grocerystore.model.order.Order;
import grocerystore.model.order.OrderContact;
import grocerystore.model.order.PlaceOrderRequest;

import java.util.List;

public interface OrderDAO {
    int createOrder(int customerId, PlaceOrderRequest request);
    List<Order> viewMyOrders(int customerId);
    List<Order> findAll();
    List<Order> findForDeliveryman(int deliverymanId);
    List<OrderContact> findOrderContacts(boolean deliverymen);
    boolean assignDeliveryman(int orderId, int deliverymanId, Integer previousDeliverymanId);
    boolean updateStatus(int orderId, int deliverymanId, String nextStatus);
}
