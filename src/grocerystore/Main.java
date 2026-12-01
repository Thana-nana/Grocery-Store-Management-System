package grocerystore;

import grocerystore.dao.jdbc.DatabaseConnection;
import grocerystore.controller.ManagerController;
import grocerystore.dao.DaoFactory;

import grocerystore.controller.LoginController;
import grocerystore.controller.LoginSessions;
import grocerystore.controller.CustomerController;
import grocerystore.controller.DeliverymanController;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class Main {
    private static final Path WEB_ROOT = Path.of(System.getProperty("grocery.web.root", "web"));
    private static final Map<String, String> ROLE_PAGE_REDIRECTS = Map.of(
            "/customer/", "/customer.html",
            "/manager/", "/manager.html",
            "/deliveryman/", "/deliveryman.html"
    );
    private static final Map<String, String> WEB_ALIASES = Map.ofEntries(
            Map.entry("/", "index.html"),
            Map.entry("/index.html", "index.html"),
            Map.entry("/customer.html", "customer.html"),
            Map.entry("/manager.html", "manager.html"),
            Map.entry("/deliveryman.html", "deliveryman.html"),
            Map.entry("/css/style.css", "css/style.css"),
            Map.entry("/shared/style.css", "css/style.css"),
            Map.entry("/js/api.js", "js/api.js"),
            Map.entry("/shared/api.js", "js/api.js"),
            Map.entry("/js/common.js", "js/common.js"),
            Map.entry("/shared/common.js", "js/common.js"),
            Map.entry("/js/login.js", "js/login.js"),
            Map.entry("/auth/login.js", "js/login.js"),
            Map.entry("/js/customer.js", "js/customer.js"),
            Map.entry("/customer/customer.js", "js/customer.js"),
            Map.entry("/js/manager.js", "js/manager.js"),
            Map.entry("/manager/manager.js", "js/manager.js"),
            Map.entry("/js/deliveryman.js", "js/deliveryman.js"),
            Map.entry("/deliveryman/deliveryman.js", "js/deliveryman.js")
    );
    private static final Set<String> WEB_FILES = Set.copyOf(WEB_ALIASES.values());

    public static void main(String[] args) throws IOException {
        var database = DatabaseConnection.getInstance();
        Runtime.getRuntime().addShutdownHook(new Thread(database::close));
        var daoFactory = new DaoFactory(database.getDataSource());
        var userDAO = daoFactory.getUserDAO();
        var productDAO = daoFactory.getProductDAO();
        var orderDAO = daoFactory.getOrderDAO();
        var sessions = new LoginSessions(userDAO::isActive);
        boolean secureCookies = Boolean.parseBoolean(System.getenv("GROCERY_SECURE_COOKIES"));

        String host = System.getenv().getOrDefault("GROCERY_BIND_HOST", "127.0.0.1");
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        HttpServer server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.setExecutor(new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32), new ThreadPoolExecutor.CallerRunsPolicy()));
        server.createContext("/healthz", exchange -> checkHealth(exchange, database));
        server.createContext("/", Main::servePage);
        new LoginController(userDAO, sessions, secureCookies).registerRoutes(server);
        new CustomerController(sessions, orderDAO, productDAO).registerRoutes(server);
        new ManagerController(sessions, orderDAO, productDAO).registerRoutes(server);
        server.createContext("/api/deliveryman/orders", new DeliverymanController(sessions, orderDAO));
        server.start();
        System.out.println("Open http://" + host + ":" + server.getAddress().getPort());
    }

    private static void checkHealth(HttpExchange exchange, DatabaseConnection database) throws IOException {
        try (exchange) {
            if (!"/healthz".equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            try (var conn = database.getConnection()) {
                exchange.sendResponseHeaders(conn.isValid(3) ? 200 : 503, -1);
            } catch (SQLException e) {
                exchange.sendResponseHeaders(503, -1);
            }
        }
    }

    private static void servePage(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            String redirect = ROLE_PAGE_REDIRECTS.get(path);
            if (redirect != null) {
                exchange.getResponseHeaders().set("Location", redirect);
                exchange.sendResponseHeaders(302, -1);
                return;
            }
            String file = WEB_ALIASES.getOrDefault(path, path.substring(1));
            if (!WEB_FILES.contains(file) || !Files.isRegularFile(WEB_ROOT.resolve(file))) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }

            String contentType = file.endsWith(".css") ? "text/css"
                    : file.endsWith(".js") ? "text/javascript" : "text/html";
            byte[] body = Files.readAllBytes(WEB_ROOT.resolve(file));
            exchange.getResponseHeaders().set("Content-Type", contentType + "; charset=UTF-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

}
