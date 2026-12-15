package com.qamanager.testing;

import com.qamanager.common.ApiException;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.projectupdate.ProjectUpdate;
import com.qamanager.projectupdate.ProjectUpdateRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 런 시나리오의 담당자(정·부)·확인자 — 지정, 새로 지정된 사람에게 알림, 로그인한 사람의 할 일. */
@Service
@Transactional(readOnly = true)
public class TestAssignmentService {

    private static final String PENDING = TestRunCase.Result.PENDING.name();

    private final TestRunRepository runRepository;
    private final TestRunSuiteRepository runSuiteRepository;
    private final TestRunCaseRepository runCaseRepository;
    private final ProjectUpdateRepository updateRepository;
    private final TeamMemberRepository memberRepository;
    private final ApplicationEventPublisher events;

    public TestAssignmentService(TestRunRepository runRepository,
                                 TestRunSuiteRepository runSuiteRepository,
                                 TestRunCaseRepository runCaseRepository,
                                 ProjectUpdateRepository updateRepository,
                                 TeamMemberRepository memberRepository,
                                 ApplicationEventPublisher events) {
        this.runRepository = runRepository;
        this.runSuiteRepository = runSuiteRepository;
        this.runCaseRepository = runCaseRepository;
        this.updateRepository = updateRepository;
        this.memberRepository = memberRepository;
        this.events = events;
    }

    /* ─────────────── 지정 ─────────────── */

    /** 시나리오 하나의 담당자 값. 바꾸기 전 값을 남겨 두고 새로 지정된 사람을 가려내는 데도 쓴다. */
    public record Assignees(Long ownerMainId, Long ownerSubId, Long reviewerId) {
        static Assignees of(TestRunSuite s) {
            return new Assignees(s.getOwnerMainId(), s.getOwnerSubId(), s.getReviewerId());
        }

        private boolean isOwner(Long memberId) {
            return memberId.equals(ownerMainId) || memberId.equals(ownerSubId);
        }
    }

    /** 바뀐 시나리오와 바꾸기 전 담당자 */
    public record Change(TestRunSuite suite, Assignees before) {}

    /** 한 사람에게 새로 맡겨진 시나리오 이름들 */
    public record Assigned(List<String> suiteNames, boolean owner, boolean reviewer) {}

    /** 담당자·확인자로 새로 지정됨 (멤버 id → 맡은 내용). 한 번의 지정에 사람마다 하나로 묶는다. */
    public record TestRunAssignedEvent(Long actorMemberId, Long projectId, Long runId, String runName,
                                       Map<Long, Assigned> assignedByMember) {}

    /** 여러 시나리오의 담당자를 한 번에 지정한다. 보내지 않은(null) 역할은 그대로, 0 은 해제. */
    @Transactional
    public List<TestingDto.RunSuiteResponse> assign(Long runId, TestingDto.AssigneesUpdateRequest req, Long actorId) {
        TestRun run = runRepository.findById(runId)
            .orElseThrow(() -> ApiException.notFound("테스트 런을 찾을 수 없습니다."));
        if (run.getClosedAt() != null) {
            throw ApiException.conflict("종료된 런입니다. 담당자를 바꾸려면 다시 열어주세요.");
        }
        if (req.ownerMainId() == null && req.ownerSubId() == null && req.reviewerId() == null) {
            throw ApiException.badRequest("바꿀 담당자가 없습니다.");
        }
        for (Long memberId : new Long[] { req.ownerMainId(), req.ownerSubId(), req.reviewerId() }) {
            if (memberId != null && memberId != 0 && !memberRepository.existsById(memberId)) {
                throw ApiException.badRequest("존재하지 않는 멤버입니다: " + memberId);
            }
        }
        List<Long> ids = req.runSuiteIds().stream().distinct().toList();
        List<TestRunSuite> suites = runSuiteRepository.findAllById(ids);
        if (suites.size() != ids.size() || suites.stream().anyMatch(s -> !runId.equals(s.getRunId()))) {
            throw ApiException.badRequest("이 런에 없는 시나리오가 있습니다.");
        }
        List<Change> changes = new ArrayList<>();
        for (TestRunSuite s : suites) {
            Assignees before = Assignees.of(s);
            s.assign(pick(req.ownerMainId(), before.ownerMainId()), pick(req.ownerSubId(), before.ownerSubId()),
                pick(req.reviewerId(), before.reviewerId()));
            changes.add(new Change(s, before));
        }
        publishNewlyAssigned(run, changes, actorId);
        return suites.stream().map(TestingDto.RunSuiteResponse::from).toList();
    }

    private static Long pick(Long requested, Long current) {
        return requested == null ? current : requested == 0 ? null : requested;
    }

    /** 새로 맡게 된 사람에게만 알린다. 정↔부 자리만 바뀐 경우와 본인이 자신을 지정한 경우는 제외. */
    void publishNewlyAssigned(TestRun run, List<Change> changes, Long actorId) {
        Map<Long, List<String>> names = new LinkedHashMap<>();
        Map<Long, Boolean> owner = new HashMap<>();
        Map<Long, Boolean> reviewer = new HashMap<>();
        for (Change c : changes) {
            Assignees now = Assignees.of(c.suite());
            for (Long id : new Long[] { now.ownerMainId(), now.ownerSubId() }) {
                if (id != null && !id.equals(actorId) && !c.before().isOwner(id)) {
                    addName(names, id, c.suite().getName());
                    owner.put(id, true);
                }
            }
            Long id = now.reviewerId();
            if (id != null && !id.equals(actorId) && !id.equals(c.before().reviewerId())) {
                addName(names, id, c.suite().getName());
                reviewer.put(id, true);
            }
        }
        if (names.isEmpty()) return;
        Map<Long, Assigned> byMember = new LinkedHashMap<>();
        names.forEach((id, list) -> byMember.put(id,
            new Assigned(list, owner.containsKey(id), reviewer.containsKey(id))));
        Long projectId = updateRepository.findById(run.getUpdateId()).map(u -> u.getProject().getId()).orElse(null);
        events.publishEvent(new TestRunAssignedEvent(actorId, projectId, run.getId(), run.getName(), byMember));
    }

