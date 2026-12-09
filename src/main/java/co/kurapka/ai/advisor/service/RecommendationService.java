package co.kurapka.ai.advisor.service;

import co.kurapka.ai.advisor.dto.*;
import co.kurapka.ai.advisor.itad.dto.ItadDeal;
import co.kurapka.ai.advisor.itad.dto.ItadShop;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbTier;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Stream;

import static co.kurapka.ai.advisor.service.GameInfoService.CHEAPEST_FIRST;

/**
 * Recommendation logic:
 * It consists of (the importance goes from top do bottom):
 * Deck rating < ProtonDB tier, trend and confidence (warn when they disagree)
 * Current price <= historical low
 * Steam store > GOG store
 * Each gives a number between 0 and 10. 10 is that particular option fully meets the criteria.
 * The sum then of all the criteria matches then and according to that @{@link co.kurapka.ai.advisor.dto.Action} is decided
 * 0-9 - skip it, 10-15 - wait, 16+ buy it (the maximum is 20: 10 for the rating plus 10 for the pricing)
 */
@Service
public class RecommendationService {

    private static final Logger logger = LoggerFactory.getLogger(RecommendationService.class);
    private static final Comparator<Map.Entry<ItadShop, ItadDeal>> CHEAPEST_FIRST_THAN_STEAM =
            Map.Entry.<ItadShop, ItadDeal>comparingByValue(CHEAPEST_FIRST).thenComparing(e -> e.getKey().id() != 61);

    // Scores are in tenths of a point, see Score
    private static final int WAIT_THRESHOLD = 10;
    // A perfect game needs only a decent deal (e.g. Steam at its historical low); a great deal tolerates a weaker rating
    private static final int BUY_THRESHOLD = 16;

    private final GameInfoService gameInfoService;

    @Autowired
    public RecommendationService(GameInfoService gameInfoService) {
        this.gameInfoService = gameInfoService;
    }

    public Optional<Recommendation> getGameRecommendation(String name) {
        Optional<GameInfo> gameInfo = gameInfoService.getGameInfo(name);
        if (!gameInfo.isPresent()) {
            return Optional.empty();
        }

        Score scoreOfRating = checkDeckRating(gameInfo.get());
        if (scoreOfRating.score() <= 3) {
            scoreOfRating.reasons().add("Game will barely run on Steam Deck");
            return Optional.of(new Recommendation(gameInfo.get().gameName(), Action.SKIP, null, null, Confidence.HIGH, scoreOfRating.reasons()));
        }

        Score scoreOfPricing = checkPricing(gameInfo.get());

        int score = scoreOfRating.score() + scoreOfPricing.score();
        List<String> combinedReasons = Stream.concat(scoreOfRating.reasons().stream(), scoreOfPricing.reasons().stream()).toList();

        Action action;
        if (score < WAIT_THRESHOLD) {
            action = Action.SKIP;
        } else if (score < BUY_THRESHOLD) {
            action = Action.WAIT;
        } else {
            action = Action.BUY;
        }

        return Optional.of(new Recommendation(gameInfo.get().gameName(),
                action, scoreOfPricing.shop(), scoreOfPricing.price(), Confidence.HIGH, combinedReasons));

    }

