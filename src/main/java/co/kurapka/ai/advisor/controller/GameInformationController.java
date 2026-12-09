package co.kurapka.ai.advisor.controller;

import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.dto.Recommendation;
import co.kurapka.ai.advisor.service.GameInfoService;
import co.kurapka.ai.advisor.service.RecommendationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameInformationController {

    private final GameInfoService gameInfoService;
    private final RecommendationService recommendationService;

    public GameInformationController(GameInfoService gameInfoService, RecommendationService recommendationService) {
        this.gameInfoService = gameInfoService;
        this.recommendationService = recommendationService;
    }

    @GetMapping("/games/{name}")
    public ResponseEntity<GameInfo> getGameInformation(@PathVariable String name) {
        return gameInfoService.getGameInfo(name)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/games/{name}/advice")
    public ResponseEntity<Recommendation> getGameAdvice(@PathVariable String name) {
        return recommendationService.getGameRecommendation(name)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
