package com.example.TeamGen;

import com.example.TeamGen.LcuClient.LcuException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Liest die Spieler der aktuellen Lobby aus dem League-Client und gleicht sie über die PUUID mit den Profilen ab. */
@Service
public class LobbyService {

    // Nur die Felder, die gebraucht werden. Der Client liefert viel mehr, und das Format kann sich mit Patches ändern.

    @JsonIgnoreProperties(ignoreUnknown = true)
    record LobbyMember(String puuid,
                       Long summonerId,
                       @JsonProperty("isBot") Boolean bot,
                       @JsonProperty("isSpectator") Boolean spectator) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GameConfig(List<LobbyMember> customTeam100, List<LobbyMember> customTeam200) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Lobby(GameConfig gameConfig, List<LobbyMember> members) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Summoner(String gameName, String tagLine) {}

    private final LcuClient lcu;
    private final ProfileService profileService;

    public LobbyService(LcuClient lcu, ProfileService profileService) {
        this.lcu = lcu;
        this.profileService = profileService;
    }

    /**
     * Namen der Lobby-Spieler, wie ihre Profile jetzt heißen. Profile werden dabei über die PUUID
     * angelegt bzw. nach einer Änderung der Riot-ID umbenannt (siehe {@link ProfileService#syncLobbyPlayers}).
     */
    public List<String> currentLobbyPlayers() {
        Lobby lobby;
        try {
            lobby = lcu.get(Lobby.class, "/lol-lobby/v2/lobby");
        } catch (LcuException e) {
            if (e.reason() == LcuException.Reason.NOT_FOUND) throw notInLobby(e);
            throw e;
        }
        if (lobby == null) throw notInLobby(null);

        // Erst alle Namen beim Client abfragen, dann in einer einzigen Transaktion abgleichen
        List<ProfileService.LobbyPlayer> players = new ArrayList<>();
        for (LobbyMember member : collectPlayers(lobby)) {
            players.add(new ProfileService.LobbyPlayer(member.puuid(), riotIdOf(member)));
        }
        return profileService.syncLobbyPlayers(players);
    }

    /**
     * Alle echten Spieler der Lobby, ohne Bots und Zuschauer, jeder nur einmal.
     * Bei Custom-Lobbys zuerst Team 1, dann Team 2, danach alle übrigen Mitglieder.
     */
    static List<LobbyMember> collectPlayers(Lobby lobby) {
        Map<String, LobbyMember> byPuuid = new LinkedHashMap<>();
        GameConfig config = lobby.gameConfig();
        if (config != null) {
            addPlayers(byPuuid, config.customTeam100());
            addPlayers(byPuuid, config.customTeam200());
        }
        addPlayers(byPuuid, lobby.members());
        return new ArrayList<>(byPuuid.values());
    }

    private static void addPlayers(Map<String, LobbyMember> byPuuid, List<LobbyMember> members) {
        if (members == null) return;
        for (LobbyMember m : members) {
            if (m == null || m.puuid() == null || m.puuid().isBlank()) continue;
            if (Boolean.TRUE.equals(m.bot()) || Boolean.TRUE.equals(m.spectator())) continue;
            byPuuid.putIfAbsent(m.puuid(), m);
        }
    }

    /** {@code Name#Tag}; ohne Tag nur der Name. {@code null}, wenn kein Name bekannt ist. */
    static String formatRiotId(String gameName, String tagLine) {
        if (gameName == null || gameName.isBlank()) return null;
        if (tagLine == null || tagLine.isBlank()) return gameName.trim();
        return gameName.trim() + "#" + tagLine.trim();
    }

    private String riotIdOf(LobbyMember member) {
        String riotId = lookupRiotId("/lol-summoner/v2/summoners/puuid/{puuid}", member.puuid());
        if (riotId == null && member.summonerId() != null) {
            // Ältere Schnittstelle als Rückfall, falls die PUUID-Abfrage nichts liefert
            riotId = lookupRiotId("/lol-summoner/v1/summoners/{id}", member.summonerId());
        }
        if (riotId == null) {
            throw new LcuException(LcuException.Reason.UNEXPECTED,
                    "Die Riot-ID eines Spielers konnte nicht ermittelt werden. Bitte erneut versuchen.");
        }
        return riotId;
    }

    private String lookupRiotId(String path, Object id) {
        try {
            Summoner s = lcu.get(Summoner.class, path, id);
            return s == null ? null : formatRiotId(s.gameName(), s.tagLine());
        } catch (LcuException e) {
            if (e.reason() == LcuException.Reason.NOT_FOUND) return null;
            throw e;
        }
    }

    private static LcuException notInLobby(Throwable cause) {
        return new LcuException(LcuException.Reason.NOT_IN_LOBBY,
                "Du bist gerade in keiner Lobby. Erstelle eine Lobby oder tritt einer bei.", cause);
    }
}
