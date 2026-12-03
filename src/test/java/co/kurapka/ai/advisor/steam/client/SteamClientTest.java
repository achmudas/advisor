package co.kurapka.ai.advisor.steam.client;

import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory;
import co.kurapka.ai.advisor.steam.dto.DeckTestResultDisplayType;
import co.kurapka.ai.advisor.steam.exception.SteamException;
import co.kurapka.ai.advisor.testsupport.Fixtures;
import co.kurapka.ai.advisor.testsupport.StubHttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SteamClientTest {

    private static final String SEARCH_PATH = "/api/storesearch";
    private static final String DECK_PATH = "/saleaction/ajaxgetdeckappcompatibilityreport";

    private StubHttpServer steam;
    private SteamClient client;

    @BeforeEach
    void setUp() {
        steam = StubHttpServer.start();
        client = new SteamClient(Fixtures.objectMapper(), steam.baseUrl());
    }

    @AfterEach
    void tearDown() {
        steam.close();
    }

    @Nested
    class GetGameId {

        @Test
        void sendsGetToStoreSearchWithTermAndCountry() {
            steam.respond(SEARCH_PATH, 200, Fixtures.steamSearch("dota_2"));

            client.getGameId("Dota 2");

            var request = steam.lastRequest();
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.path()).isEqualTo(SEARCH_PATH);
            assertThat(request.query()).isEqualTo("term=Dota 2&cc=LT");
            assertThat(request.rawQuery()).isEqualTo("term=Dota%202&cc=LT");
        }

        @Test
        void sendsNonAsciiTermIntact() {
            steam.respond(SEARCH_PATH, 200, Fixtures.steamSearch("fc27"));

            client.getGameId("EA SPORTS FC™ 27");

            assertThat(steam.lastRequest().query()).isEqualTo("term=EA SPORTS FC™ 27&cc=LT");
        }

        @Test
        @Disabled("Known bug: '&' in the term is not encoded, so Steam receives term='Mount ' plus a stray parameter")
        void sendsAmpersandInTermIntact() {
            steam.respond(SEARCH_PATH, 200, Fixtures.steamSearch("dota_2"));

            client.getGameId("Mount & Blade");

            assertThat(steam.lastRequest().rawQuery()).startsWith("term=Mount%20%26%20Blade&");
        }

        @Test
        void parsesRealSearchResponse() {
            steam.respond(SEARCH_PATH, 200, Fixtures.steamSearch("fc27"));

            var response = client.getGameId("fc27");

            assertThat(response).isPresent();
            assertThat(response.get().total()).isEqualTo(3);
            assertThat(response.get().items())
                    .extracting(item -> item.type(), item -> item.name(), item -> item.id())
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple("app", "EA SPORTS FC™ 27", 4080220L),
                            org.assertj.core.groups.Tuple.tuple("app", "EA SPORTS FC™ 27 Lite", 4407750L),
                            org.assertj.core.groups.Tuple.tuple("app", "EA SPORTS FC™ 27 - FC Points", 4314910L));

            var first = response.get().items().getFirst();
            assertThat(first.price().currency()).isEqualTo("USD");
            assertThat(first.price().initial()).isEqualTo(6999);
            assertThat(first.price().finalPrice()).isEqualTo(3499);
            assertThat(first.platforms().windows()).isTrue();
            assertThat(first.platforms().linux()).isFalse();
            assertThat(first.controllerSupport()).isEqualTo("full");
            assertThat(first.metascoreValue()).isNull();
        }

        @Test
        void parsesItemWithoutPriceAndWithMetascore() {
            steam.respond(SEARCH_PATH, 200, Fixtures.steamSearch("dota_2"));

            var dota = client.getGameId("Dota 2").orElseThrow().items().getFirst();

            assertThat(dota.name()).isEqualTo("Dota 2");
            assertThat(dota.id()).isEqualTo(570L);
            assertThat(dota.price()).isNull();
            assertThat(dota.metascoreValue()).isEqualTo(90);
            assertThat(dota.platforms().linux()).isTrue();
        }

        @Test
        void keepsNonAppItemsSoCallerCanFilterThem() {
            steam.respond(SEARCH_PATH, 200, Fixtures.steamSearch("resident-evil-2"));

            var items = client.getGameId("Resident Evil 2").orElseThrow().items();

            assertThat(items).extracting(item -> item.type()).contains("app", "sub");
        }

        @Test
        void parsesEmptySearchResult() {
            steam.respond(SEARCH_PATH, 200, "{\"total\":0,\"items\":[]}");

            var response = client.getGameId("nothing matches this");

            assertThat(response).isPresent();
            assertThat(response.get().items()).isEmpty();
        }

        @Test
        void returnsEmptyOn404() {
            steam.respond(SEARCH_PATH, 404, "");

            assertThat(client.getGameId("Dota 2")).isEmpty();
        }

        @Test
        void throwsSteamExceptionOnServerError() {
            steam.respond(SEARCH_PATH, 503, "Service Unavailable");

            assertThatThrownBy(() -> client.getGameId("Dota 2"))
                    .isInstanceOf(SteamException.class)
                    .hasMessageContaining("503");
        }

        @Test
        void throwsSteamExceptionWhenSteamIsUnreachable() {
            var offline = new SteamClient(Fixtures.objectMapper(), StubHttpServer.unreachableBaseUrl());

            assertThatThrownBy(() -> offline.getGameId("Dota 2"))
                    .isInstanceOf(SteamException.class)
                    .hasCauseInstanceOf(IOException.class);
        }

        @Test
        void failsOnMalformedBody() {
            steam.respond(SEARCH_PATH, 200, "<html>maintenance</html>");

            assertThatThrownBy(() -> client.getGameId("Dota 2"))
                    .isInstanceOf(SteamException.class)
                    .hasMessageContaining("Unexpected response");
        }
    }

    @Nested
    class GetDeckCompatibility {

        @Test
        void sendsGetWithAppId() {
            steam.respond(DECK_PATH, 200, Fixtures.steamDeck("dota_2"));

            client.getDeckCompatability(570);

            var request = steam.lastRequest();
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.path()).isEqualTo(DECK_PATH);
            assertThat(request.query()).isEqualTo("nAppID=570");
        }

        @Test
        void parsesRealDeckResponse() {
            steam.respond(DECK_PATH, 200, Fixtures.steamDeck("dota_2"));

            var response = client.getDeckCompatability(570).orElseThrow();

            assertThat(response.success()).isEqualTo(1);
            var results = response.results();
            assertThat(results.appId()).isEqualTo(570L);
            assertThat(results.deckCategory()).isEqualTo(DeckCompatibilityCategory.PLAYABLE);
            assertThat(results.steamOsCategory()).isEqualTo(DeckCompatibilityCategory.PLAYABLE);
            assertThat(results.frameCategory()).isEqualTo(DeckCompatibilityCategory.UNSUPPORTED);
            assertThat(results.deckItems()).hasSize(6);
            assertThat(results.deckItems().getFirst().displayType()).isEqualTo(DeckTestResultDisplayType.PLAYABLE);
            assertThat(results.deckItems().getFirst().locToken())
                    .isEqualTo("#SteamDeckVerified_TestResult_ControllerGlyphsDoNotMatchDeckDevice");
            assertThat(results.searchId()).isNull();
        }

        @Test
        void parsesVerifiedAndUnsupportedCategories() {
            steam.respond(DECK_PATH, 200, Fixtures.steamDeck("resident-evil-2"));
            assertThat(client.getDeckCompatability(883710).orElseThrow().results().deckCategory())
                    .isEqualTo(DeckCompatibilityCategory.VERIFIED);

            steam.respond(DECK_PATH, 200, Fixtures.steamDeck("fc27"));
            assertThat(client.getDeckCompatability(4080220).orElseThrow().results().deckCategory())
                    .isEqualTo(DeckCompatibilityCategory.UNSUPPORTED);
        }

        @Test
        void mapsUnknownCategoryCodeToUnknown() {
            steam.respond(DECK_PATH, 200, "{\"success\":1,\"results\":{\"appid\":1,\"resolved_category\":42}}");

            assertThat(client.getDeckCompatability(1).orElseThrow().results().deckCategory())
                    .isEqualTo(DeckCompatibilityCategory.UNKNOWN);
        }

        @Test
        void parsesResponseWithoutResults() {
            steam.respond(DECK_PATH, 200, "{\"success\":2}");

            var response = client.getDeckCompatability(1).orElseThrow();

            assertThat(response.success()).isEqualTo(2);
            assertThat(response.results()).isNull();
        }

        @Test
        void returnsEmptyOn404() {
            steam.respond(DECK_PATH, 404, "");

            assertThat(client.getDeckCompatability(570)).isEmpty();
        }

        @Test
        void throwsSteamExceptionOnServerError() {
            steam.respond(DECK_PATH, 429, "Too Many Requests");

            assertThatThrownBy(() -> client.getDeckCompatability(570))
                    .isInstanceOf(SteamException.class)
                    .hasMessageContaining("429");
        }

        @Test
        void throwsSteamExceptionOnMalformedBody() {
            // e.g. an app with no report answering "results": [] instead of an object
            steam.respond(DECK_PATH, 200, "{\"success\":1,\"results\":[]}");

            assertThatThrownBy(() -> client.getDeckCompatability(570))
                    .isInstanceOf(SteamException.class)
                    .hasMessageContaining("Unexpected response");
        }

        @Test
        void throwsSteamExceptionWhenSteamIsUnreachable() {
            var offline = new SteamClient(Fixtures.objectMapper(), StubHttpServer.unreachableBaseUrl());

            assertThatThrownBy(() -> offline.getDeckCompatability(570))
                    .isInstanceOf(SteamException.class)
                    .hasCauseInstanceOf(IOException.class);
        }
    }
}
