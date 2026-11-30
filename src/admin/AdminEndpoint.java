package admin;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import grocerystore.controller.LoginSessions;

public class AdminEndpoint implements HttpHandler {
    private final Gson gson = new Gson();
    private final LoginSessions sessions;
    private final JdbcAdminDAO adminDAO;

    public AdminEndpoint(LoginSessions sessions, JdbcAdminDAO adminDAO) {
        this.sessions = sessions;
        this.adminDAO = adminDAO;
    }

    private record StaffRequest(
            String name, String username, String phone, String staffId, String password, String role
    ) {}

    private record AccountStatusRequest(int id, Boolean active) {}

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            boolean staff = "/api/admin/staff".equals(path);
            if (!staff && !"/api/admin/users".equals(path)) {
                send(exchange, 404, "Not found.");
                return;
            }
            String method = exchange.getRequestMethod();
            if (staff ? !"POST".equals(method) : !("GET".equals(method) || "PATCH".equals(method) || "DELETE".equals(method))) {
                exchange.getResponseHeaders().set("Allow", staff ? "POST" : "GET, PATCH, DELETE");
                send(exchange, 405, "Method not allowed.");
                return;
            }

            String token = LoginSessions.readToken(exchange.getRequestHeaders().get("Cookie"));
            var user = sessions.findUser(token);
            if (user.isEmpty()) {
                send(exchange, 401, "Please log in again.");
                return;
            }
            if (!"ADMIN".equals(user.get().getRole())) {
                send(exchange, 403, "Only an Admin can manage accounts.");
                return;
            }

            if ("GET".equals(method)) {
                try {
                    sendJson(exchange, 200, adminDAO.findAccounts());
                } catch (IllegalStateException e) {
                    send(exchange, 503, e.getMessage());
                }
                return;
            }

            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType == null || !"application/json".equalsIgnoreCase(contentType.split(";", 2)[0].strip())) {
                send(exchange, 415, "Send the account details as JSON.");
                return;
            }

            byte[] body = exchange.getRequestBody().readNBytes(8193);
            if (body.length > 8192) {
                send(exchange, 413, "Request is too large.");
                return;
            }

            try {
                String json = new String(body, StandardCharsets.UTF_8);
                if ("DELETE".equals(method)) {
                    var request = gson.fromJson(json, AccountStatusRequest.class);
                    if (request == null || request.id() <= 0) {
                        send(exchange, 400, "Choose a valid account.");
                        return;
                    }
                    boolean deleted;
                    synchronized (sessions) {
                        if (sessions.findUser(token).isEmpty()) {
                            send(exchange, 401, "Please log in again.");
                            return;
                        }
                        deleted = adminDAO.deleteAccount(request.id());
                        if (deleted) sessions.removeForUser(request.id());
                    }
                    send(exchange, deleted ? 200 : 404, deleted ? "Account deleted." : "Account not found.");
                    return;
                }
                if (!staff) {
                    updateAccountStatus(exchange, gson.fromJson(json, AccountStatusRequest.class));
                    return;
                }
                StaffRequest request = gson.fromJson(json, StaffRequest.class);
                if (request == null) {
                    send(exchange, 400, "Enter the account details.");
                    return;
                }
                var account = new JdbcAdminDAO.StaffAccount(
                        request.name(), request.username(), request.phone(), request.staffId(), request.password());
                if (adminDAO.createStaff(account, request.role())) {
                    send(exchange, 201, "Staff account created.");
                } else {
                    send(exchange, 409, "That username, phone number or staff ID already exists.");
                }
            } catch (JsonParseException exception) {
                send(exchange, 400, "Invalid account details.");
            } catch (IllegalArgumentException exception) {
                send(exchange, 400, exception.getMessage());
            } catch (IllegalStateException exception) {
                send(exchange, 503, exception.getMessage());
            }
        }
    }

    private void updateAccountStatus(HttpExchange exchange, AccountStatusRequest request) throws IOException {
        if (request == null || request.id() <= 0 || request.active() == null) {
            send(exchange, 400, "Enter a valid account and status.");
            return;
        }
        boolean changed;
        synchronized (sessions) {
            changed = adminDAO.setAccountActive(request.id(), request.active());
            if (changed && !request.active()) sessions.removeForUser(request.id());
        }
        if (changed) {
            send(exchange, 200, "Account status updated.");
        } else {
            send(exchange, 409, "The account cannot be changed. Check its role or any deliveries in progress.");
        }
    }

    private void send(HttpExchange exchange, int status, String message) throws IOException {
        sendJson(exchange, status, Map.of("message", message));
    }

    private void sendJson(HttpExchange exchange, int status, Object data) throws IOException {
        byte[] body = gson.toJson(data).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }
}
