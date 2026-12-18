package com.qamanager.testing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TestCaseHistoryRepository extends JpaRepository<TestCaseHistory, Long> {
    /** 최신 수정부터 */
    List<TestCaseHistory> findByCaseIdOrderByIdDesc(Long caseId);
}
