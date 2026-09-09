package com.example.TeamGen;

import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class TeamController {

    private final Map<String, Role> lastRoleByPlayer = new HashMap<>();
    private final Random rand = new Random();

    private enum Role { TOP, JUNGLE, MID, ADC, SUPPORT }

    @PostMapping("/generate")
    public List<String> generate(@RequestBody List<String> playerList) {

        List<String> players = new ArrayList<>();
        for (String p : playerList) players.add(p == null ? "" : p.trim());

        if (players.size() != 10) {
            throw new IllegalArgumentException("Expected exactly 10 players.");
        }

        // Slots bleiben in deiner Frontend-Erwartung:
        // 0/1=TOP, 2/3=JUNGLE, ...
        List<Role> slots = Arrays.asList(
                Role.TOP, Role.TOP,
                Role.JUNGLE, Role.JUNGLE,
                Role.MID, Role.MID,
                Role.ADC, Role.ADC,
                Role.SUPPORT, Role.SUPPORT
        );

        List<String> assignment = findRandomValidAssignment(players, slots);

        // Fallback (sollte selten sein):
        if (assignment == null) {
            assignment = new ArrayList<>(players);
            Collections.shuffle(assignment, rand);
        }

        // lastRole updaten
        for (int i = 0; i < assignment.size(); i++) {
            lastRoleByPlayer.put(assignment.get(i), slots.get(i));
        }

        return assignment;
    }

    private List<String> findRandomValidAssignment(List<String> players, List<Role> slots) {
        // Wir arbeiten direkt auf der Spielerliste, aber randomisieren Kandidatenwahl pro Position.
        boolean[] used = new boolean[players.size()];
        String[] result = new String[players.size()];

        if (backtrackRandom(0, players, slots, used, result)) {
            return Arrays.asList(result);
        }
        return null;
    }

    private boolean backtrackRandom(int pos, List<String> players, List<Role> slots,
                                    boolean[] used, String[] result) {
        if (pos == players.size()) return true;

        Role neededRole = slots.get(pos);

        // Kandidatenliste für diese Position bauen und SHUFFLEN => Zufall!
        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            if (!used[i]) candidates.add(i);
        }
        Collections.shuffle(candidates, rand);

        for (int idx : candidates) {
            String player = players.get(idx);
            Role last = lastRoleByPlayer.get(player);

            // Regel: nicht dieselbe Rolle wie letzte Runde
            if (last != null && last == neededRole) continue;

            used[idx] = true;
            result[pos] = player;

            if (backtrackRandom(pos + 1, players, slots, used, result)) return true;

            used[idx] = false;
            result[pos] = null;
        }

        return false;
    }

    @PostMapping("/reset")
    public void reset() {
        lastRoleByPlayer.clear();
    }
}