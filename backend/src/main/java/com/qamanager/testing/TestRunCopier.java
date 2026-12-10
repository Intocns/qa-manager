package com.qamanager.testing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 런 하나의 회차별 시나리오·실행 항목을 다른 런으로 복사한다 (런 복제·업데이트 복제 공통). */
public final class TestRunCopier {

    private TestRunCopier() {}

    /**
     * keepResults 면 결과·메모·테스터·실행 시각과 시나리오 상태·결과·날짜까지 가져간다.
     * qaIdMap: 원본 QA id → 새 QA id (없는 id 는 원본 QA 링크를 그대로 둔다).
     */
    public static void copyItems(TestRunSuiteRepository suiteRepository, TestRunCaseRepository caseRepository,
                                 Long sourceRunId, Long targetRunId, boolean keepResults, Map<Long, Long> qaIdMap) {
        Map<Long, Long> runSuiteIdMap = new HashMap<>();
        for (TestRunSuite s : suiteRepository.findByRunIdOrderBySortOrderAscIdAsc(sourceRunId)) {
            runSuiteIdMap.put(s.getId(), suiteRepository.save(TestRunSuite.copyOf(s, targetRunId, keepResults)).getId());
        }
        List<TestRunCase> items = new ArrayList<>();
        for (TestRunCase c : caseRepository.findByRunIdOrderBySortOrderAscIdAsc(sourceRunId)) {
            Long qaItemId = c.getQaItemId() == null ? null : qaIdMap.getOrDefault(c.getQaItemId(), c.getQaItemId());
            Long runSuiteId = c.getRunSuiteId() == null ? null : runSuiteIdMap.get(c.getRunSuiteId());
            items.add(TestRunCase.copyOf(c, targetRunId, runSuiteId, keepResults, qaItemId));
        }
        caseRepository.saveAll(items);
    }
}
