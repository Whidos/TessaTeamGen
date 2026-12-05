package com.example.TeamGen;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MatchKeyBackfillTest {

    private static MatchParticipation live(long profileId, Instant at, boolean testMode) {
        MatchParticipation m = new MatchParticipation(profileId, null, Side.BLUE, true, testMode, (String) null);
        ReflectionTestUtils.setField(m, "playedAt", at);
        return m;
    }

    private static final Instant T = Instant.parse("2026-12-04T18:00:00Z");

    @Test
    void consecutiveRowsOfOneResultFormOneGame() {
        List<MatchParticipation> rows = new ArrayList<>();
        for (long p = 1; p <= 10; p++) rows.add(live(p, T.plusMillis(p * 3), false));
        for (long p = 1; p <= 10; p++) rows.add(live(p, T.plusSeconds(1800).plusMillis(p), false));

        Map<MatchParticipation, String> keys = MatchKeyBackfill.group(rows);
        assertEquals(1, rows.subList(0, 10).stream().map(keys::get).distinct().count());
        assertEquals(1, rows.subList(10, 20).stream().map(keys::get).distinct().count());
        assertNotEquals(keys.get(rows.get(0)), keys.get(rows.get(10)));
        assertTrue(keys.get(rows.get(0)).startsWith("app:"));
    }

    @Test
    void simulatedGamesInTheSameSecondAreSplitByRepeatedPlayer() {
        List<MatchParticipation> rows = new ArrayList<>();
        for (int g = 0; g < 3; g++) for (long p = 1; p <= 4; p++) rows.add(live(p, T, true));   // 4 Profile, Rest Platzhalter

        Map<MatchParticipation, String> keys = MatchKeyBackfill.group(rows);
        assertEquals(3, keys.values().stream().distinct().count());
        assertEquals(keys.get(rows.get(0)), keys.get(rows.get(3)));
        assertNotEquals(keys.get(rows.get(3)), keys.get(rows.get(4)));
    }

    @Test
    void importedRowsUseTheGameId() {
        MatchParticipation m = new MatchParticipation(1L, Role.TOP, Side.RED, false, false, T, 8064723309L);
        ReflectionTestUtils.setField(m, "matchKey", null);
        assertEquals("lcu:8064723309", MatchKeyBackfill.group(List.of(m)).get(m));
    }
}