    /** 한 시나리오에서 담당자이면서 확인자여도 이름은 한 번만 (시나리오는 순서대로 처리된다) */
    private static void addName(Map<Long, List<String>> names, Long memberId, String suiteName) {
        List<String> list = names.computeIfAbsent(memberId, k -> new ArrayList<>());
        if (!list.contains(suiteName)) list.add(suiteName);
    }

    /* ─────────────── 할 일 ─────────────── */

    private enum Role { OWNER_MAIN, REVIEWER, OWNER_SUB }

    /**
     * 종료되지 않은 런에서 내가 지금 해야 할 시나리오.
     * 담당(정·부)은 미수행 항목이 남았거나 재테스트일 때, 확인자는 수행이 모두 끝나고 시나리오 결과가 아직 없을 때.
     */
    public List<TestingDto.TodoResponse> myTodos(Long memberId) {
        List<TestRunSuite> suites = runSuiteRepository.findOpenByMember(memberId);
        if (suites.isEmpty()) return List.of();
        List<Long> suiteIds = suites.stream().map(TestRunSuite::getId).toList();

        Map<Long, Counts> counts = new HashMap<>();
        for (TestRunCaseRepository.SuiteResultCount row : runCaseRepository.countBySuitePlatformResult(suiteIds)) {
            counts.computeIfAbsent(row.getRunSuiteId(), k -> new Counts()).add(row);
        }
        Map<Long, Long> nextCase = new HashMap<>();
        for (Object[] row : runCaseRepository.findPendingIdsBySuites(suiteIds)) {
            nextCase.putIfAbsent((Long) row[0], (Long) row[1]);
        }
        Map<Long, TestRun> runs = new HashMap<>();
        runRepository.findAllById(suites.stream().map(TestRunSuite::getRunId).distinct().toList())
            .forEach(r -> runs.put(r.getId(), r));
        Map<Long, ProjectUpdate> updates = new HashMap<>();
        updateRepository.findAllById(runs.values().stream().map(TestRun::getUpdateId).distinct().toList())
            .forEach(u -> updates.put(u.getId(), u));

        List<TestingDto.TodoResponse> out = new ArrayList<>();
        for (TestRunSuite s : suites) {
            Counts c = counts.getOrDefault(s.getId(), new Counts());
            Role role = roleToDo(s, c, memberId);
            TestRun run = runs.get(s.getRunId());
            ProjectUpdate update = run == null ? null : updates.get(run.getUpdateId());
            if (role == null || update == null) continue;
            out.add(new TestingDto.TodoResponse(s.getId(), run.getId(), run.getName(), update.getVersion(),
                update.getProject().getId(), update.getProject().getName(), s.getCode(), s.getName(),
                role.name(), s.getStatus(), c.total, c.total - c.pending, c.fail,
                c.remaining.entrySet().stream()
                    .map(e -> new TestingDto.PlatformCount(e.getKey(), e.getValue())).toList(),
                nextCase.get(s.getId())));
        }
        out.sort(Comparator.comparingInt(TestAssignmentService::rank)
            .thenComparing(TestingDto.TodoResponse::runId, Comparator.reverseOrder())); // 같은 런 안은 시나리오 순서 유지
        return out;
    }

    /** 역할이 겹치면 정 → 확인자 → 부 순으로, 지금 할 일이 있는 첫 역할 하나만 */
    private static Role roleToDo(TestRunSuite s, Counts c, Long memberId) {
        boolean toTest = c.pending > 0 || TestRunSuite.Status.RETEST.name().equals(s.getStatus());
        boolean toReview = c.total > 0 && c.pending == 0 && TestRunSuite.Result.PENDING.name().equals(s.getResult());
        if (toTest && memberId.equals(s.getOwnerMainId())) return Role.OWNER_MAIN;
        if (toReview && memberId.equals(s.getReviewerId())) return Role.REVIEWER;
        if (toTest && memberId.equals(s.getOwnerSubId())) return Role.OWNER_SUB;
        return null;
    }

    /** 진행 중인 담당(정) → 시작 전 담당(정) → 확인 → 담당(부) */
    private static int rank(TestingDto.TodoResponse t) {
        return switch (Role.valueOf(t.role())) {
            case OWNER_MAIN -> t.executed() > 0 || !TestRunSuite.Status.NOT_STARTED.name().equals(t.status()) ? 0 : 1;
            case REVIEWER -> 2;
            case OWNER_SUB -> 3;
        };
    }

    private static final class Counts {
        long total;
        long pending;
        long fail;
        /** 플랫폼(null = 공통) → 남은 수 */
        final Map<String, Long> remaining = new LinkedHashMap<>();

        void add(TestRunCaseRepository.SuiteResultCount row) {
            total += row.getCnt();
            if (PENDING.equals(row.getResult())) {
                pending += row.getCnt();
                remaining.merge(row.getPlatform(), row.getCnt(), Long::sum);
            } else if (Objects.equals(TestRunCase.Result.FAIL.name(), row.getResult())) {
                fail += row.getCnt();
            }
        }
    }
}
