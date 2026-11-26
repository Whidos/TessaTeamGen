package com.example.TeamGen;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Zustand des Testmodus. Existiert genau dann eine Zeile, ist der Testmodus aktiv.
 * Sie enthält den Stand aller Profile beim Start, damit er beim Beenden wiederhergestellt werden kann.
 * Liegt in der Datenbank, damit ein Server-Neustart während des Testmodus keine Testdaten dauerhaft macht.
 */
@Entity
@Table(name = "test_mode_state")
public class TestModeState {

    public static final long SINGLETON_ID = 1L;

    @Id
    private Long id = SINGLETON_ID;

    @Column(nullable = false)
    private Instant startedAt;

    /** Profil-ID → W/L/Elo zum Start des Testmodus. Profile, die hier fehlen, wurden im Testmodus angelegt. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "test_mode_snapshot", joinColumns = @JoinColumn(name = "state_id"))
    @MapKeyColumn(name = "profile_id")
    private Map<Long, Stats> snapshot = new HashMap<>();

    protected TestModeState() {
        // für JPA
    }

    public TestModeState(Map<Long, Stats> snapshot) {
        this.startedAt = Instant.now();
        this.snapshot = new HashMap<>(snapshot);
    }

    public Map<Long, Stats> getSnapshot() { return snapshot; }

    @Embeddable
    public static class Stats {
        private int wins;
        private int losses;
        /** Nullable, weil ein Snapshot von vor dem Elo-System keinen Wert hat. */
        private Integer elo;

        protected Stats() {
            // für JPA
        }

        public Stats(int wins, int losses, int elo) {
            this.wins = wins;
            this.losses = losses;
            this.elo = elo;
        }

        public int getWins() { return wins; }
        public int getLosses() { return losses; }
        public int getEloOr(int fallback) { return elo != null ? elo : fallback; }
    }
}
