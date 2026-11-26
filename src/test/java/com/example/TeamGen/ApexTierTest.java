package com.example.TeamGen;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ApexTierTest {

    private static Profile profil(String name, int masterLp) {
        return profil(name, masterLp, 10);
    }

    private static Profile profil(String name, int masterLp, int games) {
        Profile p = new Profile(name);
        p.restoreStats(games, 0, Rank.MASTER_ELO + masterLp);
        return p;
    }

    private static String tier(Profile p) { return p.getRank().tier(); }

    @Test
    void platz1WirdChallengerPlatz2Und3Grandmaster() {
        Profile a = profil("A", 300), b = profil("B", 200), c = profil("C", 150), d = profil("D", 120);
        ProfileService.assignApexTiers(List.of(d, b, a, c));
        assertEquals("Challenger", tier(a));
        assertEquals("Grandmaster", tier(b));
        assertEquals("Grandmaster", tier(c));
        assertEquals("Master", tier(d));      // Platz 4 bleibt Master, egal wie viele LP
        assertEquals(300, a.getRank().lp());
        assertEquals("Challenger 300 LP", a.getRank().getLabel());
    }

    @Test
    void mindestLpWerdenEingehalten() {
        Profile a = profil("A", 99), b = profil("B", 49), c = profil("C", -10);
        ProfileService.assignApexTiers(List.of(a, b, c));
        assertEquals("Grandmaster", tier(a));   // Platz 1 mit < 100 LP: kein Challenger, aber Grandmaster
        assertEquals("Master", tier(b));        // < 50 LP: kein Grandmaster
        assertEquals("Diamond", tier(c));       // unter Master gar nicht betroffen
    }

    @Test
    void genau100Und50LpReichen() {
        Profile a = profil("A", 100), b = profil("B", 50);
        ProfileService.assignApexTiers(List.of(a, b));
        assertEquals("Challenger", tier(a));
        assertEquals("Grandmaster", tier(b));
    }

    @Test
    void gleichstandEntscheidetMehrSpieleDannName() {
        Profile wenig = profil("Anna", 200, 10), viel = profil("Zoe", 200, 50), name = profil("Bert", 200, 10);
        ProfileService.assignApexTiers(List.of(wenig, viel, name));
        assertEquals("Challenger", tier(viel));
        assertEquals("Grandmaster", tier(wenig));
        assertEquals("Grandmaster", tier(name));
    }

    @Test
    void neuVergabeEntferntAltenApexRang() {
        Profile a = profil("A", 200), b = profil("B", 100);
        ProfileService.assignApexTiers(List.of(a, b));
        assertEquals("Challenger", tier(a));
        b.restoreStats(10, 0, Rank.MASTER_ELO + 400);
        ProfileService.assignApexTiers(List.of(a, b));
        assertEquals("Challenger", tier(b));
        assertEquals("Grandmaster", tier(a));
    }
}
