package co.kurapka.ai.advisor.itad.exception;

public class ItadException extends RuntimeException{
    public ItadException(String message) {
        super(message);
    }

    public ItadException(String message, Throwable cause) {
        super(message, cause);
    }
}
