package org.example.bench.runner;

import org.example.bench.model.Json;
import org.example.bench.model.RepetitionResult;
import org.example.bench.model.RequestCounts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CountCheckTest {

    private static final RequestCounts WARMUP = new RequestCounts(90_000, 44_500, 45_450, 12, 0, 0, 38, 0, 0);
    private static final RequestCounts CLEAN = new RequestCounts(90_000, 90_000, 0, 0, 0, 0, 0, 0, 0);

    @Test
    void countsExplainedByWarmupFailuresAreValidWithAWarning() {
        assertEquals(List.of(), CountCheck.unexplained(WARMUP, CLEAN, 134_550, 134_512, -1));
        String warning = CountCheck.warmupWarning(WARMUP);
        assertTrue(warning.startsWith("WARNING: warm-up: 45500 of 90000"), warning);
        assertTrue(warning.contains("connect timeouts 45450"), warning);
        assertNull(CountCheck.warmupWarning(CLEAN));
        assertNull(CountCheck.warmupWarning(RequestCounts.NONE));
    }

    @Test
    void countsOutsideWhatTheRequestStatesAllowAreInvalid() {
        var tooFew = CountCheck.unexplained(WARMUP, CLEAN, 100_000, 100_000, -1);
        assertTrue(tooFew.get(0).contains("sent 180000 (90000 warm-up + 90000 measured) but the server received 100000"), tooFew.get(0));
        assertEquals(1, CountCheck.unexplained(WARMUP, CLEAN, 150_000, 140_000, -1).size(), "more than could have arrived");
        assertEquals(1, CountCheck.unexplained(CLEAN, CLEAN, 180_000, 100_000, -1).size(), "mock below successful requests");
        assertEquals(1, CountCheck.unexplained(CLEAN, CLEAN, 180_000, 190_000, -1).size(), "mock above server");
        assertEquals(1, CountCheck.unexplained(CLEAN, CLEAN, 180_000, 180_000, 90_000).size(), "monitor");
        assertEquals(List.of(), CountCheck.unexplained(CLEAN, CLEAN, -1, -1, -1), "unknown counts are not checked");
    }

    @Test
    void resultsWithoutWarmupCountsStillLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("rep-1.json");
        Files.writeString(file, "{\"repetition\":1,\"valid\":true,\"totalSent\":5}");
        assertNull(Json.read(file, RepetitionResult.class).warmup());
        var now = new RepetitionResult(1, true, List.of(), 5, 5, 5, 1, List.of(), 0, -1, -1, -1, 2, WARMUP);
        Json.write(file, now);
        assertEquals(WARMUP, Json.read(file, RepetitionResult.class).warmup());
    }
}
