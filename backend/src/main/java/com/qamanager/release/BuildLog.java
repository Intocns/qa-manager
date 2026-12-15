package com.qamanager.release;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** 배포된 빌드 한 건. id 가 빌드 번호다. */
@Entity
@Table(name = "build_log")
public class BuildLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "commit_sha", nullable = false, length = 40, unique = true)
    private String commitSha;

    @Column(name = "deployed_at", nullable = false)
    private LocalDateTime deployedAt;

    protected BuildLog() {}

    public BuildLog(String commitSha, LocalDateTime deployedAt) {
        this.commitSha = commitSha;
        this.deployedAt = deployedAt;
    }

    public Long getId() { return id; }
    public String getCommitSha() { return commitSha; }
    public LocalDateTime getDeployedAt() { return deployedAt; }
}
