package com.example.TeamGen;

import com.example.TeamGen.LaneDetector.PlayerSample;
import com.example.TeamGen.LaneDetector.Point;
import com.example.TeamGen.LcuClient.LcuException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Trägt Rolle und Seite für Spiele nach, die vor der Erfassung gewertet wurden. Quelle ist der Matchverlauf
 * des League-Clients. W/L und Elo der Profile ändern sich dabei nicht – die Spiele sind dort schon gezählt.
 * <p>
 * Grenzen des Clients (getestet Dezember 2026): Er liefert nur die letzten ~20 Spiele des eingeloggten Accounts
 * und ignoriert {@code begIndex}. Im Verlauf anderer Spieler (per PUUID) fehlen Custom Games ganz.
 */
@Service
public class HistoryImportService {

    /** Der Client liefert pro Abfrage höchstens ~20 Spiele. */
    static final int PAGE_SIZE = 20;
    static final int MAX_PAGES = 10;
    /** Kürzere Spiele gelten als Remake/Abbruch. */
    static final int MIN_DURATION_SECONDS = 5 * 60;
    /** Ein live gewertetes Spiel wird spätestens so lange nach Spielende eingetragen. */
    static final Duration RECORDING_WINDOW = Duration.ofHours(3);

    // ---------- Antworten des League-Clients (nur die benötigten Felder) ----------

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MatchHistory(GameList games) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GameList(List<Game> games) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Game(long gameId, long gameCreation, int gameDuration, String gameType, String gameMode,
                List<Participant> participants, List<Identity> participantIdentities) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Participant(int participantId, int teamId, int spell1Id, int spell2Id, Stats stats) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Stats(boolean win, int totalMinionsKilled) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Identity(int participantId, Player player) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Player(String puuid, String gameName, String tagLine) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Timeline(List<Frame> frames) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Frame(Map<String, ParticipantFrame> participantFrames) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ParticipantFrame(Position position) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Position(double x, double y) {}

    // ---------- Ergebnis fürs Frontend ----------

    /** {@code profileName} ist {@code null}, wenn der Spieler kein Profil hat (wird dann nicht nachgetragen). */
    public record ImportPlayer(String riotId, String profileName, Side side, Role role, boolean win) {}

    public enum Status {
        /** Kann nachgetragen werden. */
        NEW,
        /** Wurde schon nachgetragen. */
        IMPORTED,
        /** Wurde nach dem Update in der App gewertet, Rolle/Seite sind also schon erfasst. */
        RECORDED,
        /** Kein Spieler hat ein Profil. */
        NO_PROFILES
    }

    public record ImportGame(long gameId, Instant playedAt, int durationMinutes, Side winner, Status status,
                             List<ImportPlayer> players) {}

    public record ImportResult(int games, int players) {}

    private static final int SMITE = 11;

    private final LcuClient lcu;
    private final ProfileRepository profiles;
    private final MatchParticipationRepository participations;
    private final TestModeService testModeService;

    public HistoryImportService(LcuClient lcu, ProfileRepository profiles,
                                MatchParticipationRepository participations, TestModeService testModeService) {
        this.lcu = lcu;
        this.profiles = profiles;
        this.participations = participations;
        this.testModeService = testModeService;
    }

    /** Alle 5v5-Custom-Games aus dem Matchverlauf, neueste zuerst, mit erkannten Rollen und Status. */
    public List<ImportGame> preview() {
        List<ImportGame> result = new ArrayList<>();
        for (long gameId : customGameIds()) {
            Analysis a = analyze(gameId);
            if (a != null) result.add(a.toImportGame(statusOf(a)));
        }
        return result;
    }

