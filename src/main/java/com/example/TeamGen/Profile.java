package com.example.TeamGen;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import java.time.Instant;

@Entity
@Table(name = "profile")
public class Profile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Anzeigename. Bei Profilen mit PUUID die aktuelle Riot-ID, die beim Lobby-Import nachgeführt wird. */
    @Column(nullable = false)
    private String name;

    /**
     * Feste Account-ID von Riot. Ändert sich nie, auch nicht bei einer Namensänderung.
     * Nur gesetzt, wenn der Spieler einmal über den Lobby-Import kam; von Hand eingetippte Profile haben keine.
     */
    @Column(unique = true)
    private String puuid;

    /** Normalisierter Name (klein geschrieben) – sorgt dafür, dass "Tessa" und "tessa" dasselbe Profil sind. */
    @Column(nullable = false, unique = true)
    private String nameKey;

    @Column(nullable = false)
    private Instant createdAt;

    @ColumnDefault("0")
    @Column(nullable = false)
    private int wins;

    @ColumnDefault("0")
    @Column(nullable = false)
    private int losses;

    /** Elo in LP gerechnet (0 = Iron IV 0 LP), siehe {@link Rank}. Bestehende Profile starten in Gold IV (= Rank.START_ELO). */
    @ColumnDefault("1200")
    @Column(nullable = false)
    private int elo = Rank.START_ELO;

    /** Von {@link ProfileService#assignApexTiers} gesetzt; nicht in der Datenbank. */
    @Transient
    private String apexTier;

    protected Profile() {
        // für JPA
    }

    public Profile(String name) {
        this(name, null);
    }

    public Profile(String name, String puuid) {
        this.name = name;
        this.nameKey = keyOf(name);
        this.puuid = puuid;
        this.createdAt = Instant.now();
    }

    public static String keyOf(String name) {
        return name.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public Instant getCreatedAt() { return createdAt; }
    public int getWins() { return wins; }
    public int getLosses() { return losses; }
    public int getElo() { return elo; }
    public Rank getRank() {
        Rank rank = Rank.of(elo);
        return apexTier != null ? rank.asApex(apexTier) : rank;
    }

    /** Grandmaster/Challenger oder {@code null}. Hängt von der Platzierung ab, wird daher nicht gespeichert. */
    void setApexTier(String apexTier) { this.apexTier = apexTier; }
    public int getGamesPlayed() { return wins + losses; }

    /** Noch ausstehende Placement-Spiele (0 = Placements abgeschlossen). */
    public int getPlacementGamesLeft() {
        return Math.max(0, Elo.PLACEMENT_GAMES - getGamesPlayed());
    }

    /** Nur intern für den Abgleich; wird nicht ans Frontend ausgeliefert. */
    @JsonIgnore
    public String getPuuid() { return puuid; }

    public boolean isInPlacements() { return getPlacementGamesLeft() > 0; }

    @JsonIgnore
    public String getPuuid() { return puuid; }
    /** Zählt einen Sieg und gibt die tatsächliche LP-Änderung zurück. In den Placements doppelt. */
    public int recordWin(int lp) {
        int gain = isInPlacements() ? lp * Elo.PLACEMENT_WIN_MULTIPLIER : lp;
        wins++;
        elo += gain;
        return gain;
    }

    /**
     * Zählt eine Niederlage und gibt die tatsächliche LP-Änderung zurück.
     * In den Placements gehen keine LP verloren; unter Iron IV 0 LP geht es nie.
     */
    public int recordLoss(int lp) {
        boolean placement = isInPlacements();
        losses++;
        if (placement) return 0;
        int before = elo;
        elo = Math.max(0, elo - lp);
        return elo - before;
    }

    /** Neuer Anzeigename, z. B. nach einer Änderung der Riot-ID. Statistik bleibt erhalten. */
    public void rename(String newName) {
        this.name = newName;
        this.nameKey = keyOf(newName);
    }

    public void linkPuuid(String puuid) {
        this.puuid = puuid;
    }

    /** Übernimmt Siege und Niederlagen eines anderen Profils desselben Spielers. */
    public void absorb(Profile other) {
        this.wins += other.wins;
        this.losses += other.losses;
        if (other.createdAt != null && other.createdAt.isBefore(this.createdAt)) {
            this.createdAt = other.createdAt;
        }
    }

    /** Setzt die Statistik auf einen früheren Stand zurück (Beenden des Testmodus). */
    public void restoreStats(int wins, int losses, int elo) {
        this.wins = wins;
        this.losses = losses;
        this.elo = elo;
    }
}
