package co.kurapka.ai.advisor.controller;

import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.ollama.OllamaService;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.http.ResponseEntity.ok;

@RestController
public class OllamaController {

    private final OllamaService ollamaService;

    @Autowired
    public OllamaController(OllamaService ollamaService) {
        this.ollamaService = ollamaService;
    }

    @GetMapping("/ai/{message}")
    public ResponseEntity<Generation> getOllamaDecissions(@PathVariable String message) {
        return new ResponseEntity<>(ollamaService.sendMessage(message), HttpStatus.OK);
    }
}
