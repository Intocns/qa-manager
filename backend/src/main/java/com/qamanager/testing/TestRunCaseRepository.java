package com.qamanager.testing;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TestRunCaseRepository extends JpaRepository<TestRunCase, Long> {
    List<TestRunCase> findByRunIdOrderBySortOrderAscIdAsc(Long runId);

    /** 결과를 고칠 때 — 정·부가 동시에 저장해도 서로의 칸을 옛 값으로 덮어쓰지 않게 잠근다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from TestRunCase c where c.id = :id")
    Optional<TestRunCase> findForUpdateById(@Param("id") Long id);

    List<TestRunCase> findByCaseIdIn(Collection<Long> caseIds);

    /**
     * 종료되지 않은 런에 들어 있는 이 케이스의 실행 항목 — TC 를 고칠 때 내용을 맞추고 결과를 초기화하려고 잠가서 읽는다
     * (결과 저장과 겹쳐도 한쪽이 사라지지 않게 {@link #findForUpdateById} 와 같은 잠금).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select c from TestRunCase c
        where c.caseId = :caseId and c.runId in (select r.id from TestRun r where r.closedAt is null)
        order by c.runId, c.sortOrder, c.id
        """)
    List<TestRunCase> findOpenByCaseIdForUpdate(@Param("caseId") Long caseId);

    /** [런 id, 플랫폼(null = 공통), 결과, 항목 수] */
    @Query("""
        select c.runId, c.platform, c.result, count(c) from TestRunCase c
        where c.runId in :runIds group by c.runId, c.platform, c.result
        """)
    List<Object[]> countResultsByRunIds(@Param("runIds") Collection<Long> runIds);

    interface SuiteResultCount {
        Long getRunSuiteId();
        String getPlatform();
        /** 정·부를 합친 결과 */
        String getResult();
        String getMainResult();
        String getSubResult();
        Long getCnt();
    }

    /** 런 시나리오 × 플랫폼 × 결과별 항목 수 (담당자 할 일) */
    @Query("""
        select c.runSuiteId as runSuiteId, c.platform as platform, c.result as result,
               c.mainResult as mainResult, c.subResult as subResult, count(c) as cnt
        from TestRunCase c where c.runSuiteId in :runSuiteIds
        group by c.runSuiteId, c.platform, c.result, c.mainResult, c.subResult order by c.platform
        """)
    List<SuiteResultCount> countBySuitePlatformResult(@Param("runSuiteIds") Collection<Long> runSuiteIds);

    /** [런 시나리오 id, 플랫폼(null = 공통)] */
    @Query("select distinct c.runSuiteId, c.platform from TestRunCase c where c.runSuiteId in :runSuiteIds")
    List<Object[]> findPlatformsBySuites(@Param("runSuiteIds") Collection<Long> runSuiteIds);

    /** [런 시나리오 id, 항목 id, 플랫폼(null = 공통), 정 결과, 부 결과] — 한 칸이라도 미수행인 항목, 런 안 순서대로 */
    @Query("""
        select c.runSuiteId, c.id, c.platform, c.mainResult, c.subResult from TestRunCase c
        where c.runSuiteId in :runSuiteIds and (c.mainResult = 'PENDING' or c.subResult = 'PENDING') order by c.sortOrder, c.id
        """)
    List<Object[]> findPendingIdsBySuites(@Param("runSuiteIds") Collection<Long> runSuiteIds);
}
