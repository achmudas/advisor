package co.kurapka.ai.advisor.service;

import co.kurapka.ai.advisor.dto.CurrentPricePerShop;
import co.kurapka.ai.advisor.dto.GameInfo;
import co.kurapka.ai.advisor.itad.client.ItadClient;
import co.kurapka.ai.advisor.itad.dto.ItadDeal;
import co.kurapka.ai.advisor.itad.dto.ItadGamePrices;
import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.itad.dto.ItadShop;
import co.kurapka.ai.advisor.itad.exception.ItadException;
import co.kurapka.ai.advisor.protondb.client.ProtonDbClient;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbSummary;
import co.kurapka.ai.advisor.protondb.exception.ProtonDbException;
import co.kurapka.ai.advisor.steam.client.SteamClient;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityResponse;
import co.kurapka.ai.advisor.steam.dto.SteamSearchResponse;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(GameInfoService.class);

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

        Optional<ProtonDbSummary> protonDbSummary = fetchProtonDbSummary(gameId.get());
        if (!protonDbSummary.isPresent()) {
            protonDbSummary = Optional.of(new ProtonDbSummary(null, null, null, null, 0.0, 0));
        }

        List<ItadGamePrices> gamePrices = fetchItadPrices(gameId.get());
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
     * ProtonDB is optional: if it fails, the game info is still returned, without ProtonDB data.
     */
    private Optional<ProtonDbSummary> fetchProtonDbSummary(long gameId) {
        try {
            return protonDbClient.getProtonDbSummary(gameId);
        } catch (ProtonDbException e) {
            log.warn("ProtonDB unavailable for app {}, continuing without it: {}", gameId, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * ITAD prices are required: if ITAD fails or doesn't know the game, an empty list is returned and the caller
     * treats the game as not found.
     */
    private List<ItadGamePrices> fetchItadPrices(long gameId) {
        try {
            Optional<String> itadId = itadClient.lookupItadId(gameId)
                    .flatMap(lookup -> lookup.itadIdForSteamApp(gameId));
            if (itadId.isEmpty()) {
                return List.of(); // ITAD doesn't know this game
            }
            return itadClient.lookupPrice(itadId.get());
        } catch (ItadException e) {
            log.warn("ITAD unavailable for app {}: {}", gameId, e.getMessage());
            return List.of();
        }
    }

    /**
     * ITAD can list several deals for the same shop (e.g. different editions), so keep the cheapest one per shop.
     */
    private Map<ItadShop, ItadPrice> cheapestPricePerShop(List<ItadDeal> deals) {
        if (deals == null) {
            return Map.of();
        }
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
