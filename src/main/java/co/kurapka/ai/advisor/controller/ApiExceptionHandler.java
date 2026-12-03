package co.kurapka.ai.advisor.controller;

import co.kurapka.ai.advisor.steam.exception.SteamException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns failures of required upstream APIs into short JSON errors instead of a 500 with a stack trace.
 * ProtonDB (optional) and ITAD (treated as "not found") are handled in the service and never reach here.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(SteamException.class)
    public ProblemDetail steamUnavailable(SteamException e) {
        log.warn("Steam API failure: {}", e.getMessage(), e);
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, "Steam is unavailable, try again later");
        problem.setTitle("Upstream API unavailable");
        return problem;
    }
}
