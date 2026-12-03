package co.kurapka.ai.advisor.itad.client;

import co.kurapka.ai.advisor.itad.dto.ItadDealFlag;
import co.kurapka.ai.advisor.itad.dto.ItadShop;
import co.kurapka.ai.advisor.itad.exception.ItadException;
import co.kurapka.ai.advisor.testsupport.Fixtures;
import co.kurapka.ai.advisor.testsupport.StubHttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ItadClientTest {

    private static final String API_KEY = "test-api-key";
    private static final String LOOKUP_PATH = "/lookup/id/shop/61/v1";
    private static final String PRICES_PATH = "/games/prices/v3";
    private static final String FC27_ITAD_ID = "019f8fc2-975c-734e-92e6-7d99a6c5996a";

    private StubHttpServer itad;
    private ItadClient client;

    @BeforeEach
    void setUp() {
        itad = StubHttpServer.start();
        client = new ItadClient(Fixtures.objectMapper(), API_KEY, itad.baseUrl());
    }

    @AfterEach
    void tearDown() {
        itad.close();
    }

    @Nested
    class LookupItadId {

        @Test
        void postsSteamAppIdToSteamShopLookupWithApiKey() {
            itad.respond(LOOKUP_PATH, 200, "{\"app/570\":\"018d937f-19a5-7057-bb6d-314d586e6dbc\"}");

            client.lookupItadId(570);

            var request = itad.lastRequest();
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.path()).isEqualTo(LOOKUP_PATH);
            assertThat(request.body()).isEqualTo("[\"app/570\"]");
            assertThat(request.header("ITAD-API-Key")).isEqualTo(API_KEY);
        }

        @Test
        void parsesIdMap() {
            itad.respond(LOOKUP_PATH, 200, "{\"app/570\":\"018d937f-19a5-7057-bb6d-314d586e6dbc\"}");

            var response = client.lookupItadId(570).orElseThrow();

            assertThat(response.ids()).containsEntry("app/570", "018d937f-19a5-7057-bb6d-314d586e6dbc");
            assertThat(response.itadIdForSteamApp(570)).contains("018d937f-19a5-7057-bb6d-314d586e6dbc");
            assertThat(response.itadIdForSteamApp(1)).isEmpty();
        }

        @Test
        void parsesUnknownAppAsNullId() {
            // ITAD answers 200 with a null value when it doesn't know the Steam app.
            itad.respond(LOOKUP_PATH, 200, "{\"app/1\":null}");

            var response = client.lookupItadId(1).orElseThrow();

            assertThat(response.itadIdForSteamApp(1)).isEmpty();
        }

        @Test
        void returnsEmptyOn404() {
            itad.respond(LOOKUP_PATH, 404, "");

            assertThat(client.lookupItadId(570)).isEmpty();
        }

        @Test
        void throwsItadExceptionOnUnauthorized() {
            itad.respond(LOOKUP_PATH, 401, "{\"error\":\"invalid key\"}");

            assertThatThrownBy(() -> client.lookupItadId(570))
                    .isInstanceOf(ItadException.class)
                    .hasMessageContaining("401");
        }

        @Test
        void throwsItadExceptionOnMalformedBody() {
            itad.respond(LOOKUP_PATH, 200, "<html>maintenance</html>");

            assertThatThrownBy(() -> client.lookupItadId(570))
                    .isInstanceOf(ItadException.class)
                    .hasMessageContaining("Unexpected response");
        }

        @Test
        void throwsItadExceptionWhenUnreachable() {
            var offline = new ItadClient(Fixtures.objectMapper(), API_KEY, StubHttpServer.unreachableBaseUrl());

            assertThatThrownBy(() -> offline.lookupItadId(570))
                    .isInstanceOf(ItadException.class)
                    .hasCauseInstanceOf(IOException.class);
        }
    }

    @Nested
    class LookupPrice {

        @Test
        void postsItadIdToPricesWithCountryAndApiKey() {
            itad.respond(PRICES_PATH, 200, Fixtures.itadPrices("fc27"));

            client.lookupPrice(FC27_ITAD_ID);

            var request = itad.lastRequest();
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.path()).isEqualTo(PRICES_PATH);
            assertThat(request.query()).isEqualTo("country=LT");
            assertThat(request.body()).isEqualTo("[\"" + FC27_ITAD_ID + "\"]");
            assertThat(request.header("ITAD-API-Key")).isEqualTo(API_KEY);
        }

        @Test
        void parsesRealPricesWithSeveralShops() {
            itad.respond(PRICES_PATH, 200, Fixtures.itadPrices("fc27"));

            var prices = client.lookupPrice(FC27_ITAD_ID);

            assertThat(prices).hasSize(1);
            var game = prices.getFirst();
            assertThat(game.id()).isEqualTo(FC27_ITAD_ID);
            assertThat(game.historyLow().all().amount()).isEqualByComparingTo("34.99");
            assertThat(game.historyLow().all().amountInt()).isEqualTo(3499);
            assertThat(game.historyLow().all().currency()).isEqualTo("EUR");
            assertThat(game.historyLow().y1()).isNotNull();

            assertThat(game.deals()).extracting(deal -> deal.shop())
                    .containsExactly(new ItadShop(61, "Steam"), new ItadShop(52, "EA Store"),
                            new ItadShop(16, "Epic Game Store"));

            var steamDeal = game.deals().getFirst();
            assertThat(steamDeal.price().amount()).isEqualByComparingTo("34.99");
            assertThat(steamDeal.regular().amount()).isEqualByComparingTo("69.99");
            assertThat(steamDeal.cut()).isEqualTo(50);
            assertThat(steamDeal.flag()).isEqualTo(ItadDealFlag.NEW_HISTORICAL_LOW);
            assertThat(steamDeal.drm()).isEmpty();
            assertThat(steamDeal.timestamp()).isEqualTo(OffsetDateTime.parse("2026-11-19T19:20:52+01:00"));

            assertThat(game.deals().get(1).drm()).extracting(drm -> drm.name()).containsExactly("EA App");
            assertThat(game.deals().get(2).flag()).isEqualTo(ItadDealFlag.STORE_LOW);
        }

        @Test
        void parsesFreeGameWithPartialHistoryLow() {
            itad.respond(PRICES_PATH, 200, Fixtures.itadPrices("dota_2"));

            var game = client.lookupPrice("018d937f-19a5-7057-bb6d-314d586e6dbc").getFirst();

            assertThat(game.historyLow().all().amount()).isEqualByComparingTo("6.99");
            assertThat(game.historyLow().y1()).isNull();
            assertThat(game.historyLow().m3()).isNull();
            assertThat(game.deals().getFirst().price().amount()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(game.deals().getFirst().flag()).isEqualTo(ItadDealFlag.HISTORICAL_LOW);
        }

        @Test
        void mapsUnknownDealFlagToUnknown() {
            itad.respond(PRICES_PATH, 200, """
                    [{"id":"x","historyLow":null,"deals":[{"shop":{"id":1,"name":"Shop"},"cut":0,"flag":"Z"}]}]""");

            var deal = client.lookupPrice("x").getFirst().deals().getFirst();

            assertThat(deal.flag()).isEqualTo(ItadDealFlag.UNKNOWN);
        }

        @ParameterizedTest
        @NullAndEmptySource
        void returnsEmptyWithoutCallingItadForMissingId(String itadId) {
            assertThat(client.lookupPrice(itadId)).isEmpty();
            assertThat(itad.requests()).isEmpty();
        }

        @Test
        void returnsEmptyOn404() {
            itad.respond(PRICES_PATH, 404, "");

            assertThat(client.lookupPrice(FC27_ITAD_ID)).isEmpty();
        }

        @Test
        void throwsItadExceptionOnServerError() {
            itad.respond(PRICES_PATH, 500, "boom");

            assertThatThrownBy(() -> client.lookupPrice(FC27_ITAD_ID))
                    .isInstanceOf(ItadException.class)
                    .hasMessageContaining("500");
        }

        @Test
        void throwsItadExceptionOnMalformedBody() {
            itad.respond(PRICES_PATH, 200, "{\"not\":\"a list\"}");

            assertThatThrownBy(() -> client.lookupPrice(FC27_ITAD_ID))
                    .isInstanceOf(ItadException.class)
                    .hasMessageContaining("Unexpected response");
        }

        @Test
        void throwsItadExceptionWhenUnreachable() {
            var offline = new ItadClient(Fixtures.objectMapper(), API_KEY, StubHttpServer.unreachableBaseUrl());

            assertThatThrownBy(() -> offline.lookupPrice(FC27_ITAD_ID))
                    .isInstanceOf(ItadException.class)
                    .hasCauseInstanceOf(IOException.class);
        }
    }
}
