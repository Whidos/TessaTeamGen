package com.example.TeamGen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RankTest {

    @Test
    void eloNullIstIronIV() {
        assertEquals(new Rank("Iron", "IV", 0), Rank.of(0));
    }

    @Test
    void negativeEloBleibtIronIV() {
        assertEquals(new Rank("Iron", "IV", 0), Rank.of(-50));
    }

    @Test
    void startIstGoldIV() {
        assertEquals(new Rank("Gold", "IV", 0), Rank.of(Rank.START_ELO));
    }

    @Test
    void divisionenUndTiersSteigenJe100Lp() {
        assertEquals(new Rank("Iron", "III", 0), Rank.of(100));
        assertEquals(new Rank("Iron", "I", 99), Rank.of(399));
        assertEquals(new Rank("Bronze", "IV", 0), Rank.of(400));
        assertEquals(new Rank("Emerald", "II", 50), Rank.of(2250));
    }

    @Test
    void beispielDiamondIV90Plus20WirdDiamondIII10() {
        Rank vorher = Rank.of(2490);
        assertEquals(new Rank("Diamond", "IV", 90), vorher);
        assertEquals(new Rank("Diamond", "III", 10), Rank.of(2490 + 20));
    }

    @Test
    void ueberDiamondIBeginntMasterOhneLpLimit() {
        assertEquals(new Rank("Diamond", "I", 99), Rank.of(2799));
        assertEquals(new Rank("Master", null, 0), Rank.of(2800));
        assertEquals(new Rank("Master", null, 1234), Rank.of(2800 + 1234));
    }

    @Test
    void label() {
        assertEquals("Gold IV 0 LP", Rank.of(1200).getLabel());
        assertEquals("Master 150 LP", Rank.of(2950).getLabel());
    }
}
