package com.qamanager.testing;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 런 하나의 회차별 시나리오·실행 항목을 다른 런으로 복사한다 (런 복제·업데이트 복제 공통). */
public final class TestRunCopier {

    private TestRunCopier() {}

    /**
     * keepResults 면 결과·메모·테스터·실행 시각과 시나리오 상태·결과·날짜까지 가져간다.
     * qaIdMap: 원본 QA id → 새 QA id (없는 id 는 원본 QA 링크를 그대로 둔다).
     * 케이스 내용은 원본 런의 스냅샷이 아니라 지금 TC 내용으로 채운다 (삭제된 TC 는 옛 스냅샷 유지).
     * 수행 내용(제목·사전 조건·테스트 데이터·스텝)이 원본 런 이후 바뀐 항목은 keepResults 여도 대기로 시작한다 —
     * 이전 결과는 옛 내용을 기준으로 한 것이라서. 그런 항목에는 '수정됨' 표시를 남긴다.
     */
    public static void copyItems(TestRunSuiteRepository suiteRepository, TestRunCaseRepository caseRepository,
                                 Long sourceRunId, Long targetRunId, boolean keepResults, Map<Long, Long> qaIdMap,
                                 TestCaseRepository latestCases) {
        Map<Long, Long> runSuiteIdMap = new HashMap<>();
        for (TestRunSuite s : suiteRepository.findByRunIdOrderBySortOrderAscIdAsc(sourceRunId)) {
            runSuiteIdMap.put(s.getId(), suiteRepository.save(TestRunSuite.copyOf(s, targetRunId, keepResults)).getId());
        }
        List<TestRunCase> sources = caseRepository.findByRunIdOrderBySortOrderAscIdAsc(sourceRunId);
        Map<Long, TestCase> latest = new HashMap<>();
        latestCases.findAllById(sources.stream().map(TestRunCase::getCaseId).filter(Objects::nonNull).distinct().toList())
            .forEach(tc -> latest.put(tc.getId(), tc));
        List<TestRunCase> items = new ArrayList<>();
        for (TestRunCase c : sources) {
            Long qaItemId = c.getQaItemId() == null ? null : qaIdMap.getOrDefault(c.getQaItemId(), c.getQaItemId());
            Long runSuiteId = c.getRunSuiteId() == null ? null : runSuiteIdMap.get(c.getRunSuiteId());
            TestCase current = c.getCaseId() == null ? null : latest.get(c.getCaseId());
            boolean contentChanged = current != null && TestingService.contentChanged(c, current);
            TestRunCase copy = TestRunCase.copyOf(c, targetRunId, runSuiteId, keepResults && !contentChanged, qaItemId);
            if (contentChanged) copy.markCaseUpdated(current, Objects.requireNonNullElseGet(current.getUpdatedAt(), LocalDateTime::now));
            else if (current != null) copy.refreshSnapshot(current);
            items.add(copy);
        }
        caseRepository.saveAll(items);
    }
}
