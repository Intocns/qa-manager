package com.qamanager.testing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 런 하나의 회차별 시나리오·실행 항목을 다른 런으로 복사한다 (런 복제·업데이트 복제 공통). */
public final class TestRunCopier {

    private TestRunCopier() {}

    /**
     * keepResults 면 결과·메모·테스터·실행 시각과 시나리오 상태·결과·날짜까지 가져간다.
     * qaIdMap: 원본 QA id → 새 QA id (없는 id 는 원본 QA 링크를 그대로 둔다).
     * latestCases 를 넘기면 원본 이후 수정된 TC 는 최신 내용으로 바꾸고 결과를 대기로 되돌린 뒤 '수정됨' 표시를 남긴다
     * (삭제된 케이스는 옛 스냅샷 유지). null 이면 스냅샷 그대로.
     */
    public static void copyItems(TestRunSuiteRepository suiteRepository, TestRunCaseRepository caseRepository,
                                 Long sourceRunId, Long targetRunId, boolean keepResults, Map<Long, Long> qaIdMap,
                                 TestCaseRepository latestCases) {
        Map<Long, Long> runSuiteIdMap = new HashMap<>();
        for (TestRunSuite s : suiteRepository.findByRunIdOrderBySortOrderAscIdAsc(sourceRunId)) {
            runSuiteIdMap.put(s.getId(), suiteRepository.save(TestRunSuite.copyOf(s, targetRunId, keepResults)).getId());
        }
        List<TestRunCase> sources = caseRepository.findByRunIdOrderBySortOrderAscIdAsc(sourceRunId);
        Map<Long, TestCase> latest = latestCases == null ? Map.of()
            : latestCases.findAllById(sources.stream().map(TestRunCase::getCaseId).filter(java.util.Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(TestCase::getId, Function.identity()));
        List<TestRunCase> items = new ArrayList<>();
        for (TestRunCase c : sources) {
            Long qaItemId = c.getQaItemId() == null ? null : qaIdMap.getOrDefault(c.getQaItemId(), c.getQaItemId());
            Long runSuiteId = c.getRunSuiteId() == null ? null : runSuiteIdMap.get(c.getRunSuiteId());
            TestCase current = c.getCaseId() == null ? null : latest.get(c.getCaseId());
            boolean updated = current != null && !c.sameSnapshot(current);
            // 수정된 TC 는 결과를 유지하더라도 대기로 되돌린다 — 이전 결과는 옛 내용 기준이라
            TestRunCase copy = TestRunCase.copyOf(c, targetRunId, runSuiteId, keepResults && !updated, qaItemId);
            if (updated) copy.markCaseUpdated(current);
            items.add(copy);
        }
        caseRepository.saveAll(items);
    }
}
