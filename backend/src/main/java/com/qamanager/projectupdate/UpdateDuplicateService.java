package com.qamanager.projectupdate;

import com.qamanager.common.ApiException;
import com.qamanager.member.TeamMember;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.qa.item.QaHistory;
import com.qamanager.qa.item.QaHistoryRepository;
import com.qamanager.qa.item.QaItem;
import com.qamanager.qa.item.QaItemRepository;
import com.qamanager.qa.shared.QaStatus;
import com.qamanager.testing.TestCaseRepository;
import com.qamanager.testing.TestRun;
import com.qamanager.testing.TestRunCopier;
import com.qamanager.testing.TestRunCaseRepository;
import com.qamanager.testing.TestRunRepository;
import com.qamanager.testing.TestRunSuiteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 업데이트 복제. 원본과 같은 프로젝트에 새 업데이트(진행중)를 만들고 테스트 런을 옮겨 담는다.
 * 실행 결과는 옵션에 따라 복제하고, QA 는 복제하지 않고 옵션에 따라 미해결 QA 를 새 업데이트로 이관한다
 * (같은 버그를 다음 패치로 넘기는 것 — QA 번호·코멘트·이력·GitHub 이슈가 그대로 따라간다).
 * 이관은 QA 이력에 업데이트 이동만 남기고 알림은 보내지 않는다.
 */
@Service
public class UpdateDuplicateService {

    private final ProjectUpdateRepository updateRepository;
    private final QaItemRepository qaRepository;
    private final TestRunRepository runRepository;
    private final TestRunCaseRepository runCaseRepository;
    private final TestRunSuiteRepository runSuiteRepository;
    private final TestCaseRepository caseRepository;
    private final QaHistoryRepository historyRepository;
    private final TeamMemberRepository memberRepository;

    public UpdateDuplicateService(ProjectUpdateRepository updateRepository,
                                  QaItemRepository qaRepository,
                                  TestRunRepository runRepository,
                                  TestRunCaseRepository runCaseRepository,
                                  TestRunSuiteRepository runSuiteRepository,
                                  TestCaseRepository caseRepository,
                                  QaHistoryRepository historyRepository,
                                  TeamMemberRepository memberRepository) {
        this.updateRepository = updateRepository;
        this.qaRepository = qaRepository;
        this.runRepository = runRepository;
        this.runCaseRepository = runCaseRepository;
        this.runSuiteRepository = runSuiteRepository;
        this.caseRepository = caseRepository;
        this.historyRepository = historyRepository;
        this.memberRepository = memberRepository;
    }

    @Transactional
    public UpdateDto.Response duplicate(Long sourceId, UpdateDto.DuplicateRequest req, Long memberId) {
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

        if (req.moveQaItems()) moveQaItems(source, copy, memberId);
        copyRuns(sourceId, copy.getId(), req.copyTestResults());
        return UpdateDto.Response.from(copy);
    }

    /** 확인완료가 아닌 QA 를 새 업데이트로 옮긴다. QA 를 손으로 옮길 때와 같은 이력을 남긴다. */
    private void moveQaItems(ProjectUpdate source, ProjectUpdate target, Long memberId) {
        TeamMember changedBy = memberId == null ? null : memberRepository.getReferenceById(memberId);
        List<QaHistory> moves = new ArrayList<>();
        for (QaItem q : qaRepository.findAllByProjectUpdateIdOrderByIdAsc(source.getId())) {
            if (q.getStatus() == QaStatus.CONFIRMED) continue;
            moves.add(new QaHistory(q, "update", source.getVersion(), target.getVersion(), changedBy,
                source.getId(), target.getId()));
            q.setProjectUpdate(target);
        }
        historyRepository.saveAll(moves);
    }

    /** 실행 항목의 QA 링크는 그대로 둔다 — 이관한 QA 는 번호가 같아 새 업데이트의 런에서도 같은 QA 를 가리킨다. */
    private void copyRuns(Long sourceId, Long targetId, boolean keepResults) {
        for (TestRun src : runRepository.findByUpdateIdOrderByIdAsc(sourceId)) {
            TestRun run = runRepository.save(TestRun.copyOf(src, targetId, keepResults));
            TestRunCopier.copyItems(runSuiteRepository, runCaseRepository, src.getId(), run.getId(), keepResults, Map.of(), caseRepository);
        }
    }
}
