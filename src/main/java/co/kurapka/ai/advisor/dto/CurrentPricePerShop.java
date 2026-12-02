package co.kurapka.ai.advisor.dto;

import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.itad.dto.ItadShop;

public record CurrentPricePerShop(ItadShop shop, ItadPrice currentPrice) {
}
