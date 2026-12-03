package co.kurapka.ai.advisor.protondb.client;

import co.kurapka.ai.advisor.protondb.dto.ProtonDbConfidence;
import co.kurapka.ai.advisor.protondb.dto.ProtonDbTier;
import co.kurapka.ai.advisor.protondb.exception.ProtonDbException;
import co.kurapka.ai.advisor.testsupport.Fixtures;
import co.kurapka.ai.advisor.testsupport.StubHttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProtonDbClientTest {

    private static final String DOTA_PATH = "/api/v1/reports/summaries/570.json";

    private StubHttpServer protonDb;
    private ProtonDbClient client;

    @BeforeEach
    void setUp() {
        protonDb = StubHttpServer.start();
        client = new ProtonDbClient(Fixtures.objectMapper(), protonDb.baseUrl());
    }

    @AfterEach
    void tearDown() {
        protonDb.close();
    }

    @Test
    void sendsGetToSummaryPathForAppId() {
        protonDb.respond(DOTA_PATH, 200, Fixtures.protonDb("dota_2"));

        client.getProtonDbSummary(570);

        var request = protonDb.lastRequest();
        assertThat(request.method()).isEqualTo("GET");
        assertThat(request.path()).isEqualTo(DOTA_PATH);
        assertThat(request.rawQuery()).isNull();
    }

    @Test
    void parsesRealSummary() {
        protonDb.respond(DOTA_PATH, 200, Fixtures.protonDb("dota_2"));

        var summary = client.getProtonDbSummary(570).orElseThrow();

        assertThat(summary.tier()).isEqualTo(ProtonDbTier.GOLD);
        assertThat(summary.trendingTier()).isEqualTo(ProtonDbTier.GOLD);
        assertThat(summary.bestReportedTier()).isEqualTo(ProtonDbTier.PLATINUM);
        assertThat(summary.confidence()).isEqualTo(ProtonDbConfidence.STRONG);
        assertThat(summary.score()).isEqualTo(0.69);
        assertThat(summary.total()).isEqualTo(362);
    }

    @Test
    void parsesLowConfidenceSummary() {
        protonDb.respond("/api/v1/reports/summaries/4080220.json", 200, Fixtures.protonDb("fc27"));

        var summary = client.getProtonDbSummary(4080220).orElseThrow();

        assertThat(summary.tier()).isEqualTo(ProtonDbTier.SILVER);
        assertThat(summary.confidence()).isEqualTo(ProtonDbConfidence.LOW);
        assertThat(summary.total()).isEqualTo(5);
    }

    @Test
    void mapsUnknownTierAndConfidenceToUnknown() {
        protonDb.respond(DOTA_PATH, 200, """
                {"tier":"mythic","trendingTier":"GOLD","confidence":"meh","score":0.5,"total":1}""");

        var summary = client.getProtonDbSummary(570).orElseThrow();

        assertThat(summary.tier()).isEqualTo(ProtonDbTier.UNKNOWN);
        assertThat(summary.trendingTier()).isEqualTo(ProtonDbTier.GOLD);
        assertThat(summary.confidence()).isEqualTo(ProtonDbConfidence.UNKNOWN);
        assertThat(summary.bestReportedTier()).isNull();
    }

    @Test
    void returnsEmptyOn404() {
        // ProtonDB answers 404 for games nobody has reported yet.
        assertThat(client.getProtonDbSummary(999_999)).isEmpty();
    }

    @Test
    void throwsProtonDbExceptionOnServerError() {
        protonDb.respond(DOTA_PATH, 403, "<html>cloudflare</html>");

        assertThatThrownBy(() -> client.getProtonDbSummary(570))
                .isInstanceOf(ProtonDbException.class)
                .hasMessageContaining("403");
    }

    @Test
    void throwsProtonDbExceptionWhenUnreachable() {
        var offline = new ProtonDbClient(Fixtures.objectMapper(), StubHttpServer.unreachableBaseUrl());

        assertThatThrownBy(() -> offline.getProtonDbSummary(570))
                .isInstanceOf(ProtonDbException.class)
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    void failsOnMalformedBody() {
        protonDb.respond(DOTA_PATH, 200, "not json");

        // Currently a raw Jackson exception, not ProtonDbException. Tighten this once parse errors are wrapped.
        assertThatThrownBy(() -> client.getProtonDbSummary(570)).isInstanceOf(RuntimeException.class);
    }
}
