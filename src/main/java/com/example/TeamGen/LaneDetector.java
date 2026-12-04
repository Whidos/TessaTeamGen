package com.example.TeamGen;

import java.util.*;

/**
 * Bestimmt die Rollen eines Teams aus einem Custom Game im Nachhinein.
 * <p>
 * Riots eigene Lane-Angabe ist bei Custom Games unzuverlässig (Top-Laner als "JUNGLE", zwei Spieler als "TOP DUO").
 * Deshalb zählt hier, wo die Spieler in der Lane-Phase tatsächlich standen:
 * <ul>
 *     <li>Jungle: wer Smite hat (genau einer im Team)</li>
 *     <li>Top/Mid/Bot: die Lane, in deren Nähe der Spieler in den Minuten 2–10 am häufigsten war</li>
 *     <li>ADC/Support: von den beiden Bot-Spielern der mit mehr Vasallen-CS ist ADC</li>
 * </ul>
 * Was nicht eindeutig ist, bleibt ohne Rolle – lieber keine Angabe als eine falsche.
 */
final class LaneDetector {

    enum Lane { TOP, MID, BOT }

    record Point(double x, double y) {}

    /** Ein Spieler eines Teams mit seinen Positionen aus den Minuten {@value #FIRST_MINUTE}–{@value #LAST_MINUTE}. */
    record PlayerSample(int participantId, boolean smite, int laneMinions, List<Point> positions) {}

    static final int FIRST_MINUTE = 2;
    static final int LAST_MINUTE = 10;

    /** Weiter weg von jeder Lane gilt eine Position als Jungle/Fluss. */
    static final double MAX_LANE_DISTANCE = 2200;
    /** Positionen so nah an einem Nexus zählen nicht (Rückruf, Shop). */
    static final double BASE_RADIUS = 4000;

    // Ungefährer Verlauf der Lanes auf Summoner's Rift (Koordinaten 0–15000, Blue-Basis unten links)
    private static final List<Point> TOP_LANE = List.of(new Point(1000, 4000), new Point(1500, 13300), new Point(10500, 14000));
    private static final List<Point> MID_LANE = List.of(new Point(4000, 4000), new Point(10800, 10800));
    private static final List<Point> BOT_LANE = List.of(new Point(4000, 1000), new Point(13300, 1500), new Point(14000, 10500));
    private static final Point BLUE_BASE = new Point(500, 500);
    private static final Point RED_BASE = new Point(14300, 14400);

    private LaneDetector() {}

    /** Lane an dieser Position, oder {@code null} (Jungle, Fluss, Basis). */
    static Lane laneAt(Point p) {
        if (distance(p, BLUE_BASE) < BASE_RADIUS || distance(p, RED_BASE) < BASE_RADIUS) return null;
        Lane best = null;
        double bestDistance = MAX_LANE_DISTANCE;
        for (Lane lane : Lane.values()) {
            double d = distanceToPath(p, path(lane));
            if (d < bestDistance) {
                bestDistance = d;
                best = lane;
            }
        }
        return best;
    }

    /** Rollen eines Teams: participantId → Rolle. Spieler ohne eindeutige Rolle fehlen in der Map. */
    static Map<Integer, Role> detect(List<PlayerSample> team) {
        Map<Integer, Role> result = new HashMap<>();
        if (team.size() != 5) return result;

        List<PlayerSample> smiters = team.stream().filter(PlayerSample::smite).toList();
        if (smiters.size() != 1) return result;   // ohne eindeutigen Jungler passt die Zuordnung der Übrigen nicht
        PlayerSample jungler = smiters.getFirst();
        result.put(jungler.participantId(), Role.JUNGLE);

        List<PlayerSample> laners = team.stream().filter(p -> p != jungler).toList();
        List<Map<Lane, Integer>> counts = laners.stream().map(LaneDetector::laneCounts).toList();

        // Beste Verteilung von Top, Mid, Bot, Bot auf die vier Laner; bei Gleichstand nur, was in allen gleich ist
        Lane[] slots = { Lane.TOP, Lane.MID, Lane.BOT, Lane.BOT };
        int bestScore = -1;
        Lane[] agreed = null;
        for (int[] perm : permutations(4)) {
            int score = 0;
            Lane[] lanes = new Lane[4];
            for (int i = 0; i < 4; i++) {
                lanes[i] = slots[perm[i]];
                score += counts.get(i).getOrDefault(lanes[i], 0);
            }
            if (score > bestScore) {
                bestScore = score;
                agreed = lanes;
            } else if (score == bestScore) {
                for (int i = 0; i < 4; i++) if (agreed[i] != lanes[i]) agreed[i] = null;
            }
        }

        List<PlayerSample> bot = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Lane lane = agreed[i];
            PlayerSample p = laners.get(i);
            if (lane == null || !clearlyIn(counts.get(i), lane, p.positions().size())) continue;
            switch (lane) {
                case TOP -> result.put(p.participantId(), Role.TOP);
                case MID -> result.put(p.participantId(), Role.MID);
                case BOT -> bot.add(p);
            }
        }
        if (bot.size() == 2 && bot.get(0).laneMinions() != bot.get(1).laneMinions()) {
            bot.sort(Comparator.comparingInt(PlayerSample::laneMinions).reversed());
            result.put(bot.get(0).participantId(), Role.ADC);
            result.put(bot.get(1).participantId(), Role.SUPPORT);
        }
        return result;
    }

    /** Mindestens ein Drittel der Positionen in dieser Lane. */
    private static boolean clearlyIn(Map<Lane, Integer> counts, Lane lane, int samples) {
        return samples > 0 && counts.getOrDefault(lane, 0) * 3 >= samples;
    }

    private static Map<Lane, Integer> laneCounts(PlayerSample p) {
        Map<Lane, Integer> counts = new EnumMap<>(Lane.class);
        for (Point pos : p.positions()) {
            Lane lane = laneAt(pos);
            if (lane != null) counts.merge(lane, 1, Integer::sum);
        }
        return counts;
    }

    private static List<Point> path(Lane lane) {
        return switch (lane) {
            case TOP -> TOP_LANE;
            case MID -> MID_LANE;
            case BOT -> BOT_LANE;
        };
    }

    private static double distanceToPath(Point p, List<Point> path) {
        double min = Double.MAX_VALUE;
        for (int i = 0; i + 1 < path.size(); i++) min = Math.min(min, distanceToSegment(p, path.get(i), path.get(i + 1)));
        return min;
    }

    private static double distanceToSegment(Point p, Point a, Point b) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        double t = ((p.x() - a.x()) * dx + (p.y() - a.y()) * dy) / (dx * dx + dy * dy);
        t = Math.clamp(t, 0, 1);
        return distance(p, new Point(a.x() + t * dx, a.y() + t * dy));
    }

    private static double distance(Point a, Point b) {
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
    }

    private static List<int[]> permutations(int n) {
        List<int[]> result = new ArrayList<>();
        permute(new int[n], new boolean[n], 0, result);
        return result;
    }

    private static void permute(int[] current, boolean[] used, int pos, List<int[]> result) {
        if (pos == current.length) {
            result.add(current.clone());
            return;
        }
        for (int i = 0; i < current.length; i++) {
            if (used[i]) continue;
            used[i] = true;
            current[pos] = i;
            permute(current, used, pos + 1, result);
            used[i] = false;
        }
    }
}
