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

    public List<Profile> findAll() {
        return repository.findAllByOrderByNameAsc();
    }
}
