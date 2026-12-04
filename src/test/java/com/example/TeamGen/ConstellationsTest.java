package com.example.TeamGen;

import com.example.TeamGen.ProfileService.Constellations;
import com.example.TeamGen.ProfileService.OpponentStats;
import com.example.TeamGen.ProfileService.RoleDuel;
import com.example.TeamGen.ProfileService.TeammateStats;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Mit- und Gegenspieler auf der Spielerkarte. Läuft auf einer eigenen In-Memory-Datenbank. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:constellations;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class ConstellationsTest {

    @Autowired ProfileService profileService;
    @Autowired ProfileRepository repository;
    @Autowired MatchParticipationRepository participations;
    @Autowired TestModeService testModeService;

    @AfterEach
    void cleanUp() {
        testModeService.deactivate();
        participations.deleteAll();
        repository.deleteAll();
    }

    private long id(String name) {
        return repository.findByNameKey(Profile.keyOf(name)).orElseThrow().getId();
    }

    private Constellations of(String name) {
        return profileService.constellationsOf(id(name)).orElseThrow();
    }

    private static TeammateStats mate(Constellations c, String name) {
        return c.teammates().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    private static OpponentStats opp(Constellations c, String name) {
        return c.opponents().stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void teammatesOpponentsAndLaneDuels() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        // Reihenfolge = Rolle: Top, Jungle, Mid, ADC, Support
        profileService.recordResult(List.of("A", "B", "C", "D", "E"), List.of("F", "G", "H", "I", "J"), Side.BLUE);
        // A wieder Top, jetzt mit F gegen B (B Top)
        profileService.recordResult(List.of("A", "F", "C", "D", "E"), List.of("B", "G", "H", "I", "J"), Side.RED);

        Constellations a = of("A");
        assertEquals(2, a.trackedGames());
        assertEquals(new TeammateStats(id("C"), "C", 1, 1), mate(a, "C"));
        assertEquals(new TeammateStats(id("B"), "B", 1, 0), mate(a, "B"));
        assertEquals(new TeammateStats(id("F"), "F", 0, 1), mate(a, "F"));

        OpponentStats f = opp(a, "F");
        assertEquals(1, f.wins());
        assertEquals(0, f.losses());
        assertEquals(List.of(new RoleDuel("TOP", 1, 0)), f.duels());   // Spiel 1: A Top gegen F Top

        OpponentStats b = opp(a, "B");
        assertEquals(List.of(new RoleDuel("TOP", 0, 1)), b.duels());   // Spiel 2: A Top gegen B Top

        OpponentStats g = opp(a, "G");
        assertEquals(2, g.wins() + g.losses());
        assertTrue(g.duels().isEmpty(), "A war nie Jungle");

        // Sortiert nach Anzahl Spiele: C, D, E (je 2) vor B und F (je 1)
        assertEquals(List.of("C", "D", "E", "B", "F"), a.teammates().stream().map(TeammateStats::name).toList());
    }

    @Test
    void importedGamesCountAsOneGame() {
        profileService.ensureProfiles(List.of("A", "B"));
        Instant t = Instant.parse("2026-11-30T19:00:00Z");
        participations.save(new MatchParticipation(id("A"), Role.MID, Side.BLUE, true, false, t, 42L));
        participations.save(new MatchParticipation(id("B"), Role.MID, Side.RED, false, false, t, 42L));

        OpponentStats b = opp(of("A"), "B");
        assertEquals(List.of(new RoleDuel("MID", 1, 0)), b.duels());
        assertTrue(of("A").teammates().isEmpty());
    }

    @Test
    void unknownProfile() {
        assertTrue(profileService.constellationsOf(999_999).isEmpty());
    }
}
