package co.kurapka.ai.advisor.steam.client;

import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityResponse;
import co.kurapka.ai.advisor.steam.dto.SteamSearchResponse;
import co.kurapka.ai.advisor.steam.exception.SteamException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

@Component
public class SteamClient {

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper objectMapper;
    private final String steamUrl;

    public SteamClient(ObjectMapper objectMapper,
                       @Value("${steam.base-url:https://store.steampowered.com}") String steamUrl) {
        this.objectMapper = objectMapper;
        this.steamUrl = steamUrl;
    }

    public Optional<SteamSearchResponse> getGameId(String gameName) {
        var response = request(UriComponentsBuilder
                .fromUriString(steamUrl)
                .path("/api/storesearch")
                .queryParam("term", gameName)
                .queryParam("cc", "LT") //#TODO take it from request
                .build()
                .toUri());

        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw new SteamException("Steam returned " + response.statusCode() + ": " + response.body());
        }
        return Optional.of(objectMapper.readValue(response.body(), SteamSearchResponse.class));
    }

    public Optional<DeckCompatibilityResponse> getDeckCompatability(long gameId) {
        var response = request(UriComponentsBuilder
                .fromUriString(steamUrl)
                .path("/saleaction/ajaxgetdeckappcompatibilityreport")
                .queryParam("nAppID", gameId)
                .encode()
                .build()
                .toUri());

        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw new SteamException("Steam returned " + response.statusCode() + ": " + response.body());
        }
        return Optional.of(objectMapper.readValue(response.body(), DeckCompatibilityResponse.class));
    }

    public HttpResponse<String> request(URI uri) {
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
            throw new SteamException("Interrupted while calling Steam API", e);
        } catch (IOException e) {
            throw new SteamException("Error calling Steam API", e);
        }
    }
}
