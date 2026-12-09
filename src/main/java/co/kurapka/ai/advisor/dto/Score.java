package co.kurapka.ai.advisor.dto;

import java.math.BigDecimal;
import java.util.List;

public record Score(double score, List<String> reasons, String shop, BigDecimal price) {
}
