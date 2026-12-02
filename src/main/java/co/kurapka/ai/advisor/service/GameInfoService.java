package co.kurapka.ai.advisor.service;

import co.kurapka.ai.advisor.dto.CurrentPricePerShop;
import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.itad.client.ItadClient;
import co.kurapka.ai.advisor.itad.dto.ItadDeal;
import co.kurapka.ai.advisor.itad.dto.ItadGamePrices;
import co.kurapka.ai.advisor.itad.dto.ItadLookupResponse;
import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.protondb.client.ProtonDbClient;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbSummary;
import co.kurapka.ai.advisor.steam.client.SteamClient;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityResponse;
import co.kurapka.ai.advisor.steam.dto.SteamSearchResponse;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class GameInfoService {
    private final SteamClient steamClient;
    private final ProtonDbClient protonDbClient;
    private final ItadClient itadClient;

    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{N}]+");

    public GameInfoService(SteamClient steamClient, ProtonDbClient protonDbClient, ItadClient itadClient) {
        this.steamClient = steamClient;
        this.protonDbClient = protonDbClient;
        this.itadClient = itadClient;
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

        Optional<ItadLookupResponse> itadLookupResponse = itadClient.lookupItadId(gameId.get());
        if (!itadLookupResponse.isPresent()) {
            return Optional.empty(); // There is no point to do something if there are no prices.
        }

        List<ItadGamePrices> gamePrices = itadClient.lookupPrice(itadLookupResponse.get().ids().values().stream().findFirst().orElse(null));
        if (gamePrices.isEmpty()) {
            return Optional.empty(); // There is no point to do something if there are no prices.
        }

        return Optional.of(new GameInfo(
                gameId.get(),
                deckCompatability.get().results().deckCategory(),
                protonDbSummary.get().tier(),
                protonDbSummary.get().trendingTier(),
                protonDbSummary.get().confidence(),
                gamePrices.get(0).historyLow(), // #TODO at the moment there is only a single game
                new CurrentPricePerShop(gamePrices.get(0).deals().stream().collect(Collectors.toMap(ItadDeal::shop, ItadDeal::price)))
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
