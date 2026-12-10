package com.qamanager.projectupdate;

import com.qamanager.common.ApiException;
import com.qamanager.qa.item.QaItem;
import com.qamanager.qa.item.QaItemImage;
import com.qamanager.qa.item.QaItemRepository;
import com.qamanager.testing.TestRun;
import com.qamanager.testing.TestRunCase;
import com.qamanager.testing.TestRunCaseRepository;
import com.qamanager.testing.TestRunRepository;
import com.qamanager.testing.TestRunSuite;
import com.qamanager.testing.TestRunSuiteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 업데이트 복제. 원본과 같은 프로젝트에 새 업데이트(진행중)를 만들고 테스트 런을 옮겨 담는다.
 * QA 항목과 실행 결과는 요청 옵션에 따라 복제한다.
 * QA 복제는 알림·GitHub 이슈를 만들지 않도록 QA 생성 이벤트를 발행하지 않는다.
 */
@Service
public class UpdateDuplicateService {

    private final ProjectUpdateRepository updateRepository;
    private final QaItemRepository qaRepository;
    private final TestRunRepository runRepository;
    private final TestRunCaseRepository runCaseRepository;
    private final TestRunSuiteRepository runSuiteRepository;

    public UpdateDuplicateService(ProjectUpdateRepository updateRepository,
                                  QaItemRepository qaRepository,
                                  TestRunRepository runRepository,
                                  TestRunCaseRepository runCaseRepository,
                                  TestRunSuiteRepository runSuiteRepository) {
        this.updateRepository = updateRepository;
        this.qaRepository = qaRepository;
        this.runRepository = runRepository;
        this.runCaseRepository = runCaseRepository;
        this.runSuiteRepository = runSuiteRepository;
    }

    @Transactional
    public UpdateDto.Response duplicate(Long sourceId, UpdateDto.DuplicateRequest req) {
        ProjectUpdate source = updateRepository.findById(sourceId)
            .orElseThrow(() -> ApiException.notFound("업데이트를 찾을 수 없습니다. id=" + sourceId));
        Long projectId = source.getProject().getId();

        // 새 업데이트는 목록 맨 위에 노출 (create 와 같은 규칙)
        int sortOrder = updateRepository.findFirstByProjectIdOrderBySortOrderAsc(projectId)
            .map(top -> top.getSortOrder() - 1).orElse(0);
        String description = req.description() != null ? req.description() : source.getDescription();
        ProjectUpdate copy = updateRepository.save(new ProjectUpdate(
            source.getProject(), req.version().trim(), req.title().trim(), description,
            UpdateStatus.IN_PROGRESS, sortOrder));

        Map<Long, Long> qaIdMap = req.copyQaItems() ? copyQaItems(sourceId, copy) : Map.of();
        copyRuns(sourceId, copy.getId(), req.copyTestResults(), qaIdMap);
        return UpdateDto.Response.from(copy);
    }

    /** @return 원본 QA id → 복제된 QA id */
    private Map<Long, Long> copyQaItems(Long sourceId, ProjectUpdate target) {
        Map<Long, Long> idMap = new HashMap<>();
        for (QaItem src : qaRepository.findAllByProjectUpdateIdOrderByIdAsc(sourceId)) {
            QaItem item = new QaItem(target, src.getTitle(), src.getDescription(), src.getCategory(),
                src.getStatus(), src.getTester(), src.getAssignee1(), src.getAssignee2(), src.getPriority());
            item.replaceImages(src.getImages().stream().map(QaItemImage::getImageUrl).toList());
            idMap.put(src.getId(), qaRepository.save(item).getId());
        }
        return idMap;
    }

    private void copyRuns(Long sourceId, Long targetId, boolean keepResults, Map<Long, Long> qaIdMap) {
        for (TestRun src : runRepository.findByUpdateIdOrderByIdAsc(sourceId)) {
            TestRun run = runRepository.save(TestRun.copyOf(src, targetId, keepResults));
            Map<Long, Long> runSuiteIdMap = new HashMap<>();
            for (TestRunSuite s : runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(src.getId())) {
                runSuiteIdMap.put(s.getId(), runSuiteRepository.save(TestRunSuite.copyOf(s, run.getId(), keepResults)).getId());
            }
            List<TestRunCase> items = new ArrayList<>();
            for (TestRunCase c : runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(src.getId())) {
                // QA 도 복제했으면 복제본을 가리키고, 아니면 원본 QA 링크를 유지한다.
                Long qaItemId = c.getQaItemId() == null ? null : qaIdMap.getOrDefault(c.getQaItemId(), c.getQaItemId());
                Long runSuiteId = c.getRunSuiteId() == null ? null : runSuiteIdMap.get(c.getRunSuiteId());
                items.add(TestRunCase.copyOf(c, run.getId(), runSuiteId, keepResults, qaItemId));
            }
            runCaseRepository.saveAll(items);
        }
    }
}
