package com.example.TeamGen;

import com.example.TeamGen.LobbyService.GameConfig;
import com.example.TeamGen.LobbyService.Lobby;
import com.example.TeamGen.LobbyService.LobbyMember;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LobbyServiceTest {

    private static LobbyMember player(String puuid) {
        return new LobbyMember(puuid, 1L, false, false);
    }

    private static List<String> puuids(Lobby lobby) {
        return LobbyService.collectPlayers(lobby).stream().map(LobbyMember::puuid).toList();
    }

    @Test
    void normalLobbyUsesMembers() {
        Lobby lobby = new Lobby(new GameConfig(List.of(), List.of()), List.of(player("a"), player("b")));
        assertEquals(List.of("a", "b"), puuids(lobby));
    }

    @Test
    void customLobbyListsTeam1ThenTeam2WithoutDuplicates() {
        Lobby lobby = new Lobby(
                new GameConfig(List.of(player("a"), player("b")), List.of(player("c"))),
                List.of(player("c"), player("a"), player("b"), player("d")));
        assertEquals(List.of("a", "b", "c", "d"), puuids(lobby));
    }

    @Test
    void botsSpectatorsAndEmptyEntriesAreSkipped() {
        Lobby lobby = new Lobby(null, java.util.Arrays.asList(
                player("a"),
                new LobbyMember("bot", 2L, true, false),
                new LobbyMember("zuschauer", 3L, false, true),
                new LobbyMember("", 4L, false, false),
                new LobbyMember(null, 5L, false, false),
                null,
                new LobbyMember("b", 6L, null, null)));
        assertEquals(List.of("a", "b"), puuids(lobby));
    }

    @Test
    void emptyLobby() {
        assertTrue(LobbyService.collectPlayers(new Lobby(null, null)).isEmpty());
    }

    @Test
    void formatsRiotId() {
        assertEquals("Matze#DGRD", LobbyService.formatRiotId("Matze", "DGRD"));
        assertEquals("Matze", LobbyService.formatRiotId(" Matze ", ""));
        assertNull(LobbyService.formatRiotId("", "DGRD"));
        assertNull(LobbyService.formatRiotId(null, null));
    }
}
