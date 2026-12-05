package com.example.TeamGen;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface MatchParticipationRepository extends JpaRepository<MatchParticipation, Long> {

    List<MatchParticipation> findByProfileId(Long profileId);

    /** Alle Spieler der angegebenen Spiele. */
    List<MatchParticipation> findByMatchKeyIn(Collection<String> matchKeys);

    List<MatchParticipation> findByMatchKeyIsNullOrderByIdAsc();

    boolean existsByGameId(Long gameId);

    /** In der App live gewertete Spiele (nicht nachgetragen) in einem Zeitraum. */
    List<MatchParticipation> findByGameIdIsNullAndPlayedAtBetween(Instant from, Instant to);

    @Modifying
    @Query("delete from MatchParticipation m where m.testMode = true")
    void deleteTestModeParticipations();
}
