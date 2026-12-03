package co.kurapka.ai.advisor.protondb.client;

import co.kurapka.ai.advisor.protondb.dto.ProtonDbSummary;
import co.kurapka.ai.advisor.protondb.exception.ProtonDbException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

@Component
public class ProtonDbClient {

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper objectMapper;
    private final String protonDbUrl;

    public ProtonDbClient(ObjectMapper objectMapper,
                          @Value("${protondb.base-url:https://www.protondb.com}") String protonDbUrl) {
        this.objectMapper = objectMapper;
        this.protonDbUrl = protonDbUrl;
    }

    @Cacheable("protonDBCache")
    public Optional<ProtonDbSummary> getProtonDbSummary(long gameId) {
        var response = request(UriComponentsBuilder
                .fromUriString(protonDbUrl)
                .path("/api/v1/reports/summaries/{gameId}.json")
                .buildAndExpand(gameId)
                .toUri());

        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw new ProtonDbException("ProtonDB returned " + response.statusCode() + ": " + response.body());
        }
        return Optional.of(parse(response.body(), ProtonDbSummary.class));
    }

    private <T> T parse(String body, Class<T> type) {
        try {
            return objectMapper.readValue(body, type);
        } catch (JacksonException e) {
            throw new ProtonDbException("Unexpected response from ProtonDB API", e);
        }
    }

    private HttpResponse<String> request(URI uri) {
        try {
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json")
                    .GET()
                    .build();

            return httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProtonDbException("Interrupted while calling ProtonDB API", e);
        } catch (IOException e) {
            throw new ProtonDbException("Error calling ProtonDB API", e);
        }
    }
}
