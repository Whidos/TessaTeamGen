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

    /** Nur intern für den Abgleich; wird nicht ans Frontend ausgeliefert. */
    @JsonIgnore
    public String getPuuid() { return puuid; }

    public void recordWin() { wins++; }
    public void recordLoss() { losses++; }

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
    public void restoreStats(int wins, int losses) {
        this.wins = wins;
        this.losses = losses;
    }
}
