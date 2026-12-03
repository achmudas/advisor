package co.kurapka.ai.advisor.service;

import co.kurapka.ai.advisor.dto.CurrentPricePerShop;
import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.itad.client.ItadClient;
import co.kurapka.ai.advisor.itad.dto.ItadDeal;
import co.kurapka.ai.advisor.itad.dto.ItadGamePrices;
import co.kurapka.ai.advisor.itad.dto.ItadLookupResponse;
import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.itad.dto.ItadShop;
import co.kurapka.ai.advisor.protondb.client.ProtonDbClient;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbSummary;
import co.kurapka.ai.advisor.steam.client.SteamClient;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityResponse;
import co.kurapka.ai.advisor.steam.dto.SteamSearchResponse;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BinaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class GameInfoService {
    private final SteamClient steamClient;
    private final ProtonDbClient protonDbClient;
    private final ItadClient itadClient;

    private static final Comparator<ItadPrice> CHEAPEST_FIRST =
            Comparator.comparing(ItadPrice::amount, Comparator.nullsLast(Comparator.naturalOrder()));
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

        Optional<String> gameName = findGameName(gameId.get(), gameSearchResponse.get());
        if (!gameName.isPresent()) {
            gameName = Optional.of("");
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
                gameName.get(),
                deckCompatability.get().results().deckCategory(),
                protonDbSummary.get().tier(),
                protonDbSummary.get().trendingTier(),
                protonDbSummary.get().confidence(),
                gamePrices.get(0).historyLow(), // #TODO at the moment there is only a single game
                new CurrentPricePerShop(cheapestPricePerShop(gamePrices.get(0).deals()))
        ));

    }

    /**
     * ITAD can list several deals for the same shop (e.g. different editions), so keep the cheapest one per shop.
     */
    private Map<ItadShop, ItadPrice> cheapestPricePerShop(List<ItadDeal> deals) {
        return deals.stream()
                .filter(deal -> deal.shop() != null && deal.price() != null)
                .collect(Collectors.toMap(ItadDeal::shop, ItadDeal::price, BinaryOperator.minBy(CHEAPEST_FIRST)));
    }

    private Optional<String> findGameName(Long gameId, SteamSearchResponse steamSearchResponse) {
        return steamSearchResponse.items().stream()
                .filter(item -> item.id() == gameId)
                .findFirst()
                .or(() -> steamSearchResponse.items().stream().findFirst())
                .map(steamSearchItem -> steamSearchItem.name());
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
