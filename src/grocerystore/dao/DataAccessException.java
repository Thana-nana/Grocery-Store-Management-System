package grocerystore.dao;

public final class DataAccessException extends IllegalStateException {
    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
