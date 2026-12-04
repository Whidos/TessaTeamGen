package com.example.TeamGen;

import com.example.TeamGen.ProfileService.PlayerStats;
import com.example.TeamGen.ProfileService.SplitStats;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Statistik pro Rolle/Seite für die Spielerkarte. Läuft auf einer eigenen In-Memory-Datenbank. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:playerstats;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class PlayerStatsTest {

    @Autowired ProfileService profileService;
    @Autowired ProfileRepository repository;
    @Autowired MatchParticipationRepository participations;
    @Autowired TestModeService testModeService;

    // Reihenfolge = Rolle: Top, Jungle, Mid, ADC, Support
    static final List<String> BLUE = List.of("A", "B", "C", "D", "E");
    static final List<String> RED = List.of("F", "G", "H", "I", "Player 10");

    @AfterEach
    void cleanUp() {
        testModeService.deactivate();
        participations.deleteAll();
        repository.deleteAll();
    }

    private PlayerStats statsOf(String name) {
        long id = repository.findByNameKey(Profile.keyOf(name)).orElseThrow().getId();
        return profileService.statsOf(id).orElseThrow();
    }

    private static SplitStats split(List<SplitStats> list, String key) {
        return list.stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void recordsRoleAndSidePerPlayer() {
        profileService.ensureProfiles(BLUE);
        profileService.ensureProfiles(RED);

        profileService.recordResult(BLUE, RED, Side.BLUE);
        // A spielt jetzt Support auf Red und verliert
        profileService.recordResult(List.of("F", "G", "H", "I", "J"), List.of("B", "C", "D", "E", "A"), Side.BLUE);

        PlayerStats a = statsOf("A");
        assertEquals(2, a.trackedGames());
        assertEquals(new SplitStats("TOP", 1, 0), split(a.roles(), "TOP"));
        assertEquals(new SplitStats("SUPPORT", 0, 1), split(a.roles(), "SUPPORT"));
        assertEquals(new SplitStats("MID", 0, 0), split(a.roles(), "MID"));
        assertEquals(new SplitStats("BLUE", 1, 0), split(a.sides(), "BLUE"));
        assertEquals(new SplitStats("RED", 0, 1), split(a.sides(), "RED"));

        PlayerStats i = statsOf("I");
        assertEquals(new SplitStats("ADC", 1, 1), split(i.roles(), "ADC"));
    }

    @Test
    void placeholdersAreNotRecorded() {
        profileService.ensureProfiles(BLUE);
        profileService.ensureProfiles(RED);
        profileService.recordResult(BLUE, RED, Side.RED);
        assertEquals(9, participations.count());
    }

    @Test
    void teamsWithoutFiveSlotsHaveNoRole() {
        profileService.ensureProfiles(List.of("A", "B"));
        profileService.recordResult(List.of("A"), List.of("B"), Side.BLUE);

        PlayerStats a = statsOf("A");
        assertEquals(1, a.trackedGames());
        assertTrue(a.roles().stream().allMatch(s -> s.games() == 0));
        assertEquals(new SplitStats("BLUE", 1, 0), split(a.sides(), "BLUE"));
    }

    @Test
    void testModeGamesAreDiscardedOnExit() {
        profileService.ensureProfiles(BLUE);
        profileService.ensureProfiles(RED);
        profileService.recordResult(BLUE, RED, Side.BLUE);

        testModeService.activate();
        profileService.ensureProfiles(List.of("Neu"));
        profileService.recordResult(List.of("Neu", "B", "C", "D", "E"), RED, Side.RED);
        assertEquals(2, statsOf("B").trackedGames());
        testModeService.deactivate();

        assertEquals(1, statsOf("B").trackedGames());
        assertEquals(9, participations.count());
        assertTrue(repository.findByNameKey("neu").isEmpty());
    }

    @Test
    void unknownProfileHasNoStats() {
        assertTrue(profileService.statsOf(999_999).isEmpty());
    }
}
