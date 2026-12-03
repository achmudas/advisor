package co.kurapka.ai.advisor.testsupport;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Real API responses captured in {@code docs/} and copied to {@code src/test/resources/fixtures}.
 */
public final class Fixtures {

    private Fixtures() {
    }

    public static ObjectMapper objectMapper() {
        return JsonMapper.builder().build();
    }

    public static String steamSearch(String game) {
        return read("steam-search/" + game + ".json");
    }

    public static String steamDeck(String game) {
        return read("steam-deck/" + game + ".json");
    }

    public static String protonDb(String game) {
        return read("protondb/" + game + ".json");
    }

    public static String itadPrices(String game) {
        return read("itad-prices/" + game + ".json");
    }

    private static String read(String path) {
        try (var in = Fixtures.class.getResourceAsStream("/fixtures/" + path)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing fixture: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
