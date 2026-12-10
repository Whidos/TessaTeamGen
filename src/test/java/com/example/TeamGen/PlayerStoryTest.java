package com.example.TeamGen;

import com.example.TeamGen.ProfileService.PlayerStory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Form, Serie und Bewegung seit dem letzten Spieleabend im Leaderboard. Eigene In-Memory-Datenbank. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:playerstory;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class PlayerStoryTest {

    @Autowired ProfileService profileService;
    @Autowired ProfileRepository repository;
    @Autowired MatchParticipationRepository participations;
    @Autowired TestModeService testModeService;

    private static final List<String> BLUE = List.of("A", "B", "C", "D", "E");
    private static final List<String> RED = List.of("F", "G", "H", "I", "J");

    @AfterEach
    void cleanUp() {
        testModeService.deactivate();
        participations.deleteAll();
        repository.deleteAll();
    }

    private Profile profile(String name) {
        return profileService.findAll().stream().filter(p -> p.getName().equals(name)).findFirst().orElseThrow();
    }

    private PlayerStory story(String name) {
        return profile(name).getStory();
    }

    /** Schiebt alle bisher gespeicherten Spiele um {@code ago} in die Vergangenheit (= früherer Abend). */
    private void moveAllGamesBack(Duration ago) {
        for (MatchParticipation m : participations.findAll()) {
            ReflectionTestUtils.setField(m, "playedAt", m.getPlayedAt().minus(ago));
            participations.save(m);
        }
    }

    @Test
    void formAndStreaks() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        for (int i = 0; i < 3; i++) profileService.recordResult(BLUE, RED, Side.BLUE);

        assertEquals("WWW", story("A").form());
        assertEquals(3, story("A").streak());
        assertEquals("LLL", story("F").form());
        assertEquals(-3, story("F").streak());

        profileService.recordResult(BLUE, RED, Side.RED);
        assertEquals("WWWL", story("A").form());
        assertEquals(-1, story("A").streak());
        assertEquals(1, story("F").streak());
    }

    @Test
    void formShowsOnlyTheLastFiveGames() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        for (int i = 0; i < 6; i++) profileService.recordResult(BLUE, RED, Side.BLUE);
        profileService.recordResult(BLUE, RED, Side.RED);

        assertEquals("WWWWL", story("A").form());
    }

    @Test
    void movementSinceTheStartOfTheLastNight() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        // Früherer Abend: Blau gewinnt, A–E stehen danach auf den Plätzen 1–5
        profileService.recordResult(BLUE, RED, Side.BLUE);
        moveAllGamesBack(Duration.ofDays(2));
        int eloFBefore = profile("F").getElo();

        // Letzter Abend: Rot gewinnt als Außenseiter und zieht vorbei
        profileService.recordResult(BLUE, RED, Side.RED);

        PlayerStory f = story("F");
        assertTrue(f.placeDelta() > 0, "F klettert");
        assertEquals(profile("F").getElo() - eloFBefore, f.lpDelta());
        assertEquals(1, f.nightGames());
        assertFalse(f.newTonight());

        PlayerStory a = story("A");
        assertTrue(a.placeDelta() < 0, "A fällt zurück");
        assertNotNull(f.nightStart());
        assertEquals(f.nightStart(), a.nightStart());
    }

    @Test
    void firstNightMakesEveryoneNew() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        profileService.recordResult(BLUE, RED, Side.BLUE);

        PlayerStory a = story("A");
        assertTrue(a.newTonight());
        assertNull(a.placeDelta());
        assertEquals(profile("A").getElo() - Rank.START_ELO, a.lpDelta());
    }

    @Test
    void playersWhoSatOutCanStillLosePlaces() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K"));
        profileService.recordResult(List.of("K"), List.of("A"), Side.BLUE);   // K vorn
        moveAllGamesBack(Duration.ofDays(2));

        profileService.recordResult(BLUE, RED, Side.BLUE);   // K spielt nicht mit, Blau zieht vorbei
        PlayerStory k = story("K");
        assertEquals(0, k.nightGames());
        assertEquals(0, k.lpDelta());
        assertNotNull(k.placeDelta());
        assertTrue(k.placeDelta() < 0, "K verliert Plätze, ohne zu spielen");
    }

    @Test
    void movementIsUnknownWhenAGameOfTheNightHasNoLpChange() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        profileService.recordResult(BLUE, RED, Side.BLUE);
        // Aus dem Matchverlauf nachgetragen: keine LP-Änderung bekannt
        long a = profile("A").getId();
        participations.save(new MatchParticipation(a, Role.TOP, Side.BLUE, true, false, Instant.now(), 4711L));

        PlayerStory story = story("A");
        assertNull(story.lpDelta());
        assertNull(story.placeDelta());
        assertFalse(story.newTonight());
        assertEquals("WW", story.form());
    }

    @Test
    void gapOfSixHoursStartsANewNight() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        profileService.recordResult(BLUE, RED, Side.BLUE);
        moveAllGamesBack(ProfileService.NIGHT_GAP);
        profileService.recordResult(BLUE, RED, Side.BLUE);

        assertEquals(1, story("A").nightGames());
    }

    @Test
    void lessThanSixHoursIsTheSameNight() {
        profileService.ensureProfiles(List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J"));
        profileService.recordResult(BLUE, RED, Side.BLUE);
        moveAllGamesBack(ProfileService.NIGHT_GAP.minusMinutes(1));
        profileService.recordResult(BLUE, RED, Side.BLUE);

        assertEquals(2, story("A").nightGames());
    }
}
