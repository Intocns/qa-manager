package com.qamanager.testing;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface TestRunSuiteRepository extends JpaRepository<TestRunSuite, Long> {
    List<TestRunSuite> findByRunIdOrderBySortOrderAscIdAsc(Long runId);

    /** 종료되지 않은 런에서 이 멤버가 담당자(정·부)나 확인자인 시나리오 */
    @Query("""
        select s from TestRunSuite s
        where s.runId in (select r.id from TestRun r where r.closedAt is null)
          and (s.ownerMainId = :memberId or s.ownerSubId = :memberId or s.reviewerId = :memberId)
        order by s.runId desc, s.sortOrder, s.id
        """)
    List<TestRunSuite> findOpenByMember(@Param("memberId") Long memberId);

    /** [런 id, 담당자(정) id 또는 null] — 시나리오 순서대로 */
    @Query("select s.runId, s.ownerMainId from TestRunSuite s where s.runId in :runIds order by s.sortOrder, s.id")
    List<Object[]> findMainOwnersByRunIds(@Param("runIds") Collection<Long> runIds);
}