    /**
     * Trägt die gewählten Spiele nach. Jedes Spiel wird dafür neu aus dem Client gelesen (nicht aus der
     * Anfrage übernommen). Schon nachgetragene oder live erfasste Spiele werden übersprungen.
     */
    public ImportResult importGames(Collection<Long> gameIds) {
        boolean testMode = testModeService.isActive();
        int games = 0, players = 0;
        for (long gameId : new LinkedHashSet<>(gameIds)) {
            Analysis a = analyze(gameId);
            if (a == null || statusOf(a) != Status.NEW) continue;

            List<MatchParticipation> rows = new ArrayList<>();
            for (AnalyzedPlayer p : a.players()) {
                if (p.profile() == null) continue;
                rows.add(new MatchParticipation(p.profile().getId(), p.role(), p.side(), p.win(), testMode,
                        a.end(), a.gameId()));
            }
            participations.saveAll(rows);
            games++;
            players += rows.size();
        }
        return new ImportResult(games, players);
    }

    // ---------- Auswertung ----------

    private record AnalyzedPlayer(String riotId, Profile profile, Side side, Role role, boolean win) {}

    private record Analysis(long gameId, Instant start, Instant end, Side winner, List<AnalyzedPlayer> players) {
        ImportGame toImportGame(Status status) {
            List<ImportPlayer> list = players.stream()
                    .map(p -> new ImportPlayer(p.riotId(), p.profile() == null ? null : p.profile().getName(),
                            p.side(), p.role(), p.win()))
                    .toList();
            int minutes = (int) Math.round(Duration.between(start, end).toSeconds() / 60.0);
            return new ImportGame(gameId, start, minutes, winner, status, list);
        }
    }

