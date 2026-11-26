package com.example.TeamGen;

/**
 * Elo-Formel für 5v5: Verglichen wird der Elo-Schnitt beider Teams.
 * Gleich starke Teams → ±30 LP. Sieg gegen ein stärkeres Team bringt mehr, gegen ein schwächeres weniger.
 * In den ersten {@value #PLACEMENT_GAMES} Spielen eines Profils (Placements) gibt es doppelte LP für Siege
 * und keinen LP-Verlust bei Niederlagen.
 */
public final class Elo {

    /** K-Faktor: maximal möglicher Gewinn; bei gleich starken Teams gibt es die Hälfte (30). */
    static final int K = 60;
    static final int MIN_CHANGE = 20;
    static final int MAX_CHANGE = 40;

    /**
     * Wie stark der Elo-Unterschied wirkt: Bei diesem Abstand gilt das stärkere Team als 10:1-Favorit.
     * Klassisch 400; der höhere Wert hält die LP-Änderungen näher an ±30.
     */
    static final double SCALE = 1000.0;

    public static final int PLACEMENT_GAMES = 5;
    static final int PLACEMENT_WIN_MULTIPLIER = 2;

    private Elo() {}

    /** LP, die jeder Spieler des Siegerteams gewinnt und jeder Spieler des Verliererteams verliert. */
    public static int change(double winnerAvg, double loserAvg) {
        double expectedWin = 1.0 / (1.0 + Math.pow(10, (loserAvg - winnerAvg) / SCALE));
        int change = (int) Math.round(K * (1.0 - expectedWin));
        return Math.clamp(change, MIN_CHANGE, MAX_CHANGE);
    }
}
