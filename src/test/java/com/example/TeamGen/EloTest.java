package com.example.TeamGen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EloTest {

    /** Profil mit abgeschlossenen Placements. */
    private static Profile gerankt(int elo) {
        Profile p = new Profile("Test");
        p.restoreStats(Elo.PLACEMENT_GAMES, 0, elo);
        return p;
    }

    @Test
    void gleichStarkeTeamsGeben30Lp() {
        assertEquals(30, Elo.change(1200, 1200));
    }

    @Test
    void siegGegenStaerkeresTeamBringtMehr() {
        int gegenStaerker = Elo.change(1200, 1400);
        int gegenSchwaecher = Elo.change(1400, 1200);
        assertTrue(gegenStaerker > 30, "gegen stärker: " + gegenStaerker);
        assertTrue(gegenSchwaecher < 30, "gegen schwächer: " + gegenSchwaecher);
        assertEquals(60, gegenStaerker + gegenSchwaecher);   // symmetrisch um 30
    }

    @Test
    void aenderungIstBegrenzt() {
        assertEquals(Elo.MAX_CHANGE, Elo.change(0, 2800));
        assertEquals(Elo.MIN_CHANGE, Elo.change(2800, 0));
    }

    @Test
    void niederlageGehtNichtUnterIronIV0() {
        Profile p = gerankt(10);
        assertEquals(-10, p.recordLoss(30));
        assertEquals(0, p.getElo());
        assertEquals(1, p.getLosses());
    }

    @Test
    void neuesProfilStartetInGoldIVMitPlacements() {
        Profile p = new Profile("Neu");
        assertEquals(new Rank("Gold", "IV", 0), p.getRank());
        assertEquals(5, p.getPlacementGamesLeft());
    }

    @Test
    void placementSiegGibtDoppelteLp() {
        Profile p = new Profile("Neu");
        assertEquals(60, p.recordWin(30));
        assertEquals(1260, p.getElo());
    }

    @Test
    void placementNiederlageKostetKeineLpZaehltAberAlsSpiel() {
        Profile p = new Profile("Neu");
        assertEquals(0, p.recordLoss(30));
        assertEquals(1200, p.getElo());
        assertEquals(1, p.getLosses());
        assertEquals(4, p.getPlacementGamesLeft());
    }

    @Test
    void nachFuenfSpielenEndenDiePlacements() {
        Profile p = new Profile("Neu");
        for (int i = 0; i < 4; i++) p.recordLoss(30);
        assertEquals(60, p.recordWin(30));          // 5. Spiel: noch Placement
        assertFalse(p.isInPlacements());
        assertEquals(30, p.recordWin(30));          // 6. Spiel: normal
        assertEquals(-30, p.recordLoss(30));        // und Niederlagen kosten wieder LP
        assertEquals(1260, p.getElo());
    }
}
