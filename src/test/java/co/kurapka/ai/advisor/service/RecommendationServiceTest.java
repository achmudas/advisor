package co.kurapka.ai.advisor.service;

import co.kurapka.ai.advisor.dto.Action;
import co.kurapka.ai.advisor.dto.Confidence;
import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.dto.PricesPerShop;
import co.kurapka.ai.advisor.dto.Recommendation;
import co.kurapka.ai.advisor.itad.dto.ItadDeal;
import co.kurapka.ai.advisor.itad.dto.ItadHistoryLow;
import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.itad.dto.ItadShop;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbTier;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence.GOOD;
import static co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence.LOW;
import static co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence.MODERATE;
import static co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence.STRONG;
import static co.kurapka.ai.advisor.protondb.dto.ProtonDbTier.BORKED;
import static co.kurapka.ai.advisor.protondb.dto.ProtonDbTier.GOLD;
import static co.kurapka.ai.advisor.protondb.dto.ProtonDbTier.PLATINUM;
import static co.kurapka.ai.advisor.protondb.dto.ProtonDbTier.SILVER;
import static co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory.PLAYABLE;
import static co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory.UNSUPPORTED;
import static co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory.VERIFIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecommendationServiceTest {

    private static final String GAME = "Hades";
    private static final ItadShop STEAM = new ItadShop(61, "Steam");
    private static final ItadShop GOG = new ItadShop(35, "GOG");
    private static final ItadShop EPIC = new ItadShop(16, "Epic Game Store");
    private static final ItadShop FANATICAL = new ItadShop(6, "Fanatical");
    private static final String HISTORICAL_LOW = "5.00";

    // Reason texts produced by the service
    private static final String RELIABLE = "Confidence in ProtonDB is reliable.";
    private static final String MODERATE_ONLY = "Confidence in ProtonDB only moderate.";
    private static final String MISMATCH = "Steam deck rating and Proton DB mismatch";
    private static final String BARELY_RUNS = "Game will barely run on Steam Deck";
    private static final String NOT_LOWEST = "Not the historical low price but it's more than 75% discount.";
    private static final String NO_DISCOUNT = "No discount or less than 75%.";
    private static final String NO_PRICE = "No price per selected stores.";

    @Mock
    private GameInfoService gameInfoService;

    private RecommendationService service;

    @BeforeEach
    void setUp() {
        service = new RecommendationService(gameInfoService);
    }

    @Test
    void returnsEmptyWhenGameIsUnknown() {
        when(gameInfoService.getGameInfo(GAME)).thenReturn(Optional.empty());

        assertThat(service.getGameRecommendation(GAME)).isEmpty();
    }

    @Test
    void buysWhenEverythingIsPerfect() {
        // rating 0.7 + 0.3 = 1.0, pricing (Steam below historical low, cut >= 80) = 1.0
        givenGame(STRONG, PLATINUM, VERIFIED, deal(STEAM, "4.00", 80));

        var recommendation = recommend();

        assertThat(recommendation.gameName()).isEqualTo(GAME);
        assertThat(recommendation.action()).isEqualTo(Action.BUY);
        assertThat(recommendation.store()).isEqualTo("Steam");
        assertThat(recommendation.price()).isEqualByComparingTo("4.00");
        assertThat(recommendation.confidence()).isEqualTo(Confidence.HIGH);
        assertThat(recommendation.reasons()).containsExactly(RELIABLE, "Best price on Steam");
    }

    @Test
    void waitsWhenGameRunsWellButPriceIsNotGood() {
        // rating 1.0, pricing 0 (cut below 75%)
        givenGame(STRONG, PLATINUM, VERIFIED, deal(STEAM, "20.00", 50));

        var recommendation = recommend();

        assertThat(recommendation.action()).isEqualTo(Action.WAIT);
        assertThat(recommendation.reasons()).containsExactly(RELIABLE, "Best price on Steam", NO_DISCOUNT);
    }

    @Test
    void skipsWhenTotalScoreIsBelowOne() {
        // rating 0.5 + 0.2 = 0.7, pricing 0
        givenGame(STRONG, GOLD, PLAYABLE, deal(STEAM, "20.00", 10));

        assertThat(recommend().action()).isEqualTo(Action.SKIP);
    }

    // --- Steam Deck / ProtonDB rating --------------------------------------------------------------------------------

    @Nested
    class DeckRating {

        @Test
        void skipsImmediatelyWhenGameBarelyRunsOnDeck() {
            // rating 0 + 0 = 0 -> short-circuit, pricing is not evaluated
            givenGame(STRONG, BORKED, UNSUPPORTED, deal(STEAM, "1.00", 90));

            var recommendation = recommend();

            assertThat(recommendation.action()).isEqualTo(Action.SKIP);
            assertThat(recommendation.confidence()).isEqualTo(Confidence.HIGH);
            assertThat(recommendation.store()).isNull();
            assertThat(recommendation.price()).isNull();
            assertThat(recommendation.reasons()).containsExactly(RELIABLE, BARELY_RUNS);
        }

        @Test
        void verifiedDeckAloneIsNotEnough() {
            // ProtonDB confidence too low to count, VERIFIED gives 0.3 which is still <= 0.3
            givenGame(LOW, PLATINUM, VERIFIED, deal(STEAM, "1.00", 90));

            var recommendation = recommend();

            assertThat(recommendation.action()).isEqualTo(Action.SKIP);
            assertThat(recommendation.reasons()).containsExactly(BARELY_RUNS);
        }

        @Test
        void missingProtonDbDataIsTreatedAsNoProtonDbScore() {
            // GameInfoService passes nulls when ProtonDB is unavailable
            givenGame(null, null, VERIFIED, deal(STEAM, "1.00", 90));

            assertThat(recommend().action()).isEqualTo(Action.SKIP);
        }

        @Test
        void goodConfidenceCountsTheSameAsStrong() {
            givenGame(GOOD, PLATINUM, VERIFIED, deal(STEAM, "4.00", 80));

            var recommendation = recommend();

            assertThat(recommendation.action()).isEqualTo(Action.BUY);
            assertThat(recommendation.reasons()).contains(RELIABLE);
        }

        @Test
        void moderateConfidenceLowersTheScore() {
            // rating 0.5 + 0.3 = 0.8, pricing 0.6 -> 1.4 is only WAIT (STRONG would give 1.6 -> BUY)
            givenGame(MODERATE, PLATINUM, VERIFIED, deal(STEAM, "6.00", 75));

            var recommendation = recommend();

            assertThat(recommendation.action()).isEqualTo(Action.WAIT);
            assertThat(recommendation.reasons()).containsExactly(MODERATE_ONLY, "Best price on Steam", NOT_LOWEST);
        }

        @ParameterizedTest(name = "{0} + {1} + {2} -> {3}")
        @CsvSource({
                // confidence, trending tier, deck, expected action (pricing fixed at 1.0)
                "STRONG,   PLATINUM, VERIFIED,    BUY",   // 0.7 + 0.3
                "STRONG,   PLATINUM, PLAYABLE,    BUY",   // 0.7 + 0.2
                "STRONG,   GOLD,     VERIFIED,    BUY",   // 0.5 + 0.3
                "STRONG,   SILVER,   VERIFIED,    BUY",   // 0.4 + 0.3 -> 1.7
                "STRONG,   SILVER,   PLAYABLE,    BUY",   // 0.4 + 0.2 -> 1.6, exactly the cutoff
                "STRONG,   SILVER,   UNSUPPORTED, WAIT",  // 0.4 + 0
                "MODERATE, GOLD,     PLAYABLE,    WAIT",  // 0.3 + 0.2 -> 1.5, just below the cutoff
                "MODERATE, SILVER,   VERIFIED,    WAIT",  // 0.2 + 0.3
                "MODERATE, SILVER,   PLAYABLE,    WAIT",  // 0.2 + 0.2 = 0.4, just above the gate
                "MODERATE, SILVER,   UNSUPPORTED, SKIP",  // 0.2 + 0 -> rating gate
                "STRONG,   BORKED,   VERIFIED,    SKIP",  // 0 + 0.3 -> rating gate
        })
        void scoresRatingCombinations(ProtonDbConfidence confidence, ProtonDbTier trendingTier,
                                      DeckCompatibilityCategory deck, Action expected) {
            givenGame(confidence, trendingTier, deck, deal(STEAM, "4.00", 80));

            assertThat(recommend().action()).isEqualTo(expected);
        }

        @Test
        void usesTrendingTierRatherThanOverallTier() {
            givenGame(new GameInfo(1, GAME, VERIFIED, BORKED, PLATINUM, STRONG, historicalLow(),
                    prices(deal(STEAM, "4.00", 80))));

            assertThat(recommend().action()).isEqualTo(Action.BUY);
        }

        @Test
        void warnsWhenProtonDbIsGoodButDeckIsNotVerified() {
            givenGame(STRONG, GOLD, PLAYABLE, deal(STEAM, "4.00", 80));

            assertThat(recommend().reasons()).contains(MISMATCH);
        }

        @Test
        void doesNotWarnWhenDeckIsVerified() {
            givenGame(STRONG, GOLD, VERIFIED, deal(STEAM, "4.00", 80));

            assertThat(recommend().reasons()).doesNotContain(MISMATCH);
        }

        @Test
        void doesNotWarnWhenProtonDbIsOnlySilver() {
            givenGame(STRONG, SILVER, PLAYABLE, deal(STEAM, "4.00", 80));

            assertThat(recommend().reasons()).doesNotContain(MISMATCH);
        }
    }

    // --- pricing -----------------------------------------------------------------------------------------------------

    @Nested
    class Pricing {

        // Rating is fixed at STRONG/PLATINUM/PLAYABLE = 0.9, so the total crosses 1.0 (WAIT) or 1.6 (BUY)
        // depending only on the pricing score.

        @ParameterizedTest(name = "{0} at {1} with {2}% cut -> {3}")
        @CsvSource({
                // shop, price, cut, expected action
                "STEAM, 4.00, 80, BUY",   // below low, >= 80 -> 1.0, total 1.9
                "STEAM, 5.00, 75, BUY",   // equal to low, >= 75 -> 0.8, total 1.7
                "STEAM, 6.00, 75, WAIT",  // above low, >= 75 -> 0.6, total 1.5
                "STEAM, 4.00, 79, SKIP",  // below low but cut < 80 -> 0
                "STEAM, 5.00, 74, SKIP",  // equal to low but cut < 75 -> 0
                "GOG,   4.00, 80, BUY",   // 0.7, total 1.6
                "GOG,   5.00, 75, WAIT",  // 0.5
                "GOG,   6.00, 75, WAIT",  // 0.3
                "EPIC,  4.00, 80, WAIT",  // 0.5
                "EPIC,  5.00, 75, WAIT",  // 0.3
        })
        void scoresPriceAgainstHistoricalLowAndDiscount(String shop, String price, int cut, Action expected) {
            givenGame(STRONG, PLATINUM, PLAYABLE, deal(shop(shop), price, cut));

            assertThat(recommend().action()).isEqualTo(expected);
        }

        @Test
        void steamBeatsOtherStoresOnScore() {
            // Same deal (historical low, 75% off), maximum rating: Steam 1.8 is BUY, GOG 1.5 and Epic 1.3 are not
            assertThat(actionForPerfectRatingAndBestDealOn(STEAM)).isEqualTo(Action.BUY);
            assertThat(actionForPerfectRatingAndBestDealOn(GOG)).isEqualTo(Action.WAIT);
            assertThat(actionForPerfectRatingAndBestDealOn(EPIC)).isEqualTo(Action.WAIT);
        }

        @Test
        void addsReasonWhenDiscountIsBigButNotHistoricalLow() {
            givenGame(STRONG, PLATINUM, VERIFIED, deal(GOG, "6.00", 75));

            assertThat(recommend().reasons()).containsExactly(RELIABLE, "Best price on GOG", NOT_LOWEST);
        }

        @Test
        void picksCheapestOfPreferredStores() {
            givenGame(STRONG, PLATINUM, VERIFIED,
                    deal(STEAM, "9.00", 80), deal(GOG, "7.00", 80), deal(EPIC, "8.00", 80));

            var recommendation = recommend();

            assertThat(recommendation.store()).isEqualTo("GOG");
            assertThat(recommendation.price()).isEqualByComparingTo("7.00");
        }

        @Test
        void prefersSteamWhenPricesAreEqual() {
            givenGame(STRONG, PLATINUM, VERIFIED, deal(GOG, "4.00", 80), deal(EPIC, "4.00", 80),
                    deal(STEAM, "4.00", 80));

            var recommendation = recommend();

            assertThat(recommendation.store()).isEqualTo("Steam");
            assertThat(recommendation.action()).isEqualTo(Action.BUY);
        }

        @Test
        void ignoresStoresOutsideThePreferredList() {
            givenGame(STRONG, PLATINUM, VERIFIED, deal(FANATICAL, "1.00", 95), deal(EPIC, "8.00", 20));

            var recommendation = recommend();

            assertThat(recommendation.store()).isEqualTo("Epic Game Store");
            assertThat(recommendation.price()).isEqualByComparingTo("8.00");
        }

        @Test
        void waitsWithoutStoreWhenNoPreferredStoreSellsTheGame() {
            // rating 1.0 + pricing 0
            givenGame(STRONG, PLATINUM, VERIFIED, deal(FANATICAL, "1.00", 95));

            var recommendation = recommend();

            assertThat(recommendation.action()).isEqualTo(Action.WAIT);
            assertThat(recommendation.store()).isNull();
            assertThat(recommendation.price()).isNull();
            assertThat(recommendation.reasons()).containsExactly(RELIABLE, NO_PRICE);
        }

        @Test
        void handlesGameWithoutAnyDeals() {
            givenGame(STRONG, PLATINUM, VERIFIED);

            var recommendation = recommend();

            assertThat(recommendation.action()).isEqualTo(Action.WAIT);
            assertThat(recommendation.reasons()).containsExactly(RELIABLE, NO_PRICE);
        }

        @Test
        void scoresAddUpExactlyAtTheWaitThreshold() {
            // Regression: with double scores 0.7 + 0.2 + 0.1 == 0.9999999999999999 and the game was skipped
            // STRONG/PLATINUM/PLAYABLE = 0.9, Epic above low with >= 75% cut = 0.1 -> should be exactly 1.0
            givenGame(STRONG, PLATINUM, PLAYABLE, deal(EPIC, "6.00", 75));

            assertThat(recommend().action()).isEqualTo(Action.WAIT);
        }

        private Action actionForPerfectRatingAndBestDealOn(ItadShop shop) {
            givenGame(STRONG, PLATINUM, VERIFIED, deal(shop, "5.00", 75));
            return recommend().action();
        }
    }

    // --- helpers -----------------------------------------------------------------------------------------------------

    private Recommendation recommend() {
        return service.getGameRecommendation(GAME).orElseThrow();
    }

    private void givenGame(ProtonDbConfidence confidence, ProtonDbTier trendingTier, DeckCompatibilityCategory deck,
                           ItadDeal... deals) {
        givenGame(new GameInfo(1, GAME, deck, trendingTier, trendingTier, confidence, historicalLow(), prices(deals)));
    }

    private void givenGame(GameInfo info) {
        when(gameInfoService.getGameInfo(GAME)).thenReturn(Optional.of(info));
    }

    private static PricesPerShop prices(ItadDeal... deals) {
        Map<ItadShop, ItadDeal> perShop = new LinkedHashMap<>();
        for (ItadDeal deal : deals) {
            perShop.put(deal.shop(), deal);
        }
        return new PricesPerShop(perShop);
    }

    private static ItadHistoryLow historicalLow() {
        return new ItadHistoryLow(eur(HISTORICAL_LOW), null, null);
    }

    private static ItadShop shop(String name) {
        return switch (name) {
            case "STEAM" -> STEAM;
            case "GOG" -> GOG;
            case "EPIC" -> EPIC;
            default -> throw new IllegalArgumentException(name);
        };
    }

    private static ItadPrice eur(String amount) {
        var value = new BigDecimal(amount);
        return new ItadPrice(value, value.movePointRight(2).intValueExact(), "EUR");
    }

    private static ItadDeal deal(ItadShop shop, String price, int cut) {
        return new ItadDeal(shop, eur(price), eur("20.00"), cut, null, null, null, List.of(), List.of(), null, null,
                null);
    }
}
