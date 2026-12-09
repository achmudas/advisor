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

import java.util.*;
import java.util.stream.Stream;

import static co.kurapka.ai.advisor.service.GameInfoService.CHEAPEST_FIRST;

/**
 * Recommendation logic:
 * It consists of (the importance goes from top do bottom):
 * Deck rating < ProtonDB tier, trend and confidence (warn when they disagree)
 * Current price <= historical low
 * Steam store > GOG store
 * Each gives a number between 0 and 1. 1 is that particular option fully meets the criteria.
 * The sum then of all the criteria matches then and according to that @{@link co.kurapka.ai.advisor.dto.Action} is decided
 * 0-1 - skip it, 1-2 - wait, 2-3 buy it
 */
@Service
public class RecommendationService {

    private static final Logger logger = LoggerFactory.getLogger(RecommendationService.class);
    private static final Comparator<Map.Entry<ItadShop, ItadDeal>> CHEAPEST_FIRST_THAN_STEAM =
            Map.Entry.<ItadShop, ItadDeal>comparingByValue(CHEAPEST_FIRST).thenComparing(e -> e.getKey().id() != 61);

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
        if (scoreOfRating.score() <= 0.3) {
            scoreOfRating.reasons().add("Game will barely run on Steam Deck");
            return Optional.of(new Recommendation(gameInfo.get().gameName(), Action.SKIP, null, null, Confidence.HIGH, scoreOfRating.reasons()));
        }

        Score scoreOfPricing = checkPricing(gameInfo.get());

        double score = scoreOfRating.score() + scoreOfPricing.score();
        List<String> combinedReasons = Stream.concat(scoreOfRating.reasons().stream(), scoreOfPricing.reasons().stream()).toList();

        Action action = Action.SKIP;

        if (score < 1) {
            action = Action.SKIP;
        } else if (score >= 1 && score < 2) {
            action = Action.WAIT;
        } else if (score >= 2 && score < 3) {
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
                double score = 0;
                reasons.add("Best price on Steam");
                if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) < 0 && entry.getValue().cut() >= 80) {
                    score += 1.0;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) == 0 && entry.getValue().cut() >= 75) {
                    score += 0.8;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) > 0 && entry.getValue().cut() >= 75) {
                    reasons.add("Not the historical low price but it's more than 75% discount.");
                    score += 0.6;
                } else {
                    reasons.add("No discount or less than 75%.");
                }
                return new Score(score, reasons, entry.getKey().name(), entry.getValue().price().amount());

            }
            if (entry.getKey().id() == 35) {
                double score = 0;
                reasons.add("Best price on GOG");
                if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) < 0 && entry.getValue().cut() >= 80) {
                    score += 0.7;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) == 0 && entry.getValue().cut() >= 75) {
                    score += 0.5;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) > 0 && entry.getValue().cut() >= 75) {
                    reasons.add("Not the historical low price but it's more than 75% discount.");
                    score += 0.3;
                } else {
                    reasons.add("No discount or less than 75%.");
                }
                return new Score(score, reasons, entry.getKey().name(), entry.getValue().price().amount());
            }

            if (entry.getKey().id() == 16) {
                double score = 0;
                reasons.add("Best price on Epic");
                if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) < 0 && entry.getValue().cut() >= 80) {
                    score += 0.5;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) == 0 && entry.getValue().cut() >= 75) {
                    score += 0.3;
                } else if (entry.getValue().price().amount().compareTo(gameInfo.historicalLowPrice().all().amount()) > 0 && entry.getValue().cut() >= 75) {
                    reasons.add("Not the historical low price but it's more than 75% discount.");
                    score += 0.1;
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
        double score = 0;
        if ((gameInfo.protonDbConfidence() == ProtonDbConfidence.GOOD || gameInfo.protonDbConfidence() == ProtonDbConfidence.STRONG)) {
            switch (gameInfo.trendingTier()) {
                case PLATINUM -> score += 0.7;
                case GOLD -> score += 0.5;
                case SILVER -> score += 0.4;
                default -> score += 0.0;
            }
            reasons.add("Confidence in ProtonDB is reliable.");
        } else if (gameInfo.protonDbConfidence() == ProtonDbConfidence.MODERATE) {
            switch (gameInfo.trendingTier()) {
                case PLATINUM -> score += 0.5;
                case GOLD -> score += 0.3;
                case SILVER -> score += 0.2;
                default -> score += 0.0;
            }
            reasons.add("Confidence in ProtonDB only moderate.");
        }

        switch (gameInfo.deckCompatibilityCategory()) {
            case VERIFIED -> score += 0.3;
            case PLAYABLE -> score += 0.2;
            default -> score += 0.0;
        }

        if ((gameInfo.trendingTier() == ProtonDbTier.PLATINUM || gameInfo.trendingTier() == ProtonDbTier.GOLD) && (gameInfo.deckCompatibilityCategory() != DeckCompatibilityCategory.VERIFIED)) {
            reasons.add("Steam deck rating and Proton DB mismatch");
        }
        return new Score(score, reasons, null, null);
    }
}
