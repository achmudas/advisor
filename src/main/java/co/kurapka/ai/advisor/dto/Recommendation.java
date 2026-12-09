package co.kurapka.ai.advisor.dto;

import java.math.BigDecimal;
import java.util.List;

public record Recommendation(String gameName, Action action, String store, BigDecimal price, Confidence confidence,
                             List<String> reasons) {
}
