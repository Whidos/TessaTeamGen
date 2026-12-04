package com.example.TeamGen;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Testmodus: Beim Start wird der Stand aller Profile gesichert. Beim Beenden werden
 * im Testmodus angelegte Profile gelöscht, die W/L-Statistik aller anderen zurückgesetzt und die im Testmodus
 * gewerteten Spiele (Rolle/Seite) entfernt.
 */
@Service
public class TestModeService {

    private final TestModeRepository testModeRepository;
    private final ProfileRepository profileRepository;
    private final MatchParticipationRepository participationRepository;

    public TestModeService(TestModeRepository testModeRepository, ProfileRepository profileRepository,
                           MatchParticipationRepository participationRepository) {
        this.testModeRepository = testModeRepository;
        this.profileRepository = profileRepository;
        this.participationRepository = participationRepository;
    }

    public boolean isActive() {
        return testModeRepository.existsById(TestModeState.SINGLETON_ID);
    }

    /** Startet den Testmodus. Ist er schon aktiv, passiert nichts (der ursprüngliche Snapshot bleibt). */
    @Transactional
    public void activate() {
        if (isActive()) return;
        Map<Long, TestModeState.Stats> snapshot = new HashMap<>();
        for (Profile p : profileRepository.findAll()) {
            snapshot.put(p.getId(), new TestModeState.Stats(p.getWins(), p.getLosses(), p.getElo()));
        }
        testModeRepository.save(new TestModeState(snapshot));
    }

    /** Beendet den Testmodus und verwirft alle Änderungen seit dem Start. */
    @Transactional
    public void deactivate() {
        TestModeState state = testModeRepository.findById(TestModeState.SINGLETON_ID).orElse(null);
        if (state == null) return;

        // Im Testmodus gewertete Spiele (Rolle/Seite) verwerfen, auch die der gleich gelöschten Profile
        participationRepository.deleteTestModeParticipations();

        Map<Long, TestModeState.Stats> snapshot = state.getSnapshot();
        List<Profile> all = profileRepository.findAll();
        for (Profile p : all) {
            TestModeState.Stats before = snapshot.get(p.getId());
            if (before == null) {
                profileRepository.delete(p);
            } else {
                p.restoreStats(before.getWins(), before.getLosses(), before.getEloOr(Rank.START_ELO));
            }
        }
        testModeRepository.delete(state);
    }
}
