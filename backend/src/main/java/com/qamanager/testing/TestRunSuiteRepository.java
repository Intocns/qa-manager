package com.qamanager.testing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TestRunSuiteRepository extends JpaRepository<TestRunSuite, Long> {
    List<TestRunSuite> findByRunIdOrderBySortOrderAscIdAsc(Long runId);
}
