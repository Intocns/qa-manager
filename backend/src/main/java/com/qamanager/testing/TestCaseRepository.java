package com.qamanager.testing;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TestCaseRepository extends JpaRepository<TestCase, Long> {
    List<TestCase> findByProjectIdOrderByIdAsc(Long projectId);
    List<TestCase> findByProjectIdOrderBySortOrderAscIdAsc(Long projectId);
    List<TestCase> findBySuiteId(Long suiteId);

    @Query("select coalesce(max(c.sortOrder), 0) from TestCase c where c.projectId = :projectId")
    int maxSortOrder(@Param("projectId") Long projectId);
    List<TestCase> findByFlowId(Long flowId);
    List<TestCase> findByIdIn(List<Long> ids);
}
