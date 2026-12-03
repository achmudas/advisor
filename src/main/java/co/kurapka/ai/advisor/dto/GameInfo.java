package co.kurapka.ai.advisor.dto;

import co.kurapka.ai.advisor.itad.dto.ItadHistoryLow;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbTier;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory;

public record GameInfo(long gameId,
                       String gameName,
                       DeckCompatibilityCategory deckCompatibilityCategory,
                       ProtonDbTier protonDbTier,
                       ProtonDbTier trendingTier,
                       ProtonDbConfidence protonDbConfidence,
                       ItadHistoryLow historicalLowPrice,
                       CurrentPricePerShop currentPricePerShop
                       ) {
}
