package co.kurapka.ai.advisor.service;

import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.protondb.client.ProtonDbClient;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbSummary;
import co.kurapka.ai.advisor.steam.client.SteamClient;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityResponse;
import co.kurapka.ai.advisor.steam.dto.SteamSearchResponse;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class GameInfoService {
    private final SteamClient steamClient;
    private final ProtonDbClient protonDbClient;

    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{N}]+");

    public GameInfoService(SteamClient steamClient, ProtonDbClient protonDbClient) {
        this.steamClient = steamClient;
        this.protonDbClient = protonDbClient;
    }

    public Optional<GameInfo> getGameInfo(String name) {
        Optional<SteamSearchResponse> gameSearchResponse = steamClient.getGameId(name);
        if (!gameSearchResponse.isPresent()) {
            return Optional.empty();
        }
        Optional<Long> gameId = findGameId(gameSearchResponse, name);
        if (!gameId.isPresent()) {
            return Optional.empty();
        }

        Optional<DeckCompatibilityResponse> deckCompatability = steamClient.getDeckCompatability(gameId.get());
        if (!deckCompatability.isPresent() || deckCompatability.get().results() == null) {
            return Optional.empty();
        }

        Optional<ProtonDbSummary> protonDbSummary = protonDbClient.getProtonDbSummary(gameId.get());
        if (!protonDbSummary.isPresent()) {
            protonDbSummary = Optional.of(new ProtonDbSummary(null, null, null, null, 0.0, 0));
        }

        return Optional.of(new GameInfo(
                gameId.get(),
                deckCompatability.get().results().deckCategory(),
                protonDbSummary.get().tier(),
                protonDbSummary.get().trendingTier(),
                protonDbSummary.get().confidence(),
                null,
                null
        ));

    }

    private Optional<Long> findGameId(Optional<SteamSearchResponse> gameSearchResponse, String name) {
        var apps = gameSearchResponse.get().items().stream()
                .filter(item -> StringUtils.equals("app", item.type()))
                .toList();

        var wanted = normalize(name);
        return apps.stream()
                .filter(item -> normalize(item.name()).equals(wanted))
                .findFirst()
                .or(() -> apps.stream().findFirst())
                .map(item -> item.id());

    }

    private String normalize(String name) {
        if (StringUtils.isEmpty(name)) return "";
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return NON_ALNUM.matcher(normalized).replaceAll(" ").trim();
    }
}
