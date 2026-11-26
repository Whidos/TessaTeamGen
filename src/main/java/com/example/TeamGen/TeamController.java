package com.example.TeamGen;

import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class TeamController {

    private final Map<String, Role> lastRoleByPlayer = new HashMap<>();
    private final Random rand = new Random();
    private final ProfileService profileService;
    private final TestModeService testModeService;

    /** Rollen-Historie zum Start des Testmodus (liegt nur im Speicher, wie die Historie selbst). */
    private Map<String, Role> lastRoleSnapshot;

    public TeamController(ProfileService profileService, TestModeService testModeService) {
        this.profileService = profileService;
        this.testModeService = testModeService;
    }

    private enum Role { TOP, JUNGLE, MID, ADC, SUPPORT }

    @PostMapping("/generate")
    public List<String> generate(@RequestBody List<String> playerList) {

        List<String> players = new ArrayList<>();
        for (String p : playerList) players.add(p == null ? "" : p.trim());

        if (players.size() != 10) {
            throw new IllegalArgumentException("Expected exactly 10 players.");
        }

        profileService.ensureProfiles(players);

        List<Role> slots = Arrays.asList(
                Role.TOP, Role.TOP,
                Role.JUNGLE, Role.JUNGLE,
                Role.MID, Role.MID,
                Role.ADC, Role.ADC,
                Role.SUPPORT, Role.SUPPORT
        );

        List<String> assignment = findRandomValidAssignment(players, slots);

        if (assignment.isEmpty()) {
            assignment = new ArrayList<>(players);
            Collections.shuffle(assignment, rand);
        }

        for (int i = 0; i < assignment.size(); i++) {
            lastRoleByPlayer.put(assignment.get(i), slots.get(i));
        }

        return assignment;
    }

    private List<String> findRandomValidAssignment(List<String> players, List<Role> slots) {
        boolean[] used = new boolean[players.size()];
        String[] result = new String[players.size()];

        if (backtrackRandom(0, players, slots, used, result)) {
            return Arrays.asList(result);
        }
        return Collections.emptyList();
    }

    private boolean backtrackRandom(int pos, List<String> players, List<Role> slots,
                                    boolean[] used, String[] result) {
        if (pos == players.size()) return true;

        Role neededRole = slots.get(pos);

        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            if (!used[i]) candidates.add(i);
        }
        Collections.shuffle(candidates, rand);

        for (int idx : candidates) {
            String player = players.get(idx);
            Role last = lastRoleByPlayer.get(player);

            if (last != null && last == neededRole) continue;

            used[idx] = true;
            result[pos] = player;

            if (backtrackRandom(pos + 1, players, slots, used, result)) return true;

            used[idx] = false;
            result[pos] = null;
        }

        return false;
    }

    @GetMapping("/profiles")
    public List<Profile> profiles() {
        return profileService.findAll();
    }

    public record MatchResult(List<String> blue, List<String> red, String winner) {}

    @PostMapping("/result")
    public List<ProfileService.EloChange> result(@RequestBody MatchResult match) {
        if (match.blue() == null || match.red() == null || match.winner() == null) {
            throw new IllegalArgumentException("blue, red and winner are required.");
        }
        return switch (match.winner().trim().toUpperCase(Locale.ROOT)) {
            case "BLUE" -> profileService.recordResult(match.blue(), match.red());
            case "RED" -> profileService.recordResult(match.red(), match.blue());
            default -> throw new IllegalArgumentException("winner must be BLUE or RED.");
        };
    }

    public record TestMode(boolean active) {}

    @GetMapping("/test-mode")
    public TestMode testMode() {
        return new TestMode(testModeService.isActive());
    }

    /** Startet ({"active": true}) oder beendet ({"active": false}) den Testmodus. */
    @PostMapping("/test-mode")
    public synchronized TestMode setTestMode(@RequestBody TestMode request) {
        boolean wasActive = testModeService.isActive();
        if (request.active() && !wasActive) {
            testModeService.activate();
            lastRoleSnapshot = new HashMap<>(lastRoleByPlayer);
        } else if (!request.active() && wasActive) {
            testModeService.deactivate();
            lastRoleByPlayer.clear();
            if (lastRoleSnapshot != null) lastRoleByPlayer.putAll(lastRoleSnapshot);
            lastRoleSnapshot = null;
        }
        return testMode();
    }

    @PostMapping("/reset")
    public void reset() {
        lastRoleByPlayer.clear();
    }
}