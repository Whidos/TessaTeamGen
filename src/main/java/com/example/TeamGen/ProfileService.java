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

        List<EloChange> changes = new ArrayList<>();
        for (Profile p : winnerProfiles) {
            boolean placement = p.isInPlacements();
            changes.add(new EloChange(p.getName(), p.recordWin(lp), p.getElo(), p.getRank(), placement));
        }
        for (Profile p : loserProfiles) {
            boolean placement = p.isInPlacements();
            changes.add(new EloChange(p.getName(), p.recordLoss(lp), p.getElo(), p.getRank(), placement));
        }
        return changes;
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

    public List<Profile> findAll() {
        return repository.findAllByOrderByNameAsc();
    }
}
