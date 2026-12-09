package co.kurapka.ai.advisor.dto;

import co.kurapka.ai.advisor.itad.dto.ItadDeal;
import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.itad.dto.ItadShop;

import java.util.Map;

//#TODO need to cut probably ItadDeal to custom DTO, way too many information.
//what's needed is only cut, cheapest price per shop
public record PricesPerShop(Map<ItadShop, ItadDeal> priceAndDealPerShop) {
}
