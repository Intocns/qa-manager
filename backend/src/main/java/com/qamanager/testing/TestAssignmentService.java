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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;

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

    /** 시나리오 하나의 담당자 값(owners: OS 키 → 담당자(정)). 바꾸기 전 값을 남겨 새로 지정된 사람을 가려낸다. */
    public record Assignees(Map<String, Long> owners, Long ownerSubId, Long reviewerId) {
        static Assignees of(TestRunSuite s) {
            return new Assignees(Map.copyOf(s.getOwners()), s.getOwnerSubId(), s.getReviewerId());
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
        Map<String, Long> owners = owners(req.owners());
        if (req.ownerMainId() == null && req.ownerSubId() == null && req.reviewerId() == null && owners.isEmpty()) {
            throw ApiException.badRequest("바꿀 담당자가 없습니다.");
        }
        for (Long memberId : new Long[] { req.ownerMainId(), req.ownerSubId(), req.reviewerId() }) requireMember(memberId);
        List<Long> ids = req.runSuiteIds().stream().distinct().toList();
        List<TestRunSuite> suites = runSuiteRepository.findAllById(ids);
        if (suites.size() != ids.size() || suites.stream().anyMatch(s -> !runId.equals(s.getRunId()))) {
            throw ApiException.badRequest("이 런에 없는 시나리오가 있습니다.");
        }
        Map<Long, List<String>> platforms = RunPlatforms.bySuite(runCaseRepository, ids);
        List<Change> changes = new ArrayList<>();
        for (TestRunSuite s : suites) {
            Assignees before = Assignees.of(s);
            for (String key : platforms.getOrDefault(s.getId(), List.of())) {
                if (owners.containsKey(key)) s.assignOwner(key, owners.get(key));
                else if (req.ownerMainId() != null) s.assignOwner(key, pick(req.ownerMainId(), null));
            }
            s.assign(pick(req.ownerSubId(), before.ownerSubId()), pick(req.reviewerId(), before.reviewerId()));
            changes.add(new Change(s, before));
        }
        publishNewlyAssigned(run, changes, actorId);
        return suites.stream()
            .map(s -> TestingDto.RunSuiteResponse.from(s, platforms.getOrDefault(s.getId(), List.of()))).toList();
    }

    /** 요청의 OS별 담당자(정)를 검증해 OS 키 → 멤버 id 로. 해제(null·0)는 null 값으로 남긴다. */
    Map<String, Long> owners(List<TestingDto.SuiteOwner> requested) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (requested == null) return out;
        for (TestingDto.SuiteOwner o : requested) {
            requireMember(o.memberId());
            out.put(ownerKey(o.platform()), pick(o.memberId(), null));
        }
        return out;
    }

    /** 요청의 platform → OS 키. null 은 공통. */
    static String ownerKey(String platform) {
        if (platform == null) return RunPlatforms.COMMON;
        try {
            return TestRunCase.Platform.valueOf(platform).name();
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("올바르지 않은 플랫폼입니다: " + platform);
        }
    }

    /** null(보내지 않음)·0(해제)이 아닌데 없는 멤버면 400 */
    void requireMember(Long memberId) {
        if (memberId != null && memberId != 0 && !memberRepository.existsById(memberId)) {
            throw ApiException.badRequest("존재하지 않는 멤버입니다: " + memberId);
        }
    }

    private static Long pick(Long requested, Long current) {
        return requested == null ? current : requested == 0 ? null : requested;
    }

    /** 새로 맡게 된 사람에게만 알린다(OS를 더 맡은 것 포함). 정↔부 자리만 바뀐 경우와 본인이 자신을 지정한 경우는 제외. */
    void publishNewlyAssigned(TestRun run, List<Change> changes, Long actorId) {
        Map<Long, List<String>> names = new LinkedHashMap<>();
        Map<Long, Boolean> owner = new HashMap<>();
        Map<Long, Boolean> reviewer = new HashMap<>();
        for (Change c : changes) {
            Assignees now = Assignees.of(c.suite());
            Map<Long, List<String>> newOwners = new LinkedHashMap<>(); // 새로 맡은 사람 → OS
            for (String key : RunPlatforms.sorted(now.owners().keySet())) {
                Long id = now.owners().get(key);
                if (!id.equals(c.before().owners().get(key)) && !id.equals(c.before().ownerSubId())) {
                    newOwners.computeIfAbsent(id, k -> new ArrayList<>()).add(key);
                }
            }
            Long sub = now.ownerSubId();
            if (sub != null && !sub.equals(c.before().ownerSubId()) && !c.before().owners().containsValue(sub)) {
                newOwners.putIfAbsent(sub, List.of());
            }
            String name = c.suite().displayName();
            newOwners.forEach((id, keys) -> {
                if (id.equals(actorId)) return;
                addName(names, id, nameWithPlatforms(name, keys));
                owner.put(id, true);
            });
            Long id = now.reviewerId();
            if (id != null && !id.equals(actorId) && !id.equals(c.before().reviewerId())) {
                if (!newOwners.containsKey(id)) addName(names, id, name); // 담당자로 이미 적은 시나리오는 한 번만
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

    private static void addName(Map<Long, List<String>> names, Long memberId, String suiteName) {
        names.computeIfAbsent(memberId, k -> new ArrayList<>()).add(suiteName);
    }

    /** "앱 로그인 (Android·iOS)". OS 구분이 없으면 이름만. */
    private static String nameWithPlatforms(String name, List<String> keys) {
        List<String> labels = keys.stream().filter(k -> !RunPlatforms.COMMON.equals(k)).map(RunPlatforms::label).toList();
        return labels.isEmpty() ? name : name + " (" + String.join("·", labels) + ")";
    }

    /* ─────────────── 할 일 ─────────────── */

    private enum Role { OWNER_MAIN, REVIEWER, OWNER_SUB }

    /**
     * 종료되지 않은 런에서 내가 지금 해야 할 시나리오.
     * 정·부는 자기 칸에 미수행이 남았거나 재테스트일 때, 확인자는 정의 칸이 모두 끝나고 시나리오 결과가 아직 없을 때.
     * 부는 정이 끝내도 자기 몫이 남으면 계속 보이고, 시나리오가 완료되거나 결과가 확정되면 빠진다.
     */
    public List<TestingDto.TodoResponse> myTodos(Long memberId) {
        List<TestRunSuite> suites = runSuiteRepository.findOpenByMember(memberId);
        if (suites.isEmpty()) return List.of();
        List<Long> suiteIds = suites.stream().map(TestRunSuite::getId).toList();

        Map<Long, List<TestRunCaseRepository.SuiteResultCount>> counts = new HashMap<>();
        for (TestRunCaseRepository.SuiteResultCount row : runCaseRepository.countBySuitePlatformResult(suiteIds)) {
            counts.computeIfAbsent(row.getRunSuiteId(), k -> new ArrayList<>()).add(row);
        }
        Map<Long, List<Object[]>> pendingCases = new HashMap<>();
        for (Object[] row : runCaseRepository.findPendingIdsBySuites(suiteIds)) {
            pendingCases.computeIfAbsent((Long) row[0], k -> new ArrayList<>()).add(row);
        }
        Map<Long, TestRun> runs = new HashMap<>();
        runRepository.findAllById(suites.stream().map(TestRunSuite::getRunId).distinct().toList())
            .forEach(r -> runs.put(r.getId(), r));
        Map<Long, ProjectUpdate> updates = new HashMap<>();
        updateRepository.findAllById(runs.values().stream().map(TestRun::getUpdateId).distinct().toList())
            .forEach(u -> updates.put(u.getId(), u));

        List<TestingDto.TodoResponse> out = new ArrayList<>();
        for (TestRunSuite s : suites) {
            List<TestRunCaseRepository.SuiteResultCount> rows = counts.getOrDefault(s.getId(), List.of());
            Set<String> mine = new HashSet<>();
            s.getOwners().forEach((key, id) -> { if (memberId.equals(id)) mine.add(key); });
            Counts main = Counts.of(rows, TestRunCaseRepository.SuiteResultCount::getMainResult, key -> true);
            Counts my = Counts.of(rows, TestRunCaseRepository.SuiteResultCount::getMainResult, mine::contains);
            // 정과 부를 겸한 OS는 정의 칸 하나만 쓴다
            Counts sub = Counts.of(rows, TestRunCaseRepository.SuiteResultCount::getSubResult, key -> !mine.contains(key));
            Role role = roleToDo(s, main, my, sub, !mine.isEmpty(), memberId);
            Counts c = role == Role.OWNER_MAIN ? my : role == Role.OWNER_SUB ? sub
                : Counts.of(rows, TestRunCaseRepository.SuiteResultCount::getResult, key -> true);
            TestRun run = runs.get(s.getRunId());
            ProjectUpdate update = run == null ? null : updates.get(run.getUpdateId());
            if (role == null || update == null) continue;
            out.add(new TestingDto.TodoResponse(s.getId(), run.getId(), run.getName(), update.getVersion(),
                update.getProject().getId(), update.getProject().getName(), s.getCode(), s.getName(),
                role.name(), s.getStatus(), c.total(), c.total() - c.pending(), c.fail(), c.remaining(),
                pendingCases.getOrDefault(s.getId(), List.of()).stream()
                    .filter(row -> role != Role.REVIEWER
                        && mine.contains(RunPlatforms.key((String) row[2])) == (role == Role.OWNER_MAIN)
                        && PENDING.equals(row[role == Role.OWNER_MAIN ? 3 : 4]))
                    .map(row -> (Long) row[1]).findFirst().orElse(null), s.getBranchLabel()));
        }
        out.sort(Comparator.comparingInt(TestAssignmentService::rank)
            .thenComparing(TestingDto.TodoResponse::runId, Comparator.reverseOrder())); // 같은 런 안은 시나리오 순서 유지
        return out;
    }

    /** 역할이 겹치면 정 → 확인자 → 부 순으로, 지금 할 일이 있는 첫 역할 하나만 */
    private static Role roleToDo(TestRunSuite s, Counts main, Counts my, Counts sub, boolean isOwner, Long memberId) {
        boolean retest = TestRunSuite.Status.RETEST.name().equals(s.getStatus());
        boolean undecided = TestRunSuite.Result.PENDING.name().equals(s.getResult());
        boolean toReview = undecided && main.total() > 0 && main.pending() == 0;
        boolean subLeft = undecided && !TestRunSuite.Status.DONE.name().equals(s.getStatus()) && sub.pending() > 0;
        if (isOwner && (retest || my.pending() > 0)) return Role.OWNER_MAIN;
        if (toReview && memberId.equals(s.getReviewerId())) return Role.REVIEWER;
        if ((retest || subLeft) && memberId.equals(s.getOwnerSubId())) return Role.OWNER_SUB;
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

    /** 시나리오 하나의 OS × 결과별 항목 수 */
    private static final class Counts {
        private final Map<String, Map<String, Long>> byPlatform = new TreeMap<>(RunPlatforms::compare);

        /** result: 어느 칸의 결과로 셀지. platforms: 셀 OS */
        static Counts of(List<TestRunCaseRepository.SuiteResultCount> rows,
                         Function<TestRunCaseRepository.SuiteResultCount, String> result, Predicate<String> platforms) {
            Counts out = new Counts();
            for (TestRunCaseRepository.SuiteResultCount row : rows) {
                String key = RunPlatforms.key(row.getPlatform());
                if (!platforms.test(key)) continue;
                out.byPlatform.computeIfAbsent(key, k -> new HashMap<>()).merge(result.apply(row), row.getCnt(), Long::sum);
            }
            return out;
        }

        long total() {
            return byPlatform.values().stream().flatMap(m -> m.values().stream()).mapToLong(Long::longValue).sum();
        }

        long pending() { return count(PENDING); }

        long fail() { return count(TestRunCase.Result.FAIL.name()); }

        private long count(String result) {
            return byPlatform.values().stream().mapToLong(m -> m.getOrDefault(result, 0L)).sum();
        }

        /** 미수행이 남은 OS와 남은 수 */
        List<TestingDto.PlatformCount> remaining() {
            return byPlatform.entrySet().stream().filter(e -> e.getValue().getOrDefault(PENDING, 0L) > 0)
                .map(e -> new TestingDto.PlatformCount(RunPlatforms.platform(e.getKey()), e.getValue().get(PENDING)))
                .toList();
        }
    }
}
