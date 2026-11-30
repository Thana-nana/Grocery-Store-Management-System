package grocerystore.controller;

import grocerystore.dao.OrderDAO;
import grocerystore.dao.ProductDAO;
import grocerystore.model.order.PlaceOrderRequest;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class CustomerController {
    private final Gson gson = new Gson();
    private final LoginSessions sessions;
    private final OrderDAO orderDAO;
    private final ProductDAO productDAO;

    public CustomerController(LoginSessions sessions, OrderDAO orderDAO, ProductDAO productDAO) {
        this.sessions = sessions;
        this.orderDAO = orderDAO;
        this.productDAO = productDAO;
    }

    public void registerRoutes(HttpServer server) {
        server.createContext("/api/products", this::handleCatalog);
        server.createContext("/api/orders", this::handleOrders);
    }

    private void handleCatalog(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"/api/products".equals(exchange.getRequestURI().getPath())) {
                sendJson(exchange, 404, Map.of("message", "Not found."));
                return;
            }

            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                sendJson(exchange, 405, Map.of("message", "Use GET to load products."));
                return;
            }

            try {
                sendJson(exchange, 200, productDAO.findAll());
            } catch (IllegalStateException e) {
                sendJson(exchange, 503, Map.of("message", "Could not load products."));
            }
        }
    }

    private void handleOrders(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"/api/orders".equals(exchange.getRequestURI().getPath())) {
                sendJson(exchange, 404, Map.of("message", "Not found."));
                return;
            }

            String method = exchange.getRequestMethod();
            if (!"POST".equals(method) && !"GET".equals(method)) {
                exchange.getResponseHeaders().set("Allow", "GET, POST");
                sendJson(exchange, 405, Map.of("message", "Use GET or POST for orders."));
                return;
            }

            var user = sessions.findUser(LoginSessions.readToken(exchange.getRequestHeaders().get("Cookie")));
            if (user.isEmpty()) {
                sendJson(exchange, 401, Map.of("message", "Please log in again."));
                return;
            }

            if (!"CUSTOMER".equals(user.get().getRole())) {
                sendJson(exchange, 403, Map.of("message", "Only customers can place orders."));
                return;
            }

            if ("GET".equals(method)) {
                try {
                    sendJson(exchange, 200, orderDAO.viewMyOrders(user.get().getId()));
                } catch (IllegalStateException e) {
                    sendJson(exchange, 503, Map.of("message", "Could not load orders."));
                }
                return;
            }

            byte[] body = exchange.getRequestBody().readNBytes(8193);
            if (body.length > 8192) {
                sendJson(exchange, 413, Map.of("message", "Order request is too large."));
                return;
            }

            try {
                PlaceOrderRequest request = gson.fromJson(
                        new String(body, StandardCharsets.UTF_8),
                        PlaceOrderRequest.class
                );

                if (request == null) {
                    sendJson(exchange, 400, Map.of("message", "The order is empty."));
                    return;
                }

                int orderId = orderDAO.createOrder(user.get().getId(), request);
                sendJson(exchange, 201, Map.of("id", orderId));
            } catch (JsonParseException e) {
                sendJson(exchange, 400, Map.of("message", "Invalid order request."));
            } catch (IllegalArgumentException e) {
                sendJson(exchange, 400, Map.of("message", e.getMessage()));
            } catch (IllegalStateException e) {
                sendJson(exchange, 503, Map.of("message", "Could not save the order."));
            }
        }
    }

    private void sendJson(HttpExchange exchange, int status, Object data)
            throws IOException {
        byte[] body = gson.toJson(data).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }
}
