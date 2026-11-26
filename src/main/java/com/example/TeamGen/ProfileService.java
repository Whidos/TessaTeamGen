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

    @Transactional
    public void recordResult(Collection<String> winners, Collection<String> losers) {
        ensureProfiles(winners);
        ensureProfiles(losers);
        for (Profile p : profilesOf(winners)) p.recordWin();
        for (Profile p : profilesOf(losers)) p.recordLoss();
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
