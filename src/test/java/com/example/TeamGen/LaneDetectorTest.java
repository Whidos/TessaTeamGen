package com.example.TeamGen;

import com.example.TeamGen.LaneDetector.Lane;
import com.example.TeamGen.LaneDetector.PlayerSample;
import com.example.TeamGen.LaneDetector.Point;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LaneDetectorTest {

    /** Positionen aus "x,y x,y ...". */
    private static List<Point> path(String s) {
        List<Point> points = new ArrayList<>();
        for (String xy : s.trim().split("\\s+")) {
            String[] p = xy.split(",");
            points.add(new Point(Double.parseDouble(p[0]), Double.parseDouble(p[1])));
        }
        return points;
    }

    // Red-Team eines echten Custom Games, Minuten 2–10. Riot meldet hier Top und Mid beide als "TOP DUO".
    static final List<PlayerSample> RED_TEAM = List.of(
            new PlayerSample(6, false, 193, path("2188,12694 1783,11704 2994,13213 1409,12302 2473,12979 4053,11716 2436,12983 3477,13364 2606,13570")),
            new PlayerSample(7, true, 13, path("11030,8428 10172,5007 6866,12559 8031,5704 11781,5119 9792,5615 8312,3357 12339,1815 7890,5296")),
            new PlayerSample(8, false, 191, path("7191,6717 9381,5697 7769,7997 7334,6304 12482,12249 6069,10232 7174,8922 8002,5737 8526,6969")),
            new PlayerSample(9, false, 227, path("13851,3970 11807,4839 13265,5040 12386,2863 14051,10902 13512,3277 13710,5239 12535,1807 13882,3566")),
            new PlayerSample(10, false, 14, path("13968,4106 10226,5758 13217,7925 12527,2646 13899,4364 6216,10221 8398,8921 13427,1533 9482,5478"))
    );

    // Blue-Team eines anderen Spiels: Riot meldet den Top-Laner als "JUNGLE" und den Jungler als "TOP"
    static final List<PlayerSample> BLUE_TEAM = List.of(
            new PlayerSample(1, false, 139, path("3046,13495 2915,12657 1477,11336 2892,8370 1380,11376 1355,8912 1532,11559 1646,12878 1345,11672")),
            new PlayerSample(2, true, 21, path("6908,4774 10345,5156 6566,9466 2944,8043 8103,2118 9137,5995 3128,7614 5051,10568 8155,2340")),
            new PlayerSample(3, false, 204, path("6268,6778 6175,6525 7612,7875 4254,8333 3791,4149 10028,5494 6884,7344 6147,8163 6142,6645")),
            new PlayerSample(4, false, 174, path("11270,1852 12670,2156 10963,1587 11357,1401 3093,747 12012,3202 12123,1998 10489,841 10745,1872")),
            new PlayerSample(5, false, 16, path("11120,1567 11107,1911 10680,3320 11077,1857 10517,1775 11384,3150 11682,1975 10405,1766 10971,1773"))
    );

    @Test
    void lanesOnTheMap() {
        assertEquals(Lane.TOP, LaneDetector.laneAt(new Point(1500, 9000)));
        assertEquals(Lane.TOP, LaneDetector.laneAt(new Point(6000, 13800)));
        assertEquals(Lane.MID, LaneDetector.laneAt(new Point(7400, 7400)));
        assertEquals(Lane.BOT, LaneDetector.laneAt(new Point(9000, 1300)));
        assertEquals(Lane.BOT, LaneDetector.laneAt(new Point(13600, 6000)));
        assertNull(LaneDetector.laneAt(new Point(800, 800)), "Blue-Basis");
        assertNull(LaneDetector.laneAt(new Point(14000, 14000)), "Red-Basis");
        assertNull(LaneDetector.laneAt(new Point(3800, 7800)), "Jungle");
    }

    @Test
    void separatesTopAndMidThatRiotReportsAsTopDuo() {
        assertEquals(Map.of(6, Role.TOP, 7, Role.JUNGLE, 8, Role.MID, 9, Role.ADC, 10, Role.SUPPORT),
                LaneDetector.detect(RED_TEAM));
    }

    @Test
    void junglerIsWhoeverHasSmite() {
        assertEquals(Map.of(1, Role.TOP, 2, Role.JUNGLE, 3, Role.MID, 4, Role.ADC, 5, Role.SUPPORT),
                LaneDetector.detect(BLUE_TEAM));
    }

    @Test
    void noRolesWithoutExactlyOneSmite() {
        List<PlayerSample> noSmite = RED_TEAM.stream()
                .map(p -> new PlayerSample(p.participantId(), false, p.laneMinions(), p.positions())).toList();
        assertTrue(LaneDetector.detect(noSmite).isEmpty());
    }

    @Test
    void playersWithoutPositionsStayUnknown() {
        List<PlayerSample> team = RED_TEAM.stream()
                .map(p -> new PlayerSample(p.participantId(), p.smite(), p.laneMinions(), List.of())).toList();
        assertEquals(Map.of(7, Role.JUNGLE), LaneDetector.detect(team));
    }

    @Test
    void ambiguousLanesStayUnknown() {
        // Top und Mid standen beide nur im Jungle: welche Lane wem gehört, ist nicht zu sagen
        List<Point> jungle = path("3800,7800 3800,7800 3800,7800");
        List<PlayerSample> team = List.of(
                new PlayerSample(6, false, 190, jungle),
                RED_TEAM.get(1),
                new PlayerSample(8, false, 190, jungle),
                RED_TEAM.get(3),
                RED_TEAM.get(4));
        Map<Integer, Role> roles = LaneDetector.detect(team);
        assertFalse(roles.containsKey(6));
        assertFalse(roles.containsKey(8));
        assertEquals(Role.ADC, roles.get(9));
        assertEquals(Role.SUPPORT, roles.get(10));
    }
}
