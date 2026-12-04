package com.example.TeamGen;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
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

    @PostMapping("/generate")
    public List<String> generate(@RequestBody List<String> playerList) {
        List<String> players = normalizePlayers(playerList);
        profileService.ensureProfiles(players);
        return assignTeams(players);
    }

    private static List<String> normalizePlayers(List<String> playerList) {
        if (playerList == null || playerList.size() != 10) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected exactly 10 players.");
        }
        List<String> players = new ArrayList<>();
        for (String p : playerList) players.add(p == null ? "" : p.trim());
        return players;
    }

    /** Teilt die Spieler Rollen zu (gerade Indizes = Blue, ungerade = Red) und merkt sich die Rollen. */
    private synchronized List<String> assignTeams(List<String> players) {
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
        Side winner = switch (match.winner().trim().toUpperCase(Locale.ROOT)) {
            case "BLUE" -> Side.BLUE;
            case "RED" -> Side.RED;
            default -> throw new IllegalArgumentException("winner must be BLUE or RED.");
        };
        return profileService.recordResult(match.blue(), match.red(), winner);
    }

    /** Zusatzstatistik für die Spielerkarte: Bilanz pro Rolle und pro Seite. */
    @GetMapping("/profiles/{id}/stats")
    public ProfileService.PlayerStats profileStats(@PathVariable long id) {
        return profileService.statsOf(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found."));
    }

    /** Mit- und Gegenspieler für die Spielerkarte, inkl. direkter Lane-Duelle pro Rolle. */
    @GetMapping("/profiles/{id}/constellations")
    public ProfileService.Constellations profileConstellations(@PathVariable long id) {
        return profileService.constellationsOf(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found."));
    }

    static final int MAX_SIMULATED_GAMES = 1000;

    public record SimulationRequest(List<String> players, int games) {}

    /** Gesamtergebnis eines Spielers über alle simulierten Spiele. */
    public record SimulatedPlayer(String name, int wins, int losses, int lpChange, int elo, Rank rank) {}

    public record SimulationResult(int games, List<SimulatedPlayer> players) {}

    /**
     * Simuliert {@code games} Spiele mit den angegebenen 10 Spielern – nur im Testmodus.
     * Jedes Spiel: Teams wie bei /generate zuteilen, Sieger per Münzwurf (50/50), normal werten.
     * synchronized wie setTestMode, damit der Testmodus nicht mitten in einer Simulation endet.
     */
    @PostMapping("/simulate")
    public synchronized SimulationResult simulate(@RequestBody SimulationRequest request) {
        if (!testModeService.isActive()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Simulation is only available in test mode.");
        }
        if (request.games() < 1 || request.games() > MAX_SIMULATED_GAMES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "games must be between 1 and " + MAX_SIMULATED_GAMES + ".");
        }
        List<String> players = normalizePlayers(request.players());
        profileService.ensureProfiles(players);

        Map<String, int[]> totals = new LinkedHashMap<>();   // name → {wins, losses, lpChange}

        for (int g = 0; g < request.games(); g++) {
            List<String> assignment = assignTeams(players);
            List<String> blue = new ArrayList<>(), red = new ArrayList<>();
            for (int i = 0; i < assignment.size(); i++) (i % 2 == 0 ? blue : red).add(assignment.get(i));

            boolean blueWins = rand.nextBoolean();
            List<String> winners = blueWins ? blue : red;
            List<ProfileService.EloChange> changes =
                    profileService.recordResult(blue, red, blueWins ? Side.BLUE : Side.RED);

            Set<String> winnerKeys = new HashSet<>();
            for (String w : winners) winnerKeys.add(Profile.keyOf(w));
            for (ProfileService.EloChange c : changes) {
                int[] t = totals.computeIfAbsent(c.name(), n -> new int[3]);
                t[winnerKeys.contains(Profile.keyOf(c.name())) ? 0 : 1]++;
                t[2] += c.lpChange();
            }
        }

        // Endstand mit aktueller Platzierung (Grandmaster/Challenger hängen von allen Profilen ab)
        Map<String, Profile> current = new HashMap<>();
        for (Profile p : profileService.findAll()) current.put(Profile.keyOf(p.getName()), p);

        List<SimulatedPlayer> result = new ArrayList<>();
        totals.forEach((name, t) -> {
            Profile p = current.get(Profile.keyOf(name));
            result.add(new SimulatedPlayer(name, t[0], t[1], t[2], p.getElo(), p.getRank()));
        });
        result.sort(Comparator.comparingInt(SimulatedPlayer::elo).reversed());
        return new SimulationResult(request.games(), result);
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