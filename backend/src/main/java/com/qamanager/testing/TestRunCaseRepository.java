package com.qamanager.testing;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface TestRunCaseRepository extends JpaRepository<TestRunCase, Long> {
    List<TestRunCase> findByRunIdOrderBySortOrderAscIdAsc(Long runId);

    List<TestRunCase> findByCaseIdIn(Collection<Long> caseIds);

    /** [런 id, 플랫폼(null = 공통), 결과, 항목 수] */
    @Query("""
        select c.runId, c.platform, c.result, count(c) from TestRunCase c
        where c.runId in :runIds group by c.runId, c.platform, c.result
        """)
    List<Object[]> countResultsByRunIds(@Param("runIds") Collection<Long> runIds);

    interface SuiteResultCount {
        Long getRunSuiteId();
        String getPlatform();
        String getResult();
        Long getCnt();
    }

    /** 런 시나리오 × 플랫폼 × 결과별 항목 수 (담당자 할 일) */
    @Query("""
        select c.runSuiteId as runSuiteId, c.platform as platform, c.result as result, count(c) as cnt
        from TestRunCase c where c.runSuiteId in :runSuiteIds
        group by c.runSuiteId, c.platform, c.result order by c.platform
        """)
    List<SuiteResultCount> countBySuitePlatformResult(@Param("runSuiteIds") Collection<Long> runSuiteIds);

    /** [런 시나리오 id, 플랫폼(null = 공통)] */
    @Query("select distinct c.runSuiteId, c.platform from TestRunCase c where c.runSuiteId in :runSuiteIds")
    List<Object[]> findPlatformsBySuites(@Param("runSuiteIds") Collection<Long> runSuiteIds);

    /** [런 시나리오 id, 미수행 항목 id, 플랫폼(null = 공통)] — 런 안 순서대로 */
    @Query("""
        select c.runSuiteId, c.id, c.platform from TestRunCase c
        where c.runSuiteId in :runSuiteIds and c.result = 'PENDING' order by c.sortOrder, c.id
        """)
    List<Object[]> findPendingIdsBySuites(@Param("runSuiteIds") Collection<Long> runSuiteIds);
}
