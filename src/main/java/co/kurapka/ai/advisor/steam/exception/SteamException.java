package co.kurapka.ai.advisor.steam.exception;

public class SteamException extends RuntimeException{
    public SteamException(String message) {
        super(message);
    }

    public SteamException(String message, Throwable cause) {
        super(message, cause);
    }
}
