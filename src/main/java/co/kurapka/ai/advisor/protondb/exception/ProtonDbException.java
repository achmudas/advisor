package co.kurapka.ai.advisor.protondb.exception;

public class ProtonDbException extends RuntimeException {
    public ProtonDbException(String message) {
        super(message);
    }

    public ProtonDbException(String message, Throwable cause) {
        super(message, cause);
    }
}
