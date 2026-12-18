package com.qamanager.testing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.LocalDateTime;

/** 테스트 케이스 수정 한 번의 기록 — 바뀐 항목과, 그 수정으로 결과를 초기화한 진행 중 런의 실행 항목. */
@Getter
@Entity
@Table(name = "test_case_history")
public class TestCaseHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    /** 수정한 멤버. 알 수 없으면 null */
    @Column(name = "member_id")
    private Long memberId;

    /** [{ field, before, after }] */
    @Column(name = "changes_json", nullable = false, columnDefinition = "LONGTEXT")
    private String changesJson;

    /** [{ runId, runName, platform, branchLabel, mainResult, subResult }]. 초기화한 항목이 없으면 null */
    @Column(name = "resets_json", columnDefinition = "LONGTEXT")
    private String resetsJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected TestCaseHistory() {}

    public TestCaseHistory(Long caseId, Long memberId, String changesJson, String resetsJson) {
        this.caseId = caseId;
        this.memberId = memberId;
        this.changesJson = changesJson;
        this.resetsJson = resetsJson;
        this.createdAt = LocalDateTime.now();
    }
}
