package com.example.TeamGen;

import com.example.TeamGen.ProfileService.LobbyPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Abgleich der Lobby-Spieler mit den Profilen über die PUUID. Läuft auf einer eigenen In-Memory-Datenbank. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:profilesync;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class ProfileSyncTest {

    @Autowired ProfileService profileService;
    @Autowired ProfileRepository repository;
    @Autowired TestModeService testModeService;

    @AfterEach
    void cleanUp() {
        testModeService.deactivate();
        repository.deleteAll();
    }

    private List<String> sync(String puuid, String riotId) {
        return profileService.syncLobbyPlayers(List.of(new LobbyPlayer(puuid, riotId)));
    }

    private Profile withStats(String name, String puuid, int wins, int losses) {
        Profile p = new Profile(name, puuid);
        p.restoreStats(wins, losses, Rank.START_ELO);
        return repository.save(p);
    }

    @Test
    void newPlayerGetsProfileWithPuuid() {
        assertEquals(List.of("Matze#DGRD"), sync("puuid-1", "Matze#DGRD"));
        assertEquals("puuid-1", repository.findByNameKey("matze#dgrd").orElseThrow().getPuuid());
    }

    @Test
    void existingProfileWithSameNameGetsPuuid() {
        withStats("matze#dgrd", null, 3, 1);
        assertEquals(List.of("Matze#DGRD"), sync("puuid-1", "Matze#DGRD"));

        assertEquals(1, repository.count());
        Profile p = repository.findByPuuid("puuid-1").orElseThrow();
        assertEquals("Matze#DGRD", p.getName());
        assertEquals(3, p.getWins());
    }

    @Test
    void renamedPlayerKeepsStats() {
        withStats("Matze#DGRD", "puuid-1", 5, 2);
        assertEquals(List.of("Matthias#EUW"), sync("puuid-1", "Matthias#EUW"));

        assertEquals(1, repository.count());
        Profile p = repository.findByPuuid("puuid-1").orElseThrow();
        assertEquals("Matthias#EUW", p.getName());
        assertEquals(5, p.getWins());
        assertEquals(2, p.getLosses());
        assertTrue(repository.findByNameKey("matze#dgrd").isEmpty());
    }

    @Test
    void renameOntoHandTypedProfileOnlyRenamesNeverMerges() {
        withStats("Matze#DGRD", "puuid-1", 5, 2);
        Profile handTyped = withStats("Matthias#EUW", null, 1, 3);   // vorher von Hand eingetippt

        assertEquals(List.of("Matthias#EUW"), sync("puuid-1", "Matthias#EUW"));

        // Der Account hat nur seinen Namen geändert, die Statistik ist unverändert
        assertEquals(2, repository.count());
        Profile p = repository.findByPuuid("puuid-1").orElseThrow();
        assertEquals("Matthias#EUW", p.getName());
        assertEquals(5, p.getWins());
        assertEquals(2, p.getLosses());

        // Das handgetippte Profil bleibt mit eigener Statistik erhalten, nur unter einem anderen Namen
        Profile aside = repository.findById(handTyped.getId()).orElseThrow();
        assertEquals("Matthias#EUW (manuell " + handTyped.getId() + ")", aside.getName());
        assertEquals(1, aside.getWins());
        assertEquals(3, aside.getLosses());
        assertNull(aside.getPuuid());
    }

    @Test
    void renameWorksInTestModeAndSurvivesItsEnd() {
        Profile p = withStats("Matze#DGRD", "puuid-1", 5, 2);
        testModeService.activate();

        assertEquals(List.of("Matthias#EUW"), sync("puuid-1", "Matthias#EUW"));
        testModeService.deactivate();

        // Die Riot-ID ist echt und bleibt; das Profil wird nicht gelöscht, weil es vor dem Testmodus existierte
        Profile after = repository.findById(p.getId()).orElseThrow();
        assertEquals("Matthias#EUW", after.getName());
        assertEquals(5, after.getWins());
        assertEquals(1, repository.count());
    }

    @Test
    void nameTakenOverByOtherAccountMovesOldOwnerAside() {
        withStats("Matze#DGRD", "puuid-alt", 4, 0);   // hat sich inzwischen umbenannt

        assertEquals(List.of("Matze#DGRD"), sync("puuid-neu", "Matze#DGRD"));

        assertEquals(2, repository.count());
        assertEquals("puuid-neu", repository.findByNameKey("matze#dgrd").orElseThrow().getPuuid());
        Profile old = repository.findByPuuid("puuid-alt").orElseThrow();
        assertNotEquals("Matze#DGRD", old.getName());
        assertEquals(4, old.getWins());

        // Taucht der alte Account mit neuem Namen auf, bekommt er ihn
        assertEquals(List.of("Neu#123"), sync("puuid-alt", "Neu#123"));
        assertEquals(4, repository.findByNameKey("neu#123").orElseThrow().getWins());
    }

    @Test
    void capitalizationChangeIsAdopted() {
        withStats("Matze#DGRD", "puuid-1", 1, 0);
        assertEquals(List.of("MATZE#dgrd"), sync("puuid-1", "MATZE#dgrd"));
        assertEquals(1, repository.count());
    }

    @Test
    void profilesEndpointDoesNotExposePuuid() throws Exception {
        sync("puuid-1", "Matze#DGRD");
        String json = new tools.jackson.databind.json.JsonMapper().writeValueAsString(profileService.findAll());
        assertFalse(json.contains("puuid"));
    }
}
