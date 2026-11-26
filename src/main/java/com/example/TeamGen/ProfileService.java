package com.example.TeamGen;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

@Service
public class ProfileService {

    /** Platzhalter, die das Frontend für leere Felder einsetzt – dafür wird kein Profil angelegt. */
    private static final Pattern PLACEHOLDER = Pattern.compile("(?i)player \\d+");

    private final ProfileRepository repository;

    public ProfileService(ProfileRepository repository) {
        this.repository = repository;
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
            // Name gehört einem anderen Account, der sich inzwischen umbenannt hat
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
     */
    @Transactional
    public List<EloChange> recordResult(Collection<String> winners, Collection<String> losers) {
        List<Profile> winnerProfiles = profilesOf(winners);
        List<Profile> loserProfiles = profilesOf(losers);
        int lp = Elo.change(averageElo(winnerProfiles), averageElo(loserProfiles));

        Map<Profile, int[]> recorded = new LinkedHashMap<>();   // Profil → {lpChange, placement ? 1 : 0}
        for (Profile p : winnerProfiles) {
            boolean placement = p.isInPlacements();
            recorded.put(p, new int[] { p.recordWin(lp), placement ? 1 : 0 });
        }
        for (Profile p : loserProfiles) {
            boolean placement = p.isInPlacements();
            recorded.put(p, new int[] { p.recordLoss(lp), placement ? 1 : 0 });
        }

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
    private static double averageElo(List<Profile> team) {
        return team.stream().mapToInt(Profile::getElo).average().orElse(Rank.START_ELO);
    }

    /** Liefert die Profile zu den Namen (ohne Platzhalter). */
    private List<Profile> profilesOf(Collection<String> names) {
        Map<String, Profile> result = new LinkedHashMap<>();
        for (String raw : names) {
            if (raw == null) continue;
            String name = raw.trim();
            if (name.isEmpty() || PLACEHOLDER.matcher(name).matches()) continue;
            String key = Profile.keyOf(name);
            if (result.containsKey(key)) continue;
            repository.findByNameKey(key).ifPresent(p -> result.put(key, p));
        }
        return new ArrayList<>(result.values());
    }

    /** Alle Profile (nach Name), mit Grandmaster/Challenger nach aktueller Platzierung. */
    public List<Profile> findAll() {
        List<Profile> all = repository.findAllByOrderByNameAsc();
        assignApexTiers(all);
        return all;
    }
}
