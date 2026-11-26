package com.example.TeamGen;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import java.time.Instant;

@Entity
@Table(name = "profile")
public class Profile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Anzeigename so, wie er beim ersten Mal eingegeben wurde. */
    @Column(nullable = false)
    private String name;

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
        this.name = name;
        this.nameKey = keyOf(name);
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

    public void recordWin() { wins++; }
    public void recordLoss() { losses++; }

    /** Setzt die Statistik auf einen früheren Stand zurück (Beenden des Testmodus). */
    public void restoreStats(int wins, int losses) {
        this.wins = wins;
        this.losses = losses;
    }
}
