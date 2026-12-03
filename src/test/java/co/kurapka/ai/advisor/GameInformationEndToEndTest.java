package co.kurapka.ai.advisor;

import co.kurapka.ai.advisor.testsupport.Fixtures;
import co.kurapka.ai.advisor.testsupport.StubHttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the whole app with every external API (Steam, ProtonDB, ITAD) served by one local stub,
 * so it exercises Spring wiring, the Boot-configured ObjectMapper, the controller and the JSON output together.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GameInformationEndToEndTest {

    private static final String DOTA_ITAD_ID = "018d937f-19a5-7057-bb6d-314d586e6dbc";
    private static final StubHttpServer apis = StubHttpServer.start();

    @DynamicPropertySource
    static void externalApis(DynamicPropertyRegistry registry) {
        registry.add("steam.base-url", apis::baseUrl);
        registry.add("protondb.base-url", apis::baseUrl);
        registry.add("itad.base-url", apis::baseUrl);
        registry.add("itad.api.key", () -> "test-api-key");
    }

    @AfterAll
    static void stopApis() {
        apis.close();
    }

    @Autowired
    private Environment environment;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CacheManager cacheManager;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void stubDota2() {
        // Each test sets up its own API responses, so nothing cached by a previous test may leak in.
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
        apis.respond("/api/storesearch", 200, Fixtures.steamSearch("dota_2"))
                .respond("/saleaction/ajaxgetdeckappcompatibilityreport", 200, Fixtures.steamDeck("dota_2"))
                .respond("/api/v1/reports/summaries/570.json", 200, Fixtures.protonDb("dota_2"))
                .respond("/lookup/id/shop/61/v1", 200, "{\"app/570\":\"" + DOTA_ITAD_ID + "\"}")
                .respond("/games/prices/v3", 200, Fixtures.itadPrices("dota_2"));
    }

    @Test
    void returnsCombinedGameInformation() throws Exception {
        var response = get("/games/Dota%202");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("gameId").asLong()).isEqualTo(570L);
        assertThat(body.get("deckCompatibilityCategory").asInt()).isEqualTo(2); // PLAYABLE, serialized as its code
        assertThat(body.get("protonDbTier").asString()).isEqualTo("gold");
        assertThat(body.get("trendingTier").asString()).isEqualTo("gold");
        assertThat(body.get("protonDbConfidence").asString()).isEqualTo("strong");
        assertThat(body.at("/historicalLowPrice/all/amount").decimalValue()).isEqualByComparingTo("6.99");
        assertThat(body.at("/currentPricePerShop/currentPricePerShop").size()).isEqualTo(1);

        assertThat(apis.requests()).extracting(StubHttpServer.RecordedRequest::path).contains(
                "/api/storesearch", "/saleaction/ajaxgetdeckappcompatibilityreport",
                "/api/v1/reports/summaries/570.json", "/lookup/id/shop/61/v1", "/games/prices/v3");
    }

    @Test
    void servesRepeatedRequestsFromCache() throws Exception {
        assertThat(get("/games/Dota%202").statusCode()).isEqualTo(200);
        var callsAfterFirstRequest = apis.requests().size();

        assertThat(get("/games/Dota%202").statusCode()).isEqualTo(200);

        assertThat(apis.requests()).hasSize(callsAfterFirstRequest);
        assertThat(cacheManager.getCacheNames()).containsExactlyInAnyOrder("steamCache", "protonDBCache", "itadCache");
        assertThat(cacheManager.getClass().getSimpleName()).isEqualTo("CaffeineCacheManager");
    }

    @Test
    void returns404WhenSteamFindsNothing() throws Exception {
        apis.respond("/api/storesearch", 200, "{\"total\":0,\"items\":[]}");

        assertThat(get("/games/no-such-game").statusCode()).isEqualTo(404);
    }

    @Test
    void stillAnswersWhenProtonDbHasNoReports() throws Exception {
        apis.respond("/api/v1/reports/summaries/570.json", 404, "");

        var response = get("/games/Dota%202");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("deckCompatibilityCategory").asInt()).isEqualTo(2);
        assertThat(body.get("protonDbTier").isNull()).isTrue();
    }

    // --- one source failing: the designed behaviour, never a stack trace ------------------------------------------

    @Test
    void returnsPartialInfoWhenProtonDbIsDown() throws Exception {
        apis.respond("/api/v1/reports/summaries/570.json", 503, "<html>Service Unavailable</html>");

        var response = get("/games/Dota%202");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("deckCompatibilityCategory").asInt()).isEqualTo(2);
        assertThat(body.at("/historicalLowPrice/all/amount").decimalValue()).isEqualByComparingTo("6.99");
        assertThat(body.get("protonDbTier").isNull()).isTrue();
    }

    @Test
    void returnsPartialInfoWhenProtonDbSendsGarbage() throws Exception {
        apis.respond("/api/v1/reports/summaries/570.json", 200, "<html>cloudflare challenge</html>");

        var response = get("/games/Dota%202");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(response.body()).get("protonDbTier").isNull()).isTrue();
    }

    @Test
    void returns404WhenItadLookupIsDown() throws Exception {
        apis.respond("/lookup/id/shop/61/v1", 500, "boom");

        assertNotFoundWithoutStackTrace(get("/games/Dota%202"));
    }

    @Test
    void returns404WhenItadPricesAreDown() throws Exception {
        apis.respond("/games/prices/v3", 503, "<html>Service Unavailable</html>");

        assertNotFoundWithoutStackTrace(get("/games/Dota%202"));
    }

    @Test
    void returns404WhenItadDoesNotKnowTheGame() throws Exception {
        apis.respond("/lookup/id/shop/61/v1", 200, "{\"app/570\":null}");

        assertNotFoundWithoutStackTrace(get("/games/Dota%202"));
    }

    @Test
    void returns502WhenSteamSearchIsDown() throws Exception {
        apis.respond("/api/storesearch", 503, "<html>Steam maintenance</html>");

        assertBadGatewayWithoutStackTrace(get("/games/Dota%202"));
    }

    @Test
    void returns502WhenSteamDeckReportIsDown() throws Exception {
        apis.respond("/saleaction/ajaxgetdeckappcompatibilityreport", 500, "<html>Steam error</html>");

        assertBadGatewayWithoutStackTrace(get("/games/Dota%202"));
    }

    @Test
    void returns404WhenSteamHasNoDeckReport() throws Exception {
        apis.respond("/saleaction/ajaxgetdeckappcompatibilityreport", 200, "{\"success\":2}");

        assertNotFoundWithoutStackTrace(get("/games/Dota%202"));
    }

    private void assertNotFoundWithoutStackTrace(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).doesNotContain("Exception", "at co.kurapka");
    }

    private void assertBadGatewayWithoutStackTrace(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(502);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("status").asInt()).isEqualTo(502);
        assertThat(body.get("detail").asString()).isEqualTo("Steam is unavailable, try again later");
        assertThat(response.body()).doesNotContain("Exception", "at co.kurapka", "<html>");
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        var port = environment.getRequiredProperty("local.server.port");
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
