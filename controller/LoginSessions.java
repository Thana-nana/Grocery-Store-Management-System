package grocerystore.controller;

import grocerystore.model.user.User;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class LoginSessions {
    private static final Duration SESSION_LIFETIME = Duration.ofHours(8);

    private record Session(User user, Instant expiresAt) {}

    private final ConcurrentHashMap<String, Session> sessions =
            new ConcurrentHashMap<>();

    private final java.util.function.IntPredicate activeAccount;

    public LoginSessions(java.util.function.IntPredicate activeAccount) {
        this.activeAccount = activeAccount;
    }

    public String create(User user) {
        Instant now = Instant.now();
        sessions.entrySet().removeIf(entry ->
                !entry.getValue().expiresAt().isAfter(now));

        String token = UUID.randomUUID().toString();
        sessions.put(token, new Session(user, now.plus(SESSION_LIFETIME)));
        return token;
    }

    public Optional<User> findUser(String token) {
        if (token == null) {
            return Optional.empty();
        }

        Session session = sessions.get(token);
        if (session == null || !session.expiresAt().isAfter(Instant.now())) {
            return Optional.empty();
        }

        if (!activeAccount.test(session.user().getId())) {
            sessions.remove(token, session);
            return Optional.empty();
        }
        return Optional.of(session.user());
    }

    public static String readToken(List<String> cookieHeaders) {
        if (cookieHeaders != null) {
            for (String header : cookieHeaders) {
                for (String cookie : header.split(";")) {
                    String value = cookie.strip();
                    if (value.startsWith("grocery_session=")) {
                        return value.substring("grocery_session=".length());
                    }
                }
            }
        }
        return null;
    }

    public void removeForUser(int userId) {
        sessions.values().removeIf(session -> session.user().getId() == userId);
    }

    public void remove(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }
}