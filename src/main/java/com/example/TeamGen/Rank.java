package com.example.TeamGen;

import java.util.List;

/**
 * League-of-Legends-Rang zu einem Elo-Wert.
 * Elo 0 = Iron IV 0 LP, jede Division umfasst 100 LP (Iron IV → III → II → I → Bronze IV ...).
 * Ab Diamond I 100 LP (Elo 2800) beginnt Master ohne Divisionen und ohne LP-Obergrenze.
 *
 * @param tier     z. B. "Gold" oder "Master"
 * @param division "IV" bis "I", bei Master {@code null}
 * @param lp       LP innerhalb der Division (0–99), bei Master beliebig hoch
 */
public record Rank(String tier, String division, int lp) {

    private static final List<String> TIERS =
            List.of("Iron", "Bronze", "Silver", "Gold", "Platinum", "Emerald", "Diamond");
    private static final List<String> DIVISIONS = List.of("IV", "III", "II", "I");

    public static final int LP_PER_DIVISION = 100;
    public static final int LP_PER_TIER = LP_PER_DIVISION * DIVISIONS.size();
    public static final int MASTER_ELO = LP_PER_TIER * TIERS.size();   // 2800

    /** Startwert neuer Profile: Gold IV 0 LP. */
    public static final int START_ELO = TIERS.indexOf("Gold") * LP_PER_TIER;   // 1200

    public static Rank of(int elo) {
        int e = Math.max(0, elo);
        if (e >= MASTER_ELO) return new Rank("Master", null, e - MASTER_ELO);
        return new Rank(
                TIERS.get(e / LP_PER_TIER),
                DIVISIONS.get((e % LP_PER_TIER) / LP_PER_DIVISION),
                e % LP_PER_DIVISION);
    }

    /** z. B. "Diamond III 10 LP" oder "Master 150 LP". */
    public String getLabel() {
        return division == null ? tier + " " + lp + " LP" : tier + " " + division + " " + lp + " LP";
    }
}
