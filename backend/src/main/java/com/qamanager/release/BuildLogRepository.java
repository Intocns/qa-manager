package com.qamanager.release;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BuildLogRepository extends JpaRepository<BuildLog, Long> {
    Optional<BuildLog> findByCommitSha(String commitSha);
}
