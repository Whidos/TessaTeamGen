package com.example.TeamGen;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.*;

/**
 * Setzt beim Start den {@code matchKey} für Einträge, die vor dieser Spalte gespeichert wurden:
 * <ul>
 *     <li>nachgetragene Spiele: aus der Spiel-ID des Clients</li>
 *     <li>live gewertete Spiele: Die Einträge eines Spiels werden direkt nacheinander gespeichert. Ein neues Spiel
 *         beginnt, wenn zwischen zwei Einträgen mehr als {@link #MAX_GAP} liegt, ein Spieler sich wiederholt
 *         oder schon 10 Spieler zusammen sind.</li>
 * </ul>
 * Danach hat jeder Eintrag einen {@code matchKey}; beim nächsten Start gibt es nichts mehr zu tun.
 */
@Component
public class MatchKeyBackfill implements ApplicationRunner {

    static final Duration MAX_GAP = Duration.ofSeconds(5);
    static final int PLAYERS_PER_GAME = 10;

    private final MatchParticipationRepository participations;

    public MatchKeyBackfill(MatchParticipationRepository participations) {
        this.participations = participations;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<MatchParticipation> missing = participations.findByMatchKeyIsNullOrderByIdAsc();
        group(missing).forEach(MatchParticipation::assignMatchKey);
    }

    /** Eintrag → matchKey. Die Einträge müssen nach ID (= Speicherreihenfolge) sortiert sein. */
    static Map<MatchParticipation, String> group(List<MatchParticipation> rows) {
        Map<MatchParticipation, String> keys = new IdentityHashMap<>();
        MatchParticipation previous = null;
        Set<Long> playersInGame = new HashSet<>();
        String current = null;
        for (MatchParticipation m : rows) {
            if (m.getGameId() != null) {
                keys.put(m, MatchParticipation.lcuMatchKey(m.getGameId()));
                continue;
            }
            boolean newGame = current == null
                    || Duration.between(previous.getPlayedAt(), m.getPlayedAt()).abs().compareTo(MAX_GAP) > 0
                    || previous.isTestMode() != m.isTestMode()
                    || playersInGame.contains(m.getProfileId())
                    || playersInGame.size() >= PLAYERS_PER_GAME;
            if (newGame) {
                current = MatchParticipation.appMatchKey(UUID.randomUUID().toString());
                playersInGame.clear();
            }
            playersInGame.add(m.getProfileId());
            keys.put(m, current);
            previous = m;
        }
        return keys;
    }
}