    private List<Long> customGameIds() {
        List<Long> ids = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            int begin = page * PAGE_SIZE;
            MatchHistory history = lcu.get(MatchHistory.class,
                    "/lol-match-history/v1/products/lol/current-summoner/matches?begIndex={b}&endIndex={e}",
                    begin, begin + PAGE_SIZE);
            List<Game> games = history == null || history.games() == null || history.games().games() == null
                    ? List.of() : history.games().games();
            boolean anyNew = false;
            for (Game g : games) {
                if (!seen.add(g.gameId())) continue;
                anyNew = true;
                if (isCustom5v5(g.gameType(), g.gameMode())) ids.add(g.gameId());
            }
            // Ältere Clients blättern nicht, sondern liefern immer dieselben Spiele
            if (games.size() < PAGE_SIZE || !anyNew) break;
        }
        return ids;
    }

    private static boolean isCustom5v5(String gameType, String gameMode) {
        return "CUSTOM_GAME".equals(gameType) && "CLASSIC".equals(gameMode);
    }

    /** Liest ein Spiel samt Timeline und bestimmt Seiten, Rollen und Profile. {@code null}, wenn es nicht passt. */
    private Analysis analyze(long gameId) {
        Game game;
        try {
            game = lcu.get(Game.class, "/lol-match-history/v1/games/{id}", gameId);
        } catch (LcuException e) {
            if (e.reason() == LcuException.Reason.NOT_FOUND) return null;
            throw e;
        }
        if (game == null || !isCustom5v5(game.gameType(), game.gameMode())
                || game.gameDuration() < MIN_DURATION_SECONDS
                || game.participants() == null || game.participants().size() != 10) {
            return null;
        }

        Map<Integer, Role> roles = detectRoles(game, timelineOf(gameId));

        Map<Integer, Player> identities = new HashMap<>();
        if (game.participantIdentities() != null) {
            for (Identity i : game.participantIdentities()) identities.put(i.participantId(), i.player());
        }

        Side winner = null;
        List<AnalyzedPlayer> players = new ArrayList<>();
        for (Participant p : game.participants()) {
            Side side = p.teamId() == 100 ? Side.BLUE : Side.RED;
            boolean win = p.stats() != null && p.stats().win();
            if (win) winner = side;
            Player player = identities.get(p.participantId());
            String riotId = player == null ? null : LobbyService.formatRiotId(player.gameName(), player.tagLine());
            players.add(new AnalyzedPlayer(riotId == null ? "?" : riotId, profileOf(player, riotId),
                    side, roles.get(p.participantId()), win));
        }
        if (winner == null) return null;   // abgebrochen, kein Ergebnis

        // Blue zuerst, innerhalb der Seite in Rollen-Reihenfolge (unbekannte Rollen ans Ende)
        players.sort(Comparator.comparing(AnalyzedPlayer::side)
                .thenComparing(AnalyzedPlayer::role, Comparator.nullsLast(Comparator.naturalOrder())));

        Instant start = Instant.ofEpochMilli(game.gameCreation());
        return new Analysis(gameId, start, start.plusSeconds(game.gameDuration()), winner, players);
    }

    private Timeline timelineOf(long gameId) {
        try {
            return lcu.get(Timeline.class, "/lol-match-history/v1/game-timelines/{id}", gameId);
        } catch (LcuException e) {
            if (e.reason() == LcuException.Reason.NOT_FOUND) return null;   // ohne Timeline: Seite ja, Rolle nein
            throw e;
        }
    }

    static Map<Integer, Role> detectRoles(Game game, Timeline timeline) {
        if (timeline == null || timeline.frames() == null) return Map.of();
        Map<Integer, Role> roles = new HashMap<>();
        for (int teamId : new int[] { 100, 200 }) {
            List<PlayerSample> team = new ArrayList<>();
            for (Participant p : game.participants()) {
                if (p.teamId() != teamId) continue;
                boolean smite = p.spell1Id() == SMITE || p.spell2Id() == SMITE;
                int cs = p.stats() == null ? 0 : p.stats().totalMinionsKilled();
                team.add(new PlayerSample(p.participantId(), smite, cs, positionsOf(timeline, p.participantId())));
            }
            roles.putAll(LaneDetector.detect(team));
        }
        return roles;
    }

    /** Positionen eines Spielers in den Minuten 2–10 (ein Frame pro Minute). */
    private static List<Point> positionsOf(Timeline timeline, int participantId) {
        List<Point> points = new ArrayList<>();
        List<Frame> frames = timeline.frames();
        for (int minute = LaneDetector.FIRST_MINUTE; minute <= LaneDetector.LAST_MINUTE && minute < frames.size(); minute++) {
            Frame f = frames.get(minute);
            if (f == null || f.participantFrames() == null) continue;
            ParticipantFrame pf = f.participantFrames().get(String.valueOf(participantId));
            if (pf != null && pf.position() != null) points.add(new Point(pf.position().x(), pf.position().y()));
        }
        return points;
    }

    /**
     * Profil per PUUID; sonst per Riot-ID, aber nur ein Profil ohne PUUID (von Hand angelegt).
     * Es werden keine Profile angelegt oder verknüpft – wer kein Profil hat, war in der App nicht dabei.
     */
    private Profile profileOf(Player player, String riotId) {
        if (player != null && player.puuid() != null && !player.puuid().isBlank()) {
            Optional<Profile> byPuuid = profiles.findByPuuid(player.puuid());
            if (byPuuid.isPresent()) return byPuuid.get();
        }
        if (riotId == null) return null;
        return profiles.findByNameKey(Profile.keyOf(riotId)).filter(p -> p.getPuuid() == null).orElse(null);
    }

    private Status statusOf(Analysis a) {
        if (participations.existsByGameId(a.gameId())) return Status.IMPORTED;

        Set<Long> ids = new HashSet<>();
        for (AnalyzedPlayer p : a.players()) if (p.profile() != null) ids.add(p.profile().getId());
        if (ids.isEmpty()) return Status.NO_PROFILES;

        // Live gewertet? Dann gibt es kurz nach Spielende Einträge derselben Spieler mit gleicher Seite und Ergebnis
        Map<Long, AnalyzedPlayer> byProfile = new HashMap<>();
        for (AnalyzedPlayer p : a.players()) if (p.profile() != null) byProfile.put(p.profile().getId(), p);
        long matching = participations.findByGameIdIsNullAndPlayedAtBetween(a.start(), a.end().plus(RECORDING_WINDOW))
                .stream()
                .filter(m -> {
                    AnalyzedPlayer p = byProfile.get(m.getProfileId());
                    return p != null && p.side() == m.getSide() && p.win() == m.isWin();
                })
                .map(MatchParticipation::getProfileId)
                .distinct()
                .count();
        return matching * 2 >= ids.size() ? Status.RECORDED : Status.NEW;
    }
}
