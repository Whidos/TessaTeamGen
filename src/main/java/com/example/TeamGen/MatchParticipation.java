package com.example.TeamGen;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Ein gewertetes Spiel aus Sicht eines Spielers: Rolle, Seite und Ergebnis.
 * Grundlage für die Statistik pro Rolle/Seite und für Mit-/Gegenspieler auf der Spielerkarte. Spiele, die vor
 * dieser Tabelle gewertet wurden, zählen nur in W/L des Profils, bis sie aus dem Matchverlauf nachgetragen werden.
 */
@Entity
@Table(name = "match_participation", indexes = {
        @Index(columnList = "profileId"),
        @Index(columnList = "gameId"),
        @Index(columnList = "matchKey")
})
public class MatchParticipation {

    /** Kennung eines live in der App gewerteten Spiels. */
    static String appMatchKey(String uuid) { return "app:" + uuid; }

    /** Kennung eines aus dem Matchverlauf nachgetragenen Spiels. */
    static String lcuMatchKey(long gameId) { return "lcu:" + gameId; }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long profileId;

    /** {@code null}, wenn die Rolle nicht bekannt ist. */
    @Enumerated(EnumType.STRING)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Side side;

    @Column(nullable = false)
    private boolean win;

    /** Im Testmodus gewertet – wird beim Beenden des Testmodus gelöscht. */
    @Column(nullable = false)
    private boolean testMode;

    @Column(nullable = false)
    private Instant playedAt;

    /** Spiel-ID aus dem League-Client, nur bei aus dem Matchverlauf nachgetragenen Spielen. */
    private Long gameId;

    /**
     * Gleich für alle Spieler eines Spiels (siehe {@link #appMatchKey}, {@link #lcuMatchKey}).
     * Nur bei Einträgen von vor dieser Spalte kurz {@code null}, bis {@link MatchKeyBackfill} sie setzt.
     */
    @Column(length = 64)
    private String matchKey;

    /**
     * LP-Änderung des Spielers durch dieses Spiel. {@code null} bei nachgetragenen Spielen und bei allem,
     * was vor dieser Spalte gewertet wurde – dann ist die Bewegung im Leaderboard für diesen Abend unbekannt.
     */
    private Integer lpChange;

    protected MatchParticipation() {
        // für JPA
    }

    /** Ein in der App gewertetes Spiel ohne bekannte LP-Änderung. */
    public MatchParticipation(Long profileId, Role role, Side side, boolean win, boolean testMode, String matchKey) {
        this(profileId, role, side, win, testMode, Instant.now(), null, matchKey);
    }

    /** Ein gerade in der App gewertetes Spiel mit seiner LP-Änderung. */
    public MatchParticipation(Long profileId, Role role, Side side, boolean win, boolean testMode, String matchKey,
                              int lpChange) {
        this(profileId, role, side, win, testMode, Instant.now(), null, matchKey);
        this.lpChange = lpChange;
    }

    /** Ein aus dem Matchverlauf nachgetragenes Spiel. */
    public MatchParticipation(Long profileId, Role role, Side side, boolean win, boolean testMode,
                              Instant playedAt, long gameId) {
        this(profileId, role, side, win, testMode, playedAt, gameId, lcuMatchKey(gameId));
    }

    private MatchParticipation(Long profileId, Role role, Side side, boolean win, boolean testMode,
                               Instant playedAt, Long gameId, String matchKey) {
        this.profileId = profileId;
        this.role = role;
        this.side = side;
        this.win = win;
        this.testMode = testMode;
        this.playedAt = playedAt;
        this.gameId = gameId;
        this.matchKey = matchKey;
    }

    public Long getId() { return id; }
    public Long getProfileId() { return profileId; }
    public Role getRole() { return role; }
    public Side getSide() { return side; }
    public boolean isWin() { return win; }
    public boolean isTestMode() { return testMode; }
    public Instant getPlayedAt() { return playedAt; }
    public Long getGameId() { return gameId; }
    public String getMatchKey() { return matchKey; }
    public Integer getLpChange() { return lpChange; }

    void assignMatchKey(String matchKey) { this.matchKey = matchKey; }
}
