package co.kurapka.ai.advisor.itad.client;

import co.kurapka.ai.advisor.itad.dto.ItadGamePrices;
import co.kurapka.ai.advisor.itad.dto.ItadLookupResponse;
import co.kurapka.ai.advisor.itad.exception.ItadException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class ItadClient {

    private static final int STEAM_SHOP_ID = 61;
    private static final TypeReference<List<ItadGamePrices>> GAME_PRICES_LIST = new TypeReference<>() {};

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper objectMapper;
    private final String itadUrl;
    private final String itadApiKey;

    public ItadClient(ObjectMapper objectMapper,
                      @Value("${itad.api.key}") String itadApiKey,
                      @Value("${itad.base-url:https://api.isthereanydeal.com}") String itadUrl) {
        this.objectMapper = objectMapper;
        this.itadApiKey = itadApiKey;
        this.itadUrl = itadUrl;
    }

    @Cacheable("itadCache")
    public Optional<ItadLookupResponse> lookupItadId(long gameId) {
        var response = post(UriComponentsBuilder
                        .fromUriString(itadUrl)
                        .path("/lookup/id/shop/{shopId}/v1")
                        .uriVariables(Map.of("shopId", STEAM_SHOP_ID))
                        .build()
                        .toUri(),
                List.of("app/" + gameId));

        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw new ItadException("Itad returned " + response.statusCode() + ": " + response.body());
        }
        return Optional.of(parse(response.body(), ItadLookupResponse.class));
    }

    @Cacheable("itadCache")
    public List<ItadGamePrices> lookupPrice(String itadId) {
        if (itadId == null || itadId.isEmpty()) {
            return List.of();
        }

        var response = post(UriComponentsBuilder
                        .fromUriString(itadUrl)
                        .path("/games/prices/v3")
                        .queryParam("country", "LT") //#TODO take it from client
                        .build()
                        .toUri(),
                List.of(itadId));

        if (response.statusCode() == 404) {
            return List.of();
        }
        if (response.statusCode() != 200) {
            throw new ItadException("Itad returned " + response.statusCode() + ": " + response.body());
        }
        return parse(response.body(), GAME_PRICES_LIST);
    }

    private <T> T parse(String body, Class<T> type) {
        try {
            return objectMapper.readValue(body, type);
        } catch (JacksonException e) {
            throw new ItadException("Unexpected response from Itad API", e);
        }
    }

    private <T> T parse(String body, TypeReference<T> type) {
        try {
            return objectMapper.readValue(body, type);
        } catch (JacksonException e) {
            throw new ItadException("Unexpected response from Itad API", e);
        }
    }

    /**
     * POSTs {@code body} as JSON. ITAD's endpoints take a JSON array of ids, which Jackson serializes and escapes.
     */
    private HttpResponse<String> post(URI uri, Object body) {
        try {
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(uri)
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json")
                    .header("ITAD-API-Key", itadApiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();

            return httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ItadException("Interrupted while calling Itad API", e);
        } catch (IOException e) {
            throw new ItadException("Error calling Itad API", e);
        }
    }
}
