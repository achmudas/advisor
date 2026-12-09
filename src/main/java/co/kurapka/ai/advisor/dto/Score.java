package co.kurapka.ai.advisor.dto;

import java.math.BigDecimal;
import java.util.List;

public record Score(int score, List<String> reasons, String shop, BigDecimal price) {
}
