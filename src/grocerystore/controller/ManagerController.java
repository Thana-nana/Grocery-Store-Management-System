package grocerystore.controller;

import grocerystore.dao.OrderDAO;
import grocerystore.dao.ProductDAO;
import grocerystore.dao.jdbc.JdbcProductDAO;
import grocerystore.model.product.CreateProductRequest;
import grocerystore.model.product.ProductPhoto;
import grocerystore.model.product.Product;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class ManagerController {
    private final Gson gson = new Gson();
    private final LoginSessions sessions;
    private final OrderDAO orderDAO;
    private final ProductDAO productDAO;

    public ManagerController(LoginSessions sessions, OrderDAO orderDAO, ProductDAO productDAO) {
        this.sessions = sessions;
        this.orderDAO = orderDAO;
        this.productDAO = productDAO;
    }

    public void registerRoutes(HttpServer server) {
        server.createContext("/api/manager/orders", this::handleOrders);
        server.createContext("/api/manager/order-options", this::handleOrders);
        server.createContext("/api/manager/products", this::handleProducts);
        server.createContext("/api/manager/batches", this::handleProducts);
        server.createContext("/api/manager/categories", this::handleCategories);
    }

    private record UpdateRequest(int id, CreateProductRequest product) {}
    private record RestockRequest(int id, int quantity, String expirationDate) {}
    private record RemovalRequest(int id, Integer batchId) {}

    private void handleProducts(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            boolean batchRoute = "/api/manager/batches".equals(path);
            if (!"/api/manager/products".equals(path) && !batchRoute) {
                sendJson(exchange, 404, Map.of("message", "Not found."));
                return;
            }

            String method = exchange.getRequestMethod();
            String allowed = batchRoute ? "DELETE" : "GET, POST, PUT, PATCH, DELETE";
            if (!java.util.Arrays.asList(allowed.split(", ")).contains(method)) {
                exchange.getResponseHeaders().set("Allow", allowed);
                sendJson(exchange, 405, Map.of("message", "Method not allowed."));
                return;
            }

            String token = LoginSessions.readToken(exchange.getRequestHeaders().get("Cookie"));
            var user = sessions.findUser(token);

            if (user.isEmpty()) {
                sendJson(exchange, 401, Map.of("message", "Please log in again."));
                return;
            }

            String role = user.get().getRole();
            if (!"MANAGER".equals(role) && !"ADMIN".equals(role)) {
                sendJson(exchange, 403, Map.of("message", "Manager access required."));
                return;
            }

            if ("GET".equals(method)) {
                try {
                    sendJson(exchange, 200, productDAO.findForManager());
                } catch (IllegalStateException e) {
                    sendJson(exchange, 503, Map.of("message", "Could not load products."));
                }
                return;
            }

            int limit = "PUT".equals(method) || "POST".equals(method) ? ProductPhoto.MAX_REQUEST_BYTES : 8192;
            byte[] body = exchange.getRequestBody().readNBytes(limit + 1);
            if (body.length > limit) {
                sendJson(exchange, 413, Map.of("message", "Product request is too large."));
                return;
            }

            try {
                String json = new String(body, StandardCharsets.UTF_8);
                if ("DELETE".equals(method)) {
                    RemovalRequest removal = gson.fromJson(json, RemovalRequest.class);
                    if (removal == null || removal.id() <= 0
                            || (batchRoute && (removal.batchId() == null || removal.batchId() <= 0))) {
                        sendJson(exchange, 400, Map.of("message", "Enter a valid product or lot ID."));
                        return;
                    }
                    boolean removed = batchRoute
                            ? productDAO.discardBatch(removal.id(), removal.batchId())
                            : productDAO.delete(removal.id());
                    sendJson(exchange, removed ? 200 : 404, Map.of(
                            "message", removed ? (batchRoute ? "Lot removed." : "Product deleted from the active catalog.")
                                    : "That product or lot is no longer available."));
                    return;
                }

                if ("PATCH".equals(method)) {
                    RestockRequest restock = gson.fromJson(json, RestockRequest.class);
                    if (restock == null || restock.id() <= 0 || restock.quantity() <= 0) {
                        sendJson(exchange, 400, Map.of("message", "Enter a valid product and a positive quantity."));
                    } else if (productDAO.updateStock(restock.id(), restock.quantity(), restock.expirationDate())) {
                        sendJson(exchange, 200, Map.of("id", restock.id()));
                    } else {
                        sendJson(exchange, 404, Map.of("message", "Product not found."));
                    }
                    return;
                }

                if ("PUT".equals(method)) {
                    UpdateRequest update = gson.fromJson(json, UpdateRequest.class);
                    if (update == null || update.id() <= 0 || update.product() == null) {
                        sendJson(exchange, 400, Map.of("message", "Enter valid product details and ID."));
                    } else {
                        ProductPhoto.validate(update.product().image());
                        if (productDAO.update(update.id(), update.product())) {
                            sendJson(exchange, 200, Map.of("id", update.id()));
                        } else {
                            sendJson(exchange, 404, Map.of("message", "Product not found."));
                        }
                    }
                    return;
                }

                var request = gson.fromJson(json, CreateProductRequest.class);
                if (request == null) {
                    sendJson(exchange, 400, Map.of("message", "Enter the product details."));
                    return;
                }

                ProductPhoto.validate(request.image());
                int productId = productDAO.insert(request);
                sendJson(exchange, 201, Map.of("id", productId));
            } catch (JsonParseException e) {
                sendJson(exchange, 400, Map.of("message", "Invalid product request."));
            } catch (IllegalArgumentException e) {
                sendJson(exchange, 400, Map.of("message", e.getMessage()));
            } catch (IllegalStateException e) {
                sendJson(exchange, 503, Map.of("message", "Could not save the product."));
            }
        }
    }

    private record NewCategory(String name, String description) {}
    private record CategoryRemoval(int id, Integer replacementId, String replacementName) {}

    private void handleCategories(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"/api/manager/categories".equals(exchange.getRequestURI().getPath())) {
                sendJson(exchange, 404, Map.of("message", "Not found."));
                return;
            }
            String method = exchange.getRequestMethod();
            if (!"GET".equals(method) && !"POST".equals(method) && !"DELETE".equals(method)) {
                exchange.getResponseHeaders().set("Allow", "GET, POST, DELETE");
                sendJson(exchange, 405, Map.of("message", "Method not allowed."));
                return;
            }

            String token = LoginSessions.readToken(exchange.getRequestHeaders().get("Cookie"));
            var user = sessions.findUser(token);
            if (user.isEmpty()) {
                sendJson(exchange, 401, Map.of("message", "Please log in again."));
                return;
            }

            String role = user.get().getRole();
            if (!"MANAGER".equals(role) && !"ADMIN".equals(role)) {
                sendJson(exchange, 403, Map.of("message", "Manager access required."));
                return;
            }

            try {
                if ("GET".equals(method)) {
                    sendJson(exchange, 200, productDAO.findCategories());
                    return;
                }

                byte[] body = exchange.getRequestBody().readNBytes(8193);
                if (body.length > 8192) {
                    sendJson(exchange, 413, Map.of("message", "Category request is too large."));
                    return;
                }
                String json = new String(body, StandardCharsets.UTF_8);
                if ("POST".equals(method)) {
                    addCategory(exchange, gson.fromJson(json, NewCategory.class));
                } else {
                    removeCategory(exchange, gson.fromJson(json, CategoryRemoval.class));
                }
            } catch (JsonParseException e) {
                sendJson(exchange, 400, Map.of("message", "Invalid category request."));
            } catch (JdbcProductDAO.CategoryConflictException e) {
                sendJson(exchange, 409, Map.of("message", e.getMessage()));
            } catch (IllegalStateException e) {
                sendJson(exchange, 503, Map.of("message", e.getMessage()));
            }
        }
    }

    private void addCategory(HttpExchange exchange, NewCategory request) throws IOException {
        String name = request == null || request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 100) {
            sendJson(exchange, 400, Map.of("message", "Enter a category name of 1 to 100 characters."));
            return;
        }
        String description = request.description() == null ? "" : request.description().strip();
        if (description.codePointCount(0, description.length()) > 255) {
            sendJson(exchange, 400, Map.of("message", "Description must be 255 characters or fewer."));
            return;
        }
        productDAO.insertCategory(name, description.isEmpty() ? null : description);
        sendJson(exchange, 201, Map.of("message", "Category added."));
    }

    private void removeCategory(HttpExchange exchange, CategoryRemoval request) throws IOException {
        if (request == null || request.id() <= 0) {
            sendJson(exchange, 400, Map.of("message", "Enter a valid category ID."));
            return;
        }
        Integer replacementId = request.replacementId();
        String replacementName = request.replacementName() == null ? null : request.replacementName().strip();
        if (replacementId != null && (replacementId <= 0 || replacementId == request.id() || replacementName != null)) {
            sendJson(exchange, 400, Map.of("message", "Choose a different category for the products."));
            return;
        }
        if (replacementName != null
                && (replacementName.isEmpty() || replacementName.codePointCount(0, replacementName.length()) > 100)) {
            sendJson(exchange, 400, Map.of("message", "Enter a replacement name of 1 to 100 characters."));
            return;
        }
        if (!productDAO.deleteCategory(request.id(), replacementId, replacementName)) {
            sendJson(exchange, 404, Map.of("message", "Category no longer exists."));
            return;
        }
        sendJson(exchange, 200, Map.of("message", "Category deleted."));
    }

    private record AssignDeliveryman(int orderId, int deliverymanId, Integer previousDeliverymanId) {}

    private void handleOrders(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            boolean options = "/api/manager/order-options".equals(path);
            if (!options && !"/api/manager/orders".equals(path)) {
                sendJson(exchange, 404, Map.of("message", "Not found."));
                return;
            }

            String method = exchange.getRequestMethod();
            if (!"GET".equals(method) && (options || !"PATCH".equals(method))) {
                exchange.getResponseHeaders().set("Allow", options ? "GET" : "GET, PATCH");
                sendJson(exchange, 405, Map.of("message", "Method not allowed."));
                return;
            }

            String token = LoginSessions.readToken(
                    exchange.getRequestHeaders().get("Cookie"));
            var user = sessions.findUser(token);

            if (user.isEmpty()) {
                sendJson(exchange, 401, Map.of("message", "Please log in again."));
                return;
            }

            String role = user.get().getRole();
            if (!"MANAGER".equals(role) && !"ADMIN".equals(role)) {
                sendJson(exchange, 403, Map.of("message", "Manager access required."));
                return;
            }

            try {
                if (options) {
                    sendJson(exchange, 200, Map.of("customers", orderDAO.findOrderContacts(false),
                            "deliverymen", orderDAO.findOrderContacts(true)));
                    return;
                }
                if ("GET".equals(method)) {
                    sendJson(exchange, 200, orderDAO.findAll());
                    return;
                }

                byte[] body = exchange.getRequestBody().readNBytes(8193);
                if (body.length > 8192) {
                    sendJson(exchange, 413, Map.of("message", "Order request is too large."));
                    return;
                }
                String json = new String(body, StandardCharsets.UTF_8);
                assignDeliveryman(exchange, gson.fromJson(json, AssignDeliveryman.class));
            } catch (JsonParseException e) {
                sendJson(exchange, 400, Map.of("message", "Invalid order request."));
            } catch (IllegalArgumentException e) {
                sendJson(exchange, 400, Map.of("message", e.getMessage()));
            } catch (IllegalStateException e) {
                sendJson(exchange, 503, Map.of("message", e.getMessage()));
            }
        }
    }

    private void assignDeliveryman(HttpExchange exchange, AssignDeliveryman request) throws IOException {
        if (request == null || request.orderId() <= 0 || request.deliverymanId() <= 0) {
            throw new IllegalArgumentException("Choose an order and a deliveryman.");
        }
        if (!orderDAO.assignDeliveryman(request.orderId(), request.deliverymanId(), request.previousDeliverymanId())) {
            sendJson(exchange, 409, Map.of("message", "The order changed or the deliveryman is unavailable. Refresh and try again."));
            return;
        }
        sendJson(exchange, 200, Map.of("message", "Deliveryman assigned."));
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
