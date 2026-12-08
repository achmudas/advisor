package co.kurapka.ai.advisor.ollama;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Service
public class OllamaService {

    private static final Logger log = LoggerFactory.getLogger(OllamaService.class);

    private final OllamaChatModel chatModel;

    @Autowired
    public OllamaService(OllamaChatModel chatModel) {
        this.chatModel = chatModel;
    }

    public Generation sendMessage(String message) {
        long startTime = System.nanoTime();
        ChatResponse response = this.chatModel.call(
                Prompt.builder().chatOptions(
                        OllamaChatOptions.builder()
                                .model("gemma4:e2b")
                                .temperature(0.7)
                                .build())
                        .messages(new SystemMessage("Only consider players who have played for the Golden State Warriors"),
                                new UserMessage("Who is the best basketball player of all time? Please choose one specific player"))
                        .build()
                );

        long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime);
        long llmMs = TimeUnit.NANOSECONDS.toMillis(((Duration)response.getMetadata().get("total-duration")).toNanos());
//        double tokensPerSec = response.getMetadata().getUsage()..tokensResponse() / (res.evalDurationInModel() / 1_000_000_000.0);
        Generation content = response.getResult();

        System.out.println("Model:    " + response.getMetadata().getModel());
        System.out.println("Response: " + content.getOutput().getText());
        System.out.println();
        System.out.printf("Tokens:   in=%-6d out=%-6d speed=%.1f t/s%n",
                response.getMetadata().getUsage().getPromptTokens(), response.getMetadata().getUsage().getCompletionTokens(), 0.0); //#TODO tokens per second
        System.out.printf("Duration: llm=%dms  total=%dms%n", llmMs, totalMs);
        return content;
    }
}
