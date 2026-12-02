package co.kurapka.ai.advisor.dto;

import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.itad.dto.ItadShop;

import java.util.Map;

public record CurrentPricePerShop(Map<ItadShop, ItadPrice> currentPricePerShop) {
}
