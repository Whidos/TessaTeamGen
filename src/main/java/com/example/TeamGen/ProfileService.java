package com.example.TeamGen;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class ProfileService {

    /** Platzhalter, die das Frontend für leere Felder einsetzt – dafür wird kein Profil angelegt. */
    private static final Pattern PLACEHOLDER = Pattern.compile("(?i)player \\d+");

    private final ProfileRepository repository;
    private final MatchParticipationRepository participations;
    private final TestModeService testModeService;

    public ProfileService(ProfileRepository repository, MatchParticipationRepository participations,
                          TestModeService testModeService) {
        this.repository = repository;
        this.participations = participations;
        this.testModeService = testModeService;
    }

    /** Ein Spieler aus der Lobby: feste Account-ID und aktuelle Riot-ID ({@code Name#Tag}). */
    public record LobbyPlayer(String puuid, String riotId) {}

    /**
     * Gleicht die Lobby-Spieler mit den Profilen ab und liefert für jeden den Namen, unter dem sein Profil
     * jetzt geführt wird. Die PUUID ist dabei maßgeblich, damit eine geänderte Riot-ID kein neues Profil erzeugt:
     * <ul>
     *     <li>Profil mit dieser PUUID vorhanden → bei Bedarf auf die aktuelle Riot-ID umbenennen (nur der Name ändert
     *         sich). Trägt ein anderes Profil diesen Namen schon, wird es zur Seite geschoben, nie zusammengelegt.</li>
     *     <li>Sonst Profil mit genau dieser Riot-ID vorhanden → PUUID daran hängen.</li>
     *     <li>Sonst neues Profil mit PUUID anlegen.</li>
     * </ul>
     */
    @Transactional
    public List<String> syncLobbyPlayers(List<LobbyPlayer> players) {
        List<String> names = new ArrayList<>();
        for (LobbyPlayer player : players) {
            names.add(sync(player.puuid(), player.riotId().trim()).getName());
        }
        return names;
    }

    private Profile sync(String puuid, String riotId) {
        Optional<Profile> byPuuid = repository.findByPuuid(puuid);
        Optional<Profile> byName = repository.findByNameKey(Profile.keyOf(riotId));

        if (byPuuid.isPresent()) {
            // Bekannter Account: nur den Namen auf die aktuelle Riot-ID nachführen, Statistik bleibt unverändert
            Profile profile = byPuuid.get();
            byName.filter(other -> !other.getId().equals(profile.getId()))
                    .ifPresent(this::moveAside);   // neuen Namen freimachen, falls ein anderes Profil ihn trägt
            if (!profile.getName().equals(riotId)) profile.rename(riotId);
            return profile;
        }

        if (byName.isPresent()) {
            Profile profile = byName.get();
            if (profile.getPuuid() == null) {
                profile.linkPuuid(puuid);
                if (!profile.getName().equals(riotId)) profile.rename(riotId);   // z. B. andere Groß-/Kleinschreibung
                return profile;
            }
            moveAside(profile);
        }

        return repository.saveAndFlush(new Profile(riotId, puuid));
    }

    /**
     * Gibt den Namen eines Profils frei, weil ein anderer Account ihn jetzt als Riot-ID trägt.
     * Das Profil behält seine Statistik und bekommt einen eindeutigen Zusatz:
     * <ul>
     *     <li>mit PUUID: Der Account hat sich umbenannt; der richtige neue Name kommt beim nächsten Lobby-Import.</li>
     *     <li>ohne PUUID: Von Hand eingetipptes Profil; es wird nicht mit dem Account zusammengelegt.</li>
     * </ul>
     */
    private void moveAside(Profile holder) {
        String suffix = holder.getPuuid() != null
                ? "alt " + holder.getPuuid().substring(0, Math.min(8, holder.getPuuid().length()))
                : "manuell " + holder.getId();
        holder.rename(holder.getName() + " (" + suffix + ")");
        repository.flush();   // Name freigeben, bevor er neu vergeben wird
    }

    /** Legt für jeden Namen, der noch kein Profil hat, ein neues Profil an. */
    @Transactional
    public void ensureProfiles(Collection<String> names) {
        Set<String> seen = new HashSet<>();
        for (String raw : names) {
            if (raw == null) continue;
            String name = raw.trim();
            if (name.isEmpty() || PLACEHOLDER.matcher(name).matches()) continue;

            String key = Profile.keyOf(name);
            if (!seen.add(key)) continue;

            if (repository.findByNameKey(key).isEmpty()) {
                repository.save(new Profile(name));
            }
        }
    }

    /** LP-Änderung eines Spielers durch ein Ergebnis, mit dem neuen Rang. */
    public record EloChange(String name, int lpChange, int elo, Rank rank, boolean placement) {}

    /**
     * Wertet ein Spiel: Sieg/Niederlage zählen und LP nach dem Elo-Schnitt beider Teams vergeben.
     * Platzhalter ("Player N") haben kein Profil und zählen auch nicht in den Teamschnitt.
     * <p>
     * Hat ein Team genau 5 Einträge, gilt deren Reihenfolge als Rolle (Top, Jungle, Mid, ADC, Support) –
     * so liefert /generate die Teams. Rolle, Seite und Ergebnis werden pro Spieler für die Spielerkarte gespeichert.
     */
    @Transactional
    public List<EloChange> recordResult(List<String> blue, List<String> red, Side winner) {
        Map<Profile, Role> blueProfiles = profilesWithRoles(blue);
        Map<Profile, Role> redProfiles = profilesWithRoles(red);
        boolean blueWins = winner == Side.BLUE;
        Map<Profile, Role> winnerProfiles = blueWins ? blueProfiles : redProfiles;
        Map<Profile, Role> loserProfiles = blueWins ? redProfiles : blueProfiles;
        Side winnerSide = winner;
        Side loserSide = blueWins ? Side.RED : Side.BLUE;
        int lp = Elo.change(averageElo(winnerProfiles.keySet()), averageElo(loserProfiles.keySet()));
        boolean testMode = testModeService.isActive();
        String matchKey = MatchParticipation.appMatchKey(UUID.randomUUID().toString());

        Map<Profile, int[]> recorded = new LinkedHashMap<>();   // Profil → {lpChange, placement ? 1 : 0}
        winnerProfiles.forEach((p, role) -> {
            boolean placement = p.isInPlacements();
            int change = p.recordWin(lp);
            recorded.put(p, new int[] { change, placement ? 1 : 0 });
            participations.save(new MatchParticipation(p.getId(), role, winnerSide, true, testMode, matchKey, change));
        });
        loserProfiles.forEach((p, role) -> {
            boolean placement = p.isInPlacements();
            int change = p.recordLoss(lp);
            recorded.put(p, new int[] { change, placement ? 1 : 0 });
            participations.save(new MatchParticipation(p.getId(), role, loserSide, false, testMode, matchKey, change));
        });

        // Grandmaster/Challenger erst nach dem Spiel vergeben – die Platzierung kann sich geändert haben
        assignApexTiers(repository.findAll());

        List<EloChange> changes = new ArrayList<>();
        recorded.forEach((p, r) ->
                changes.add(new EloChange(p.getName(), r[0], p.getElo(), p.getRank(), r[1] == 1)));
        return changes;
    }

    /** Anzahl der Plätze, die Grandmaster werden können (Platz 1 kann zusätzlich Challenger werden). */
    static final int APEX_SLOTS = 3;

    /**
     * Vergibt Grandmaster und Challenger nach der Platzierung (Elo, bei Gleichstand mehr Spiele, dann Name):
     * Platz 1 wird Challenger ab 100 Master-LP, sonst Grandmaster ab 50 Master-LP;
     * Plätze 2 und 3 werden Grandmaster ab 50 Master-LP. Alle anderen bleiben bei ihrem Rang nach Elo.
     */
    static void assignApexTiers(Collection<Profile> profiles) {
        List<Profile> sorted = new ArrayList<>(profiles);
        sorted.sort(Comparator.comparingInt(Profile::getElo).reversed()
                .thenComparing(Comparator.comparingInt(Profile::getGamesPlayed).reversed())
                .thenComparing(p -> Profile.keyOf(p.getName())));

        for (int i = 0; i < sorted.size(); i++) {
            Profile p = sorted.get(i);
            int masterLp = p.getElo() - Rank.MASTER_ELO;
            String apex = null;
            if (i == 0 && masterLp >= Rank.CHALLENGER_MIN_LP) apex = Rank.CHALLENGER;
            else if (i < APEX_SLOTS && masterLp >= Rank.GRANDMASTER_MIN_LP) apex = Rank.GRANDMASTER;
            p.setApexTier(apex);
        }
    }

    /** Elo-Schnitt eines Teams; ein Team ganz ohne Profile zählt als Gold IV. */
    private static double averageElo(Collection<Profile> team) {
        return team.stream().mapToInt(Profile::getElo).average().orElse(Rank.START_ELO);
    }

    /**
     * Liefert die Profile zu den Namen eines Teams (ohne Platzhalter) mit ihrer Rolle.
     * Die Rolle ergibt sich aus der Position, aber nur bei genau 5 Namen; sonst {@code null}.
     */
    private Map<Profile, Role> profilesWithRoles(List<String> team) {
        boolean rolesKnown = team.size() == Role.values().length;
        Set<String> seen = new HashSet<>();
        Map<Profile, Role> result = new LinkedHashMap<>();
        for (int i = 0; i < team.size(); i++) {
            String raw = team.get(i);
            if (raw == null) continue;
            String name = raw.trim();
            if (name.isEmpty() || PLACEHOLDER.matcher(name).matches()) continue;
            String key = Profile.keyOf(name);
            if (!seen.add(key)) continue;
            Role role = rolesKnown ? Role.values()[i] : null;
            repository.findByNameKey(key).ifPresent(p -> result.put(p, role));
        }
        return result;
    }

    /** Bilanz in einer Rolle oder auf einer Seite. */
    public record SplitStats(String key, int wins, int losses) {
        public int games() { return wins + losses; }
    }

    /**
     * Zusatzstatistik für die Spielerkarte. {@code trackedGames} kann kleiner als W+L des Profils sein,
     * weil Spiele von vor der Erfassung keine Rolle/Seite haben.
     */
    public record PlayerStats(long profileId, int trackedGames, List<SplitStats> roles, List<SplitStats> sides) {}

    public Optional<PlayerStats> statsOf(long profileId) {
        if (!repository.existsById(profileId)) return Optional.empty();

        Map<Role, int[]> byRole = new EnumMap<>(Role.class);   // Rolle → {wins, losses}
        Map<Side, int[]> bySide = new EnumMap<>(Side.class);
        for (Role r : Role.values()) byRole.put(r, new int[2]);
        for (Side s : Side.values()) bySide.put(s, new int[2]);

        List<MatchParticipation> games = participations.findByProfileId(profileId);
        for (MatchParticipation m : games) {
            int idx = m.isWin() ? 0 : 1;
            if (m.getRole() != null) byRole.get(m.getRole())[idx]++;
            bySide.get(m.getSide())[idx]++;
        }

        List<SplitStats> roles = new ArrayList<>();
        byRole.forEach((r, wl) -> roles.add(new SplitStats(r.name(), wl[0], wl[1])));
        List<SplitStats> sides = new ArrayList<>();
        bySide.forEach((s, wl) -> sides.add(new SplitStats(s.name(), wl[0], wl[1])));
        return Optional.of(new PlayerStats(profileId, games.size(), roles, sides));
    }

    /** Bilanz mit einem Mitspieler (gemeinsam im Team), aus Sicht des Spielers der Karte. */
    public record TeammateStats(long profileId, String name, int wins, int losses) {}

    /** Direkte Lane-Duelle in einer Rolle: beide Spieler hatten diese Rolle, in verschiedenen Teams. */
    public record RoleDuel(String role, int wins, int losses) {}

    /** Bilanz gegen einen Gegner: alle Spiele gegeneinander, davon die direkten Lane-Duelle pro Rolle. */
    public record OpponentStats(long profileId, String name, int wins, int losses, List<RoleDuel> duels) {}

    public record Constellations(long profileId, int trackedGames,
                                 List<TeammateStats> teammates, List<OpponentStats> opponents) {}

    /**
     * Mit- und Gegenspieler eines Profils über alle Spiele mit {@code matchKey}. Sortiert nach Anzahl Spiele,
     * dann Name. Spieler ohne Profil (Platzhalter) werden nicht erfasst und tauchen hier nicht auf.
     */
    public Optional<Constellations> constellationsOf(long profileId) {
        if (!repository.existsById(profileId)) return Optional.empty();

        Map<String, MatchParticipation> own = new HashMap<>();   // matchKey → eigener Eintrag
        for (MatchParticipation m : participations.findByProfileId(profileId)) {
            if (m.getMatchKey() != null) own.putIfAbsent(m.getMatchKey(), m);
        }

        Map<Long, int[]> withTeammate = new HashMap<>();             // Profil → {wins, losses}
        Map<Long, int[]> againstOpponent = new HashMap<>();
        Map<Long, Map<Role, int[]>> duels = new HashMap<>();
        if (!own.isEmpty()) {
            for (MatchParticipation other : participations.findByMatchKeyIn(own.keySet())) {
                if (other.getProfileId() == profileId) continue;
                MatchParticipation me = own.get(other.getMatchKey());
                int idx = me.isWin() ? 0 : 1;
                if (other.getSide() == me.getSide()) {
                    withTeammate.computeIfAbsent(other.getProfileId(), id -> new int[2])[idx]++;
                } else {
                    againstOpponent.computeIfAbsent(other.getProfileId(), id -> new int[2])[idx]++;
                    if (me.getRole() != null && me.getRole() == other.getRole()) {
                        duels.computeIfAbsent(other.getProfileId(), id -> new EnumMap<>(Role.class))
                                .computeIfAbsent(me.getRole(), r -> new int[2])[idx]++;
                    }
                }
            }
        }

        Set<Long> ids = new HashSet<>(withTeammate.keySet());
        ids.addAll(againstOpponent.keySet());
        Map<Long, String> names = new HashMap<>();
        repository.findAllById(ids).forEach(p -> names.put(p.getId(), p.getName()));

        List<TeammateStats> teammates = new ArrayList<>();
        withTeammate.forEach((id, wl) -> {
            if (names.containsKey(id)) teammates.add(new TeammateStats(id, names.get(id), wl[0], wl[1]));
        });
        teammates.sort(Comparator.comparingInt((TeammateStats t) -> t.wins() + t.losses()).reversed()
                .thenComparing(t -> Profile.keyOf(t.name())));

        List<OpponentStats> opponents = new ArrayList<>();
        againstOpponent.forEach((id, wl) -> {
            if (!names.containsKey(id)) return;
            List<RoleDuel> roleDuels = new ArrayList<>();
            duels.getOrDefault(id, Map.of()).forEach((role, d) -> roleDuels.add(new RoleDuel(role.name(), d[0], d[1])));
            roleDuels.sort(Comparator.comparing(d -> Role.valueOf(d.role())));
            opponents.add(new OpponentStats(id, names.get(id), wl[0], wl[1], roleDuels));
        });
        opponents.sort(Comparator.comparingInt((OpponentStats o) -> o.wins() + o.losses()).reversed()
                .thenComparing(o -> Profile.keyOf(o.name())));

        return Optional.of(new Constellations(profileId, own.size(), teammates, opponents));
    }

    /** Alle Profile (nach Name), mit Grandmaster/Challenger nach aktueller Platzierung und ihrer Geschichte. */
    public List<Profile> findAll() {
        List<Profile> all = repository.findAllByOrderByNameAsc();
        assignApexTiers(all);
        Map<Long, PlayerStory> stories = stories(all, participations.findAll());
        all.forEach(p -> p.setStory(stories.get(p.getId())));
        return all;
    }

    /** Spiele mit weniger Abstand als diesem gehören zum selben Spieleabend. */
    static final Duration NIGHT_GAP = Duration.ofHours(6);

    /** So viele letzte Ergebnisse zeigt das Leaderboard als Form. */
    static final int FORM_GAMES = 5;

    /**
     * Was das Leaderboard über einen Spieler erzählt.
     *
     * @param form        letzte Ergebnisse, älteste zuerst ("W" oder "L"), höchstens {@link #FORM_GAMES}
     * @param streak      aktuelle Serie: positiv = Siege in Folge, negativ = Niederlagen in Folge
     * @param nightGames  Spiele des Spielers am letzten Spieleabend
     * @param lpDelta     LP-Änderung am letzten Spieleabend; {@code null}, wenn unbekannt
     * @param placeDelta  gewonnene (positiv) oder verlorene Plätze seit Beginn des Abends; {@code null}, wenn
     *                    unbekannt oder der Spieler vorher keinen Platz hatte
     * @param newTonight  erste Spiele am letzten Abend, vorher ohne Platz
     * @param nightStart  erstes Spiel des letzten Spieleabends (für alle Spieler gleich), {@code null} ohne Spiele
     * @param nightEnd    letztes Spiel des letzten Spieleabends
     */
    public record PlayerStory(String form, int streak, int nightGames, Integer lpDelta, Integer placeDelta,
                              boolean newTonight, Instant nightStart, Instant nightEnd) {}

    /**
     * Form, Serie und Bewegung seit Beginn des letzten Spieleabends für alle Profile.
     * Der Abend sind alle Spiele am Ende, zwischen denen jeweils weniger als {@link #NIGHT_GAP} liegt.
     * Die Plätze werden wie im Leaderboard gezählt (Elo, mehr Spiele, Name; nur Spieler mit Spielen).
     * Die Bewegung ist nur bekannt, wenn jedes Spiel des Abends seine LP-Änderung gespeichert hat.
     */
    static Map<Long, PlayerStory> stories(Collection<Profile> profiles, Collection<MatchParticipation> games) {
        List<MatchParticipation> sorted = new ArrayList<>(games);
        sorted.sort(Comparator.comparing(MatchParticipation::getPlayedAt)
                .thenComparing(MatchParticipation::getId, Comparator.nullsLast(Comparator.naturalOrder())));

        // Beginn des letzten Abends: rückwärts, bis eine Lücke von NIGHT_GAP oder mehr kommt
        Instant nightStart = null, nightEnd = null;
        if (!sorted.isEmpty()) {
            nightEnd = sorted.get(sorted.size() - 1).getPlayedAt();
            nightStart = nightEnd;
            for (int i = sorted.size() - 1; i > 0; i--) {
                Instant earlier = sorted.get(i - 1).getPlayedAt();
                if (Duration.between(earlier, sorted.get(i).getPlayedAt()).compareTo(NIGHT_GAP) >= 0) break;
                nightStart = earlier;
            }
        }

        Map<Long, List<MatchParticipation>> byProfile = new HashMap<>();
        for (MatchParticipation m : sorted) byProfile.computeIfAbsent(m.getProfileId(), id -> new ArrayList<>()).add(m);

        boolean movementKnown = nightStart != null;
        Map<Long, int[]> night = new HashMap<>();   // Profil → {Spiele, LP} am Abend
        for (MatchParticipation m : sorted) {
            if (nightStart == null || m.getPlayedAt().isBefore(nightStart)) continue;
            if (m.getLpChange() == null) movementKnown = false;
            int[] n = night.computeIfAbsent(m.getProfileId(), id -> new int[2]);
            n[0]++;
            n[1] += m.getLpChange() == null ? 0 : m.getLpChange();
        }

        Map<Long, Integer> placeNow = places(profiles, p -> p.getElo(), Profile::getGamesPlayed);
        Map<Long, Integer> placeBefore = places(profiles,
                p -> p.getElo() - night.getOrDefault(p.getId(), new int[2])[1],
                p -> p.getGamesPlayed() - night.getOrDefault(p.getId(), new int[2])[0]);

        Map<Long, PlayerStory> result = new HashMap<>();
        for (Profile p : profiles) {
            List<MatchParticipation> own = byProfile.getOrDefault(p.getId(), List.of());
            StringBuilder form = new StringBuilder();
            for (MatchParticipation m : own.subList(Math.max(0, own.size() - FORM_GAMES), own.size())) {
                form.append(m.isWin() ? 'W' : 'L');
            }
            int streak = 0;
            for (int i = own.size() - 1; i >= 0; i--) {
                boolean win = own.get(i).isWin();
                if (streak != 0 && (streak > 0) != win) break;
                streak += win ? 1 : -1;
            }

            int[] n = night.getOrDefault(p.getId(), new int[2]);
            Integer now = placeNow.get(p.getId()), before = placeBefore.get(p.getId());
            boolean newTonight = movementKnown && now != null && before == null;
            Integer placeDelta = movementKnown && now != null && before != null ? before - now : null;
            Integer lpDelta = movementKnown ? n[1] : null;
            result.put(p.getId(), new PlayerStory(form.toString(), streak, n[0], lpDelta, placeDelta,
                    newTonight, nightStart, nightEnd));
        }
        return result;
    }

    /** Platz 1, 2, … nach Elo, dann mehr Spiele, dann Name – nur für Spieler mit mindestens einem Spiel. */
    private static Map<Long, Integer> places(Collection<Profile> profiles,
                                             java.util.function.ToIntFunction<Profile> elo,
                                             java.util.function.ToIntFunction<Profile> games) {
        List<Profile> ranked = new ArrayList<>();
        for (Profile p : profiles) if (games.applyAsInt(p) > 0) ranked.add(p);
        ranked.sort(Comparator.comparingInt(elo).reversed()
                .thenComparing(Comparator.comparingInt(games).reversed())
                .thenComparing(p -> Profile.keyOf(p.getName())));
        Map<Long, Integer> place = new HashMap<>();
        for (int i = 0; i < ranked.size(); i++) place.put(ranked.get(i).getId(), i + 1);
        return place;
    }
}
