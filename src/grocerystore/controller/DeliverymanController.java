package grocerystore.controller;

import grocerystore.dao.OrderDAO;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public class DeliverymanController implements HttpHandler {
    private final Gson gson = new Gson();
    private final LoginSessions sessions;
    private final OrderDAO orderDAO;

    private record StatusChange(int orderId, String status) {}

    public DeliverymanController(LoginSessions sessions, OrderDAO orderDAO) {
        this.sessions = sessions;
        this.orderDAO = orderDAO;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"/api/deliveryman/orders".equals(exchange.getRequestURI().getPath())) {
                sendJson(exchange, 404, Map.of("message", "Not found."));
                return;
            }
            String method = exchange.getRequestMethod();
            if (!"GET".equals(method) && !"PATCH".equals(method)) {
                exchange.getResponseHeaders().set("Allow", "GET, PATCH");
                sendJson(exchange, 405, Map.of("message", "Method not allowed."));
                return;
            }
            var user = sessions.findUser(LoginSessions.readToken(exchange.getRequestHeaders().get("Cookie")));
            if (user.isEmpty()) {
                sendJson(exchange, 401, Map.of("message", "Please log in again."));
                return;
            }
            if (!"DELIVERYMAN".equals(user.get().getRole())) {
                sendJson(exchange, 403, Map.of("message", "Deliveryman access required."));
                return;
            }
            int deliverymanId = user.get().getId();
            try {
                if ("GET".equals(method)) {
                    sendJson(exchange, 200, orderDAO.findForDeliveryman(deliverymanId));
                    return;
                }
                byte[] body = exchange.getRequestBody().readNBytes(1025);
                if (body.length > 1024) {
                    sendJson(exchange, 413, Map.of("message", "Delivery request is too large."));
                    return;
                }
                StatusChange request = gson.fromJson(new String(body, StandardCharsets.UTF_8), StatusChange.class);
                if (request == null || request.orderId() <= 0 || request.status() == null) {
                    throw new IllegalArgumentException("Enter a valid order and delivery status.");
                }
                if (!orderDAO.updateStatus(request.orderId(), deliverymanId, request.status())) {
                    sendJson(exchange, 409, Map.of("message", "This order changed or is no longer available to you."));
                    return;
                }
                sendJson(exchange, 200, Map.of("message", "Delivery status updated."));
            } catch (JsonParseException e) {
                sendJson(exchange, 400, Map.of("message", "Invalid delivery request."));
            } catch (IllegalArgumentException e) {
                sendJson(exchange, 400, Map.of("message", e.getMessage()));
            } catch (IllegalStateException e) {
                sendJson(exchange, 503, Map.of("message", e.getMessage()));
            }
        }
    }

    private void sendJson(HttpExchange exchange, int status, Object data) throws IOException {
        byte[] body = gson.toJson(data).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }
}
