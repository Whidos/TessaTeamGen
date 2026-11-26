package com.example.TeamGen;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ProfileRepository extends JpaRepository<Profile, Long> {

    Optional<Profile> findByNameKey(String nameKey);

    Optional<Profile> findByPuuid(String puuid);

    List<Profile> findAllByOrderByNameAsc();
}
