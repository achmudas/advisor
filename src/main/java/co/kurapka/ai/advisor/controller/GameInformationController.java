package co.kurapka.ai.advisor.controller;

import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.service.GameInfoService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameInformationController {

    private final GameInfoService gameInfoService;

    public GameInformationController(GameInfoService gameInfoService) {
        this.gameInfoService = gameInfoService;
    }

    @GetMapping("/games/{name}")
    public ResponseEntity<GameInfo> getGameInformation(@PathVariable String name) {
        return gameInfoService.getGameInfo(name)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