    private Score checkPricing(GameInfo gameInfo) {
        List<String> reasons = new ArrayList<>();
        // Preferred stores, others not considered: Steam (61), GOG (35), Epic (16)
        Optional<Map.Entry<ItadShop, ItadDeal>> shopsPerPriceCared =
                gameInfo.pricesPerShop().priceAndDealPerShop().entrySet().stream().filter(entry -> entry.getKey().id() == 61 || entry.getKey().id() == 35 || entry.getKey().id() == 16).min(CHEAPEST_FIRST_THAN_STEAM);

        if (shopsPerPriceCared.isPresent()) {
            Map.Entry<ItadShop, ItadDeal> entry = shopsPerPriceCared.get();
            // if it's lower than historical low then probably it's a buy
            if (entry.getKey().id() == 61) {
                int score = 0;
                reasons.add("Best price on Steam");
                if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) < 0 && entry.getValue().cut() >= 80) {
                    score += 10;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) == 0 && entry.getValue().cut() >= 75) {
                    score += 8;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) > 0 && entry.getValue().cut() >= 75) {
                    reasons.add("Not the historical low price but it's more than 75% discount.");
                    score += 6;
                } else if (entry.getValue().price().amount().compareTo(new BigDecimal(0)) == 0) {
                    reasons.add("It's free.");
                    score += 12;
                } else {
                    reasons.add("No discount or less than 75%.");
                }
                return new Score(score, reasons, entry.getKey().name(), entry.getValue().price().amount());

            }
            if (entry.getKey().id() == 35) {
                int score = 0;
                reasons.add("Best price on GOG");
                if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) < 0 && entry.getValue().cut() >= 80) {
                    score += 7;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) == 0 && entry.getValue().cut() >= 75) {
                    score += 5;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) > 0 && entry.getValue().cut() >= 75) {
                    reasons.add("Not the historical low price but it's more than 75% discount.");
                    score += 3;
                } else if (entry.getValue().price().amount().compareTo(new BigDecimal(0)) == 0) {
                    reasons.add("It's free.");
                    score += 12;
                } else {
                    reasons.add("No discount or less than 75%.");
                }
                return new Score(score, reasons, entry.getKey().name(), entry.getValue().price().amount());
            }

            if (entry.getKey().id() == 16) {
                int score = 0;
                reasons.add("Best price on Epic");
                if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) < 0 && entry.getValue().cut() >= 80) {
                    score += 5;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) == 0 && entry.getValue().cut() >= 75) {
                    score += 3;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) > 0 && entry.getValue().cut() >= 75) {
                    reasons.add("Not the historical low price but it's more than 75% discount.");
                    score += 1;
                } else if (entry.getValue().price().amount().compareTo(new BigDecimal(0)) == 0) {
                        reasons.add("It's free.");
                        score += 12;
                } else {
                    reasons.add("No discount or less than 75%.");
                }
                return new Score(score, reasons, entry.getKey().name(), entry.getValue().price().amount());
            }
        }

        reasons.add("No price per selected stores.");
        return new Score(0, reasons, null, null);
    }

    private Score checkDeckRating(GameInfo gameInfo) {
        List<String> reasons = new ArrayList<>();
        int score = 0;
        if ((gameInfo.protonDbConfidence() == ProtonDbConfidence.GOOD || gameInfo.protonDbConfidence() == ProtonDbConfidence.STRONG)) {
            switch (gameInfo.trendingTier()) {
                case PLATINUM -> score += 7;
                case GOLD -> score += 5;
                case SILVER -> score += 4;
                default -> score += 0;
            }
            reasons.add("Confidence in ProtonDB is reliable.");
        } else if (gameInfo.protonDbConfidence() == ProtonDbConfidence.MODERATE) {
            switch (gameInfo.trendingTier()) {
                case PLATINUM -> score += 5;
                case GOLD -> score += 3;
                case SILVER -> score += 2;
                default -> score += 0;
            }
            reasons.add("Confidence in ProtonDB only moderate.");
        }

        switch (gameInfo.deckCompatibilityCategory()) {
            case VERIFIED -> score += 3;
            case PLAYABLE -> score += 2;
            default -> score += 0;
        }

        if ((gameInfo.trendingTier() == ProtonDbTier.PLATINUM || gameInfo.trendingTier() == ProtonDbTier.GOLD) && (gameInfo.deckCompatibilityCategory() != DeckCompatibilityCategory.VERIFIED)) {
            reasons.add("Steam deck rating and Proton DB mismatch");
        }
        return new Score(score, reasons, null, null);
    }
}
