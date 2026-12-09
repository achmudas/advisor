package co.kurapka.ai.advisor.service;

import co.kurapka.ai.advisor.itad.client.ItadClient;
import co.kurapka.ai.advisor.itad.dto.ItadDeal;
import co.kurapka.ai.advisor.itad.dto.ItadGamePrices;
import co.kurapka.ai.advisor.itad.dto.ItadHistoryLow;
import co.kurapka.ai.advisor.itad.dto.ItadLookupResponse;
import co.kurapka.ai.advisor.itad.dto.ItadPrice;
import co.kurapka.ai.advisor.itad.dto.ItadShop;
import co.kurapka.ai.advisor.itad.exception.ItadException;
import co.kurapka.ai.advisor.protondb.client.ProtonDbClient;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbSummary;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbTier;
import co.kurapka.ai.advisor.protondb.exception.ProtonDbException;
import co.kurapka.ai.advisor.steam.client.SteamClient;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityCategory;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityResponse;
import co.kurapka.ai.advisor.steam.dto.DeckCompatibilityResults;
import co.kurapka.ai.advisor.steam.dto.SteamSearchItem;
import co.kurapka.ai.advisor.steam.dto.SteamSearchResponse;
import co.kurapka.ai.advisor.steam.exception.SteamException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GameInfoServiceTest {

    private static final String DOTA_ITAD_ID = "018d937f-19a5-7057-bb6d-314d586e6dbc";
    private static final ItadShop STEAM = new ItadShop(61, "Steam");
    private static final ItadShop GOG = new ItadShop(35, "GOG");

    @Mock
    private SteamClient steamClient;
    @Mock
    private ProtonDbClient protonDbClient;
    @Mock
    private ItadClient itadClient;

    private GameInfoService service;

    @BeforeEach
    void setUp() {
        service = new GameInfoService(steamClient, protonDbClient, itadClient);
    }

    @Test
    void combinesDataFromAllSources() {
        var historyLow = new ItadHistoryLow(eur("6.99"), null, null);
        givenSearch("Dota 2", app("Dota 2", 570), app("Dota 2 Player Profiles", 411180));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        when(protonDbClient.getProtonDbSummary(570)).thenReturn(Optional.of(
                new ProtonDbSummary(ProtonDbTier.GOLD, ProtonDbTier.PLATINUM, ProtonDbTier.PLATINUM,
                        ProtonDbConfidence.STRONG, 0.69, 362)));
        givenItadId(570, DOTA_ITAD_ID);
        when(itadClient.lookupPrice(DOTA_ITAD_ID)).thenReturn(List.of(
                new ItadGamePrices(DOTA_ITAD_ID, historyLow, List.of(deal(STEAM, "0"), deal(GOG, "4.99")))));

        var info = service.getGameInfo("Dota 2").orElseThrow();

        assertThat(info.gameId()).isEqualTo(570L);
        assertThat(info.deckCompatibilityCategory()).isEqualTo(DeckCompatibilityCategory.PLAYABLE);
        assertThat(info.protonDbTier()).isEqualTo(ProtonDbTier.GOLD);
        assertThat(info.trendingTier()).isEqualTo(ProtonDbTier.PLATINUM);
        assertThat(info.protonDbConfidence()).isEqualTo(ProtonDbConfidence.STRONG);
        assertThat(info.historicalLowPrice()).isEqualTo(historyLow);
        assertThat(info.pricesPerShop().priceAndDealPerShop())
                .containsOnly(Map.entry(STEAM, deal(STEAM, "0")), Map.entry(GOG, deal(GOG, "4.99")));
    }

    @Test
    void keepsCheapestDealWhenShopIsListedMoreThanOnce() {
        var winGameStore = new ItadShop(64, "WinGameStore");
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        givenItadId(570, DOTA_ITAD_ID);
        when(itadClient.lookupPrice(DOTA_ITAD_ID)).thenReturn(List.of(new ItadGamePrices(DOTA_ITAD_ID,
                new ItadHistoryLow(eur("1.00"), null, null),
                List.of(deal(winGameStore, "64.68"), deal(STEAM, "40.00"), deal(winGameStore, "32.80")))));

        var info = service.getGameInfo("Dota 2").orElseThrow();

        assertThat(info.pricesPerShop().priceAndDealPerShop())
                .containsOnly(Map.entry(winGameStore, deal(winGameStore, "32.80")),
                        Map.entry(STEAM, deal(STEAM, "40.00")));
    }

    @Test
    void prefersExactNameMatchOverFirstResult() {
        givenSearch("Dead Space 2", app("Dead Space", 1693980), app("Dead Space™ 3", 1238060),
                app("Dead Space™ 2", 47780));
        givenFullDataFor(47780);

        assertThat(service.getGameInfo("Dead Space 2")).map(info -> info.gameId()).contains(47780L);
    }

    @Test
    void matchesIgnoringCaseSymbolsPunctuationAndAccents() {
        givenSearch("batman arkham knight", app("Batman™: Arkham Knight - Season Pass", 1),
                app("Batman™: Arkham Knight", 208650));
        givenFullDataFor(208650);
        assertThat(service.getGameInfo("batman arkham knight")).map(info -> info.gameId()).contains(208650L);
    }

    @Test
    void matchesAccentedNames() {
        givenSearch("Pokemon Legends", app("Pokémon Legends - Soundtrack", 2), app("Pokémon Legends", 3));
        givenFullDataFor(3);

        assertThat(service.getGameInfo("Pokemon Legends")).map(info -> info.gameId()).contains(3L);
    }

    @Test
    void ignoresNonAppResults() {
        givenSearch("Resident Evil 2", sub("Resident Evil 2", 281610), app("Resident Evil 2", 883710));
        givenFullDataFor(883710);

        assertThat(service.getGameInfo("Resident Evil 2")).map(info -> info.gameId()).contains(883710L);
    }

    @Test
    void fallsBackToFirstAppWhenNothingMatchesExactly() {
        givenSearch("witcher", sub("Witcher bundle", 1), app("The Witcher 3", 292030), app("The Witcher 2", 20920));
        givenFullDataFor(292030);

        assertThat(service.getGameInfo("witcher")).map(info -> info.gameId()).contains(292030L);
    }

    @Test
    void returnsEmptyWhenSteamSearchReturnsNothing() {
        when(steamClient.getGameId("unknown")).thenReturn(Optional.empty());

        assertThat(service.getGameInfo("unknown")).isEmpty();
        verify(steamClient, never()).getDeckCompatability(anyLong());
        verifyNoInteractions(protonDbClient, itadClient);
    }

    @Test
    void returnsEmptyWhenSearchHasNoApps() {
        givenSearch("bundle only", sub("bundle only", 1));

        assertThat(service.getGameInfo("bundle only")).isEmpty();
        verify(steamClient, never()).getDeckCompatability(anyLong());
        verifyNoInteractions(protonDbClient, itadClient);
    }

    @Test
    void returnsEmptyWhenSearchItemsAreEmpty() {
        when(steamClient.getGameId("nothing")).thenReturn(Optional.of(new SteamSearchResponse(0, List.of())));

        assertThat(service.getGameInfo("nothing")).isEmpty();
    }

    @Test
    void returnsEmptyWhenDeckReportIsMissing() {
        givenSearch("Dota 2", app("Dota 2", 570));
        when(steamClient.getDeckCompatability(570)).thenReturn(Optional.empty());

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
        verifyNoInteractions(protonDbClient, itadClient);
    }

    @Test
    void returnsEmptyWhenDeckReportHasNoResults() {
        givenSearch("Dota 2", app("Dota 2", 570));
        when(steamClient.getDeckCompatability(570)).thenReturn(Optional.of(new DeckCompatibilityResponse(2, null)));

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
        verifyNoInteractions(protonDbClient, itadClient);
    }

    @Test
    void leavesProtonDbFieldsNullWhenProtonDbHasNoSummary() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        when(protonDbClient.getProtonDbSummary(570)).thenReturn(Optional.empty());
        givenItadId(570, DOTA_ITAD_ID);
        givenPrices(DOTA_ITAD_ID);

        var info = service.getGameInfo("Dota 2").orElseThrow();

        assertThat(info.deckCompatibilityCategory()).isEqualTo(DeckCompatibilityCategory.PLAYABLE);
        assertThat(info.protonDbTier()).isNull();
        assertThat(info.trendingTier()).isNull();
        assertThat(info.protonDbConfidence()).isNull();
    }

    @Test
    void returnsEmptyWhenItadDoesNotKnowTheGame() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        when(itadClient.lookupItadId(570)).thenReturn(Optional.empty());

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
        verify(itadClient, never()).lookupPrice(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsEmptyWhenItadLookupHasNoIds() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        when(itadClient.lookupItadId(570)).thenReturn(Optional.of(new ItadLookupResponse(Map.of())));

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
        verify(itadClient, never()).lookupPrice(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsEmptyWhenItadMapsTheAppToNull() {
        // ITAD answers {"app/570": null} for games it doesn't know
        var ids = new java.util.HashMap<String, String>();
        ids.put("app/570", null);
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        when(itadClient.lookupItadId(570)).thenReturn(Optional.of(new ItadLookupResponse(ids)));

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
        verify(itadClient, never()).lookupPrice(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsEmptyWhenItadHasNoPrices() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        givenItadId(570, DOTA_ITAD_ID);
        when(itadClient.lookupPrice(DOTA_ITAD_ID)).thenReturn(List.of());

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
    }

    // --- one source failing ---------------------------------------------------------------------------------------

    @Test
    void returnsPartialInfoWhenProtonDbFails() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        when(protonDbClient.getProtonDbSummary(570)).thenThrow(new ProtonDbException("ProtonDB returned 503: down"));
        givenItadId(570, DOTA_ITAD_ID);
        givenPrices(DOTA_ITAD_ID);

        var info = service.getGameInfo("Dota 2").orElseThrow();

        assertThat(info.deckCompatibilityCategory()).isEqualTo(DeckCompatibilityCategory.PLAYABLE);
        assertThat(info.historicalLowPrice()).isNotNull();
        assertThat(info.pricesPerShop().priceAndDealPerShop()).isNotEmpty();
        assertThat(info.protonDbTier()).isNull();
        assertThat(info.trendingTier()).isNull();
        assertThat(info.protonDbConfidence()).isNull();
    }

    @Test
    void returnsEmptyWhenItadLookupFails() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        when(itadClient.lookupItadId(570)).thenThrow(new ItadException("Error calling Itad API"));

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
        verify(itadClient, never()).lookupPrice(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void returnsEmptyWhenItadPricesFail() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        givenItadId(570, DOTA_ITAD_ID);
        when(itadClient.lookupPrice(DOTA_ITAD_ID)).thenThrow(new ItadException("Itad returned 500: boom"));

        assertThat(service.getGameInfo("Dota 2")).isEmpty();
    }

    @Test
    void propagatesSteamSearchFailureForTheControllerToHandle() {
        when(steamClient.getGameId("Dota 2")).thenThrow(new SteamException("Steam returned 503: down"));

        assertThatThrownBy(() -> service.getGameInfo("Dota 2")).isInstanceOf(SteamException.class);
        verifyNoInteractions(protonDbClient, itadClient);
    }

    @Test
    void propagatesDeckReportFailureForTheControllerToHandle() {
        givenSearch("Dota 2", app("Dota 2", 570));
        when(steamClient.getDeckCompatability(570)).thenThrow(new SteamException("Steam returned 500: boom"));

        assertThatThrownBy(() -> service.getGameInfo("Dota 2")).isInstanceOf(SteamException.class);
        verifyNoInteractions(protonDbClient, itadClient);
    }

    @Test
    void returnsEmptyPriceMapWhenItadHasNoDeals() {
        givenSearch("Dota 2", app("Dota 2", 570));
        givenDeck(570, DeckCompatibilityCategory.PLAYABLE);
        givenProtonDb(570);
        givenItadId(570, DOTA_ITAD_ID);
        when(itadClient.lookupPrice(DOTA_ITAD_ID)).thenReturn(List.of(
                new ItadGamePrices(DOTA_ITAD_ID, new ItadHistoryLow(eur("1.00"), null, null), null)));

        var info = service.getGameInfo("Dota 2").orElseThrow();

        assertThat(info.pricesPerShop().priceAndDealPerShop()).isEmpty();
    }

    // --- helpers -------------------------------------------------------------------------------------------------

    private void givenFullDataFor(long appId) {
        givenDeck(appId, DeckCompatibilityCategory.VERIFIED);
        givenProtonDb(appId);
        givenItadId(appId, "itad-" + appId);
        givenPrices("itad-" + appId);
    }

    private void givenSearch(String name, SteamSearchItem... items) {
        when(steamClient.getGameId(name)).thenReturn(Optional.of(new SteamSearchResponse(items.length, List.of(items))));
    }

    private void givenDeck(long appId, DeckCompatibilityCategory category) {
        var results = new DeckCompatibilityResults(appId, category, List.of(), null, null, null, null, null, null,
                null, null);
        when(steamClient.getDeckCompatability(appId)).thenReturn(Optional.of(new DeckCompatibilityResponse(1, results)));
    }

    private void givenProtonDb(long appId) {
        when(protonDbClient.getProtonDbSummary(appId)).thenReturn(Optional.of(
                new ProtonDbSummary(ProtonDbTier.GOLD, ProtonDbTier.GOLD, ProtonDbTier.PLATINUM,
                        ProtonDbConfidence.STRONG, 0.7, 100)));
    }

    private void givenItadId(long appId, String itadId) {
        when(itadClient.lookupItadId(appId)).thenReturn(Optional.of(new ItadLookupResponse(Map.of("app/" + appId, itadId))));
    }

    private void givenPrices(String itadId) {
        when(itadClient.lookupPrice(itadId)).thenReturn(List.of(
                new ItadGamePrices(itadId, new ItadHistoryLow(eur("1.00"), null, null), List.of(deal(STEAM, "9.99")))));
    }

    private static SteamSearchItem app(String name, long id) {
        return new SteamSearchItem("app", name, id, null, null, null, null, false, null);
    }

    private static SteamSearchItem sub(String name, long id) {
        return new SteamSearchItem("sub", name, id, null, null, null, null, false, null);
    }

    private static ItadPrice eur(String amount) {
        var value = new BigDecimal(amount);
        return new ItadPrice(value, value.movePointRight(2).intValueExact(), "EUR");
    }

    private static ItadDeal deal(ItadShop shop, String price) {
        return new ItadDeal(shop, eur(price), eur(price), 0, null, null, null, List.of(), List.of(), null, null, null);
    }
}
