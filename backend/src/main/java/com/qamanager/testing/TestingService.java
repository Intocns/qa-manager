package com.qamanager.testing;

import com.qamanager.common.ApiException;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.project.ProjectRepository;
import com.qamanager.projectupdate.ProjectUpdateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@Transactional(readOnly = true)
public class TestingService {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String EMPTY_GRAPH = "{\"nodes\":[],\"edges\":[]}";

    private final TestSuiteRepository suiteRepository;
    private final TestCaseRepository caseRepository;
    private final TestFlowRepository flowRepository;
    private final TestRunRepository runRepository;
    private final TestRunCaseRepository runCaseRepository;
    private final TestRunSuiteRepository runSuiteRepository;
    private final TeamMemberRepository memberRepository;
    private final ProjectRepository projectRepository;
    private final ProjectUpdateRepository updateRepository;
    private final TestAssignmentService assignments;

    public TestingService(TestSuiteRepository suiteRepository,
                          TestCaseRepository caseRepository,
                          TestFlowRepository flowRepository,
                          TestRunRepository runRepository,
                          TestRunCaseRepository runCaseRepository,
                          TestRunSuiteRepository runSuiteRepository,
                          TeamMemberRepository memberRepository,
                          ProjectRepository projectRepository,
                          ProjectUpdateRepository updateRepository,
                          TestAssignmentService assignments) {
        this.suiteRepository = suiteRepository;
        this.caseRepository = caseRepository;
        this.flowRepository = flowRepository;
        this.runRepository = runRepository;
        this.runCaseRepository = runCaseRepository;
        this.runSuiteRepository = runSuiteRepository;
        this.memberRepository = memberRepository;
        this.projectRepository = projectRepository;
        this.updateRepository = updateRepository;
        this.assignments = assignments;
    }

    /* ─────────────── Suite ─────────────── */

    public List<TestingDto.SuiteResponse> listSuites(Long projectId) {
        return suiteRepository.findByProjectIdOrderBySortOrderAscIdAsc(projectId)
            .stream().map(TestingDto.SuiteResponse::from).toList();
    }

    @Transactional
    public TestingDto.SuiteResponse createSuite(Long projectId, TestingDto.SuiteCreateRequest req) {
        requireProject(projectId);
        int order = suiteRepository.findByProjectIdOrderBySortOrderAscIdAsc(projectId).size();
        TestSuite s = new TestSuite(projectId, req.name().trim(), order);
        s.updateDetails(req.code(), req.category(), req.categoryMid(), req.screenId(), req.requirementId(),
            suitePriority(req.priority()), req.precondition(), req.expectedResult(), platformsCsv(req.platforms()));
        return TestingDto.SuiteResponse.from(suiteRepository.save(s));
    }

    @Transactional
    public TestingDto.SuiteResponse updateSuite(Long id, TestingDto.SuiteUpdateRequest req) {
        TestSuite s = suiteRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("테스트 스위트를 찾을 수 없습니다."));
        s.update(req.name(), req.sortOrder());
        s.updateDetails(req.code(), req.category(), req.categoryMid(), req.screenId(), req.requirementId(),
            suitePriority(req.priority()), req.precondition(), req.expectedResult(), platformsCsv(req.platforms()));
        return TestingDto.SuiteResponse.from(s);
    }

    /** 스위트 안 케이스 순서 바꾸기. 스위트가 쓰던 sort_order 값들을 새 순서대로 다시 나눠 준다. */
    @Transactional
    public List<TestingDto.CaseResponse> reorderSuiteCases(Long suiteId, List<Long> caseIds) {
        if (!suiteRepository.existsById(suiteId)) throw ApiException.notFound("테스트 스위트를 찾을 수 없습니다.");
        List<TestCase> cases = caseRepository.findBySuiteId(suiteId);
        Map<Long, TestCase> byId = new HashMap<>();
        cases.forEach(c -> byId.put(c.getId(), c));
        if (caseIds.size() != byId.size() || !new HashSet<>(caseIds).equals(byId.keySet())) {
            throw ApiException.badRequest("스위트의 전체 케이스 목록과 일치하지 않습니다.");
        }
        List<Integer> slots = cases.stream().map(TestCase::getSortOrder).sorted().toList();
        List<TestingDto.CaseResponse> out = new ArrayList<>();
        for (int i = 0; i < caseIds.size(); i++) {
            TestCase c = byId.get(caseIds.get(i));
            c.changeSortOrder(slots.get(i));
            out.add(toCaseResponse(c));
        }
        return out;
    }

    @Transactional
    public void deleteSuite(Long id) {
        // 소속 케이스는 DB FK(ON DELETE SET NULL)로 미분류 처리된다.
        suiteRepository.delete(suiteRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("테스트 스위트를 찾을 수 없습니다.")));
    }

    /* ─────────────── Case ─────────────── */

    public List<TestingDto.CaseResponse> listCases(Long projectId) {
        return caseRepository.findByProjectIdOrderBySortOrderAscIdAsc(projectId).stream().map(this::toCaseResponse).toList();
    }

    @Transactional
    public TestingDto.CaseResponse createCase(Long projectId, TestingDto.CaseCreateRequest req) {
        requireProject(projectId);
        TestCase c = buildCase(projectId, req, TestCase.Origin.MANUAL, null);
        return toCaseResponse(caseRepository.save(c));
    }

    /** 플로우 경로에서 선택한 케이스 일괄 생성. */
    @Transactional
    public List<TestingDto.CaseResponse> bulkCreateCases(Long projectId, TestingDto.CaseBulkCreateRequest req) {
        requireProject(projectId);
        TestCase.Origin origin = req.flowId() != null ? TestCase.Origin.FLOW : TestCase.Origin.MANUAL;
        List<TestingDto.CaseResponse> out = new ArrayList<>();
        for (TestingDto.CaseCreateRequest cr : req.cases()) {
            TestingDto.CaseCreateRequest merged = cr.withSuiteId(cr.suiteId() != null ? cr.suiteId() : req.suiteId());
            out.add(toCaseResponse(caseRepository.save(buildCase(projectId, merged, origin, req.flowId()))));
        }
        return out;
    }

    @Transactional
    public TestingDto.CaseResponse updateCase(Long id, TestingDto.CaseUpdateRequest req) {
        TestCase c = caseRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("테스트 케이스를 찾을 수 없습니다."));
        String stepsJson = req.steps() != null ? writeSteps(req.steps()) : null;
        String priority = req.priority() != null ? normalizePriority(req.priority()) : null;
        Long prevSuiteId = c.getSuiteId();
        c.update(req.suiteId(), req.title(), req.precondition(), stepsJson, priority);
        c.updateDetails(req.code(), req.categoryMid(), req.categorySub(), req.screenId(), req.requirementId(), req.testData());
        // 사용자가 직접 손본 케이스는 stale 표시를 해제한다 (검토 완료로 간주).
        if (stepsJson != null || req.title() != null) c.markFlowStale(false);
        // 다른 스위트로 옮기면 그 스위트의 맨 뒤로
        if (!Objects.equals(prevSuiteId, c.getSuiteId())) c.changeSortOrder(caseRepository.maxSortOrder(c.getProjectId()) + 1);
        return toCaseResponse(c);
    }

    @Transactional
    public void deleteCase(Long id) {
        // 이미 만든 런의 실행 항목은 스냅샷이라 남는다.
        caseRepository.delete(caseRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("테스트 케이스를 찾을 수 없습니다.")));
    }

    /** 케이스가 들어간 런별 결과, 최신 런부터 */
    public List<TestingDto.CaseRunHistory> listCaseRuns(Long caseId) {
        TestCase tc = caseRepository.findById(caseId)
            .orElseThrow(() -> ApiException.notFound("테스트 케이스를 찾을 수 없습니다."));
        Map<Long, List<TestRunCase>> byRun = new HashMap<>();
        for (TestRunCase rc : runCaseRepository.findByCaseIdIn(List.of(caseId))) {
            byRun.computeIfAbsent(rc.getRunId(), k -> new ArrayList<>()).add(rc);
        }
        List<TestRun> runs = runRepository.findAllById(byRun.keySet()).stream()
            .sorted(java.util.Comparator.comparing(TestRun::getId).reversed()).toList();
        Map<Long, com.qamanager.projectupdate.ProjectUpdate> updates = new HashMap<>();
        updateRepository.findAllById(runs.stream().map(TestRun::getUpdateId).distinct().toList())
            .forEach(u -> updates.put(u.getId(), u));
        return runs.stream().map(run -> {
            List<TestRunCase> items = byRun.get(run.getId()).stream()
                .sorted(java.util.Comparator.comparing(TestRunCase::getSortOrder).thenComparing(TestRunCase::getId)).toList();
            boolean changed = items.stream().anyMatch(rc -> contentChanged(rc, tc));
            var u = updates.get(run.getUpdateId());
            return new TestingDto.CaseRunHistory(run.getId(), run.getName(), run.getUpdateId(),
                u != null ? u.getVersion() : null, u != null ? u.getTitle() : null,
                run.getCreatedAt(), run.getClosedAt(), changed,
                items.stream().map(TestingDto.CaseRunItem::from).toList());
        }).toList();
    }

    /**
     * 런에 복사된 내용이 지금 케이스와 다른지 — 수행 방법에 영향을 주는 제목·사전 조건·테스트 데이터·스텝만 본다.
     * 비어 있음(null)과 빈 문자열은 같게 본다. 스텝은 저장된 JSON 그대로 비교한다(참고 이미지 변경도 다름).
     */
    static boolean contentChanged(TestRunCase rc, TestCase tc) {
        return !sameText(rc.getTitle(), tc.getTitle()) || !sameText(rc.getPrecondition(), tc.getPrecondition())
            || !sameText(rc.getTestData(), tc.getTestData()) || !sameText(rc.getStepsJson(), tc.getStepsJson());
    }

    private static boolean sameText(String a, String b) {
        return Objects.equals(a == null || a.isBlank() ? null : a, b == null || b.isBlank() ? null : b);
    }

    /** 프로젝트 케이스마다 가장 최근 런(가장 큰 run id)의 플랫폼별 결과와, 그 런 이후 내용이 바뀌었는지 */
    public List<TestingDto.CaseLastResult> listCaseLastResults(Long projectId) {
        Map<Long, TestCase> current = new HashMap<>();
        caseRepository.findByProjectIdOrderByIdAsc(projectId).forEach(c -> current.put(c.getId(), c));
        List<Long> caseIds = List.copyOf(current.keySet());
        if (caseIds.isEmpty()) return List.of();
        Map<Long, List<TestRunCase>> latest = new HashMap<>();
        Map<Long, java.time.LocalDateTime> lastExecuted = new HashMap<>();
        for (TestRunCase rc : runCaseRepository.findByCaseIdIn(caseIds)) {
            if (rc.getExecutedAt() != null) lastExecuted.merge(rc.getCaseId(), rc.getExecutedAt(), (a, b) -> a.isAfter(b) ? a : b);
            List<TestRunCase> cur = latest.get(rc.getCaseId());
            if (cur == null || cur.get(0).getRunId() < rc.getRunId()) {
                latest.put(rc.getCaseId(), new ArrayList<>(List.of(rc)));
            } else if (cur.get(0).getRunId().equals(rc.getRunId())) {
                cur.add(rc);
            }
        }
        Map<Long, String> runNames = new HashMap<>();
        runRepository.findAllById(latest.values().stream().map(l -> l.get(0).getRunId()).distinct().toList())
            .forEach(r -> runNames.put(r.getId(), r.getName()));
        return latest.entrySet().stream().map(e -> {
            Long runId = e.getValue().get(0).getRunId();
            return new TestingDto.CaseLastResult(e.getKey(), runId, runNames.get(runId),
                e.getValue().stream().map(TestRunCase::getResult).toList(), lastExecuted.get(e.getKey()),
                contentChanged(e.getValue().get(0), current.get(e.getKey())));
        }).toList();
    }

    /* ─────────────── Flow ─────────────── */

    public List<TestingDto.FlowSummaryResponse> listFlows(Long projectId) {
        return flowRepository.findByProjectIdOrderByIdDesc(projectId)
            .stream().map(TestingDto.FlowSummaryResponse::from).toList();
    }

    public TestingDto.FlowResponse getFlow(Long id) {
        return toFlowResponse(findFlow(id));
    }

    @Transactional
    public TestingDto.FlowResponse createFlow(Long projectId, TestingDto.FlowCreateRequest req) {
        requireProject(projectId);
        if (req.updateId() != null) requireUpdate(req.updateId());
        TestFlow f = flowRepository.save(new TestFlow(projectId, req.updateId(), req.name().trim(), EMPTY_GRAPH));
        return toFlowResponse(f);
    }

    @Transactional
    public TestingDto.FlowResponse updateFlow(Long id, TestingDto.FlowUpdateRequest req) {
        TestFlow f = findFlow(id);
        if (req.updateId() != null && req.updateId() != 0) requireUpdate(req.updateId());
        String graphJson = req.graph() != null ? MAPPER.writeValueAsString(req.graph()) : null;
        boolean graphChanged = f.update(req.name(), req.updateId(), graphJson);
        if (graphChanged) {
            // 이 플로우에서 생성된 케이스에 "원본 그래프 변경" 표시 — 자동 재생성은 하지 않는다.
            caseRepository.findByFlowId(f.getId()).forEach(c -> c.markFlowStale(true));
        }
        return toFlowResponse(f);
    }

    @Transactional
    public void deleteFlow(Long id) {
        // 생성된 케이스는 FK(ON DELETE SET NULL)로 링크만 끊기고 보존된다.
        flowRepository.deleteById(id);
    }

    /* ─────────────── Run ─────────────── */

    public List<TestingDto.RunResponse> listRunsByUpdate(Long updateId) {
        return withStats(runRepository.findByUpdateIdOrderByIdDesc(updateId));
    }

    public List<TestingDto.RunResponse> listRunsByProject(Long projectId) {
        return withStats(runRepository.findByProjectId(projectId));
    }

    @Transactional
    public TestingDto.RunDetailResponse createRun(Long updateId, TestingDto.RunCreateRequest req) {
        Long projectId = projectIdOf(updateId);
        List<RunItem> wanted = runItems(req);
        List<TestCase> cases = caseRepository.findByIdIn(wanted.stream().map(RunItem::caseId).distinct().toList());
        if (cases.isEmpty()) throw ApiException.badRequest("선택된 테스트 케이스가 없습니다.");
        if (cases.stream().anyMatch(c -> !projectId.equals(c.getProjectId()))) {
            throw ApiException.badRequest("다른 프로젝트의 테스트 케이스가 있습니다.");
        }
        Map<Long, TestRunSuite> ownersBySuite = ownersFrom(req.ownersFromRunId(), projectId);
        Map<Long, TestCase> byId = new HashMap<>();
        cases.forEach(c -> byId.put(c.getId(), c));

        TestRun run = runRepository.save(new TestRun(updateId, req.name().trim()));

        // 회차별 시나리오 수행 정보: 고른 케이스가 속한 스위트마다 하나 (스위트 정렬 순서).
        List<Long> suiteIds = cases.stream().map(TestCase::getSuiteId).filter(Objects::nonNull).distinct().toList();
        Map<Long, Long> runSuiteIdBySuite = new HashMap<>();
        int suiteOrder = 0;
        for (TestSuite s : suiteRepository.findAllById(suiteIds).stream()
                .sorted((a, b) -> a.getSortOrder() != b.getSortOrder()
                    ? Integer.compare(a.getSortOrder(), b.getSortOrder()) : Long.compare(a.getId(), b.getId()))
                .toList()) {
            TestRunSuite runSuite = new TestRunSuite(run.getId(), s, suiteOrder++);
            TestRunSuite owners = ownersBySuite.get(s.getId());
            if (owners != null) runSuite.assign(owners.getOwnerMainId(), owners.getOwnerSubId(), owners.getReviewerId());
            runSuiteIdBySuite.put(s.getId(), runSuiteRepository.save(runSuite).getId());
        }
        int order = 0;
        List<TestRunCase> items = new ArrayList<>();
        for (RunItem item : wanted) {
            TestCase src = byId.get(item.caseId());
            if (src == null) continue; // 사이 삭제된 케이스는 조용히 제외
            Long runSuiteId = src.getSuiteId() == null ? null : runSuiteIdBySuite.get(src.getSuiteId());
            for (String platform : item.platforms()) {
                items.add(new TestRunCase(run.getId(), runSuiteId, src, order++, platform));
            }
        }
        runCaseRepository.saveAll(items);
        return getRunDetail(run.getId());
    }

    /** 실행할 케이스와 정규화한 플랫폼 ([null] = 공통 1회) */
    private record RunItem(Long caseId, List<String> platforms) {}

    /** 두 요청 형식(items / caseIds + platforms)을 하나로 맞춘다. */
    private List<RunItem> runItems(TestingDto.RunCreateRequest req) {
        boolean byItems = req.items() != null && !req.items().isEmpty();
        boolean byCases = req.caseIds() != null && !req.caseIds().isEmpty();
        if (!byItems && !byCases) throw ApiException.badRequest("선택된 테스트 케이스가 없습니다.");
        if (byCases) {
            if (byItems) throw ApiException.badRequest("items 와 caseIds 는 함께 보낼 수 없습니다.");
            List<String> platforms = normalizePlatforms(req.platforms());
            return req.caseIds().stream().map(id -> new RunItem(id, platforms)).toList();
        }
        if (req.platforms() != null && !req.platforms().isEmpty()) {
            throw ApiException.badRequest("items 를 보낼 때 플랫폼은 케이스마다 지정해 주세요.");
        }
        if (req.items().stream().map(TestingDto.RunItemRequest::caseId).distinct().count() != req.items().size()) {
            throw ApiException.badRequest("같은 테스트 케이스가 두 번 들어 있습니다.");
        }
        return req.items().stream().map(i -> new RunItem(i.caseId(), normalizePlatforms(i.platforms()))).toList();
    }

    /** 원본 스위트 id → 담당자를 이어받을 이전 런의 시나리오. runId 가 없으면 빈 맵. */
    private Map<Long, TestRunSuite> ownersFrom(Long runId, Long projectId) {
        if (runId == null) return Map.of();
        if (!projectId.equals(projectIdOf(findRun(runId).getUpdateId()))) {
            throw ApiException.badRequest("다른 프로젝트의 테스트 런입니다.");
        }
        Map<Long, TestRunSuite> out = new HashMap<>();
        for (TestRunSuite s : runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(runId)) {
            if (s.getSuiteId() != null) out.putIfAbsent(s.getSuiteId(), s);
        }
        return out;
    }

    public TestingDto.RunDetailResponse getRunDetail(Long runId) {
        TestRun run = findRun(runId);
        List<TestRunCase> items = runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(runId);
        TestingDto.RunStats stats = statsOf(items);
        List<TestingDto.RunCaseResponse> cases = items.stream().map(this::toRunCaseResponse).toList();
        List<TestingDto.RunSuiteResponse> suites = runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(runId)
            .stream().map(TestingDto.RunSuiteResponse::from).toList();
        return new TestingDto.RunDetailResponse(toRunResponse(run, stats), suites, cases);
    }

    @Transactional
    public TestingDto.RunResponse updateRun(Long runId, TestingDto.RunUpdateRequest req) {
        TestRun run = findRun(runId);
        run.setClosed(req.closed());
        return toRunResponse(run, statsOf(runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(runId)));
    }

    /**
     * 런을 같은 업데이트에 그대로 복제한다 — 실행 항목·결과·메모·테스터·연결 QA, 회차별 시나리오 정보까지.
     * 복제본은 진행 중(열림) 상태로 시작한다.
     */
    @Transactional
    public TestingDto.RunDetailResponse duplicateRun(Long runId, String name) {
        TestRun src = findRun(runId);
        String copyName = name == null || name.isBlank() ? src.getName() + " (복제)" : name.trim();
        if (copyName.length() > 150) copyName = copyName.substring(0, 150);
        TestRun run = runRepository.save(new TestRun(src.getUpdateId(), copyName));
        TestRunCopier.copyItems(runSuiteRepository, runCaseRepository, src.getId(), run.getId(), true, Map.of());
        return getRunDetail(run.getId());
    }

    @Transactional
    public void deleteRun(Long runId) {
        runRepository.delete(findRun(runId)); // 없으면 404. 실행 항목·런 시나리오는 DB CASCADE 로 함께 삭제
    }

    @Transactional
    public TestingDto.RunCaseResponse updateRunCase(Long id, TestingDto.RunCaseUpdateRequest req, Long memberId) {
        TestRunCase c = runCaseRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("실행 항목을 찾을 수 없습니다."));
        requireOpenRun(c.getRunId());
        if (req.result() != null) validateEnum(TestRunCase.Result.class, req.result(), "결과 값");
        c.recordResult(req.result(), req.note(), req.qaItemId(), memberId);
        return toRunCaseResponse(c);
    }

    public TestingDto.RunSuiteResponse getRunSuite(Long id) {
        return TestingDto.RunSuiteResponse.from(runSuiteRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("런 시나리오를 찾을 수 없습니다.")));
    }

    @Transactional
    public TestingDto.RunSuiteResponse updateRunSuite(Long id, TestingDto.RunSuiteUpdateRequest req, Long memberId) {
        TestRunSuite s = runSuiteRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("런 시나리오를 찾을 수 없습니다."));
        TestRun run = requireOpenRun(s.getRunId());
        validateEnum(TestRunSuite.Status.class, req.status(), "시나리오 상태");
        validateEnum(TestRunSuite.Result.class, req.result(), "시나리오 결과");
        for (Long assignee : new Long[] { req.ownerMainId(), req.ownerSubId(), req.reviewerId() }) {
            if (assignee != null && !memberRepository.existsById(assignee)) {
                throw ApiException.badRequest("존재하지 않는 멤버입니다: " + assignee);
            }
        }
        TestAssignmentService.Assignees before = TestAssignmentService.Assignees.of(s);
        s.replace(req.ownerMainId(), req.ownerSubId(), req.reviewerId(), req.status(), req.result(), req.note(),
            req.startedAt(), req.completedAt(), req.reviewedAt());
        assignments.publishNewlyAssigned(run, List.of(new TestAssignmentService.Change(s, before)), memberId);
        return TestingDto.RunSuiteResponse.from(s);
    }

    /* ─────────────── 내부 헬퍼 ─────────────── */

    private TestCase buildCase(Long projectId, TestingDto.CaseCreateRequest req, TestCase.Origin origin, Long flowId) {
        if (req.suiteId() != null) {
            TestSuite s = suiteRepository.findById(req.suiteId())
                .orElseThrow(() -> ApiException.badRequest("존재하지 않는 스위트입니다."));
            if (!s.getProjectId().equals(projectId)) throw ApiException.badRequest("다른 프로젝트의 스위트입니다.");
        }
        TestCase c = new TestCase(projectId, req.suiteId(), req.title().trim(),
            req.precondition() != null && !req.precondition().isBlank() ? req.precondition() : null,
            writeSteps(req.steps()), normalizePriority(req.priority()), origin, flowId);
        c.updateDetails(req.code(), req.categoryMid(), req.categorySub(), req.screenId(), req.requirementId(), req.testData());
        c.changeSortOrder(caseRepository.maxSortOrder(projectId) + 1); // 새 케이스는 맨 뒤
        return c;
    }

    /** 스위트 중요도 — null 은 유지, 빈 문자열은 지움, 그 외는 TC 와 같은 P0/P1/P2 */
    private String suitePriority(String value) {
        if (value == null || value.isBlank()) return value;
        try {
            return TestPriority.normalize(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("올바르지 않은 시나리오 중요도입니다: " + value);
        }
    }

    private String writeSteps(JsonNode steps) {
        if (steps == null || !steps.isArray()) throw ApiException.badRequest("steps 는 배열이어야 합니다.");
        return MAPPER.writeValueAsString(steps);
    }

    private String normalizePriority(String priority) {
        try {
            return TestPriority.normalize(priority);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("올바르지 않은 우선순위입니다: " + priority);
        }
    }

    /** 플랫폼 목록 정규화: 검증 + 중복 제거. 비어 있으면 [null](공통 1회). */
    private List<String> normalizePlatforms(List<String> platforms) {
        if (platforms == null || platforms.isEmpty()) {
            List<String> single = new ArrayList<>();
            single.add(null);
            return single;
        }
        List<String> out = new ArrayList<>();
        for (String p : platforms) {
            try {
                String name = TestRunCase.Platform.valueOf(p).name();
                if (!out.contains(name)) out.add(name);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw ApiException.badRequest("올바르지 않은 플랫폼입니다: " + p);
            }
        }
        return out;
    }

    private <E extends Enum<E>> void validateEnum(Class<E> type, String value, String label) {
        try {
            Enum.valueOf(type, value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw ApiException.badRequest("올바르지 않은 " + label + "입니다: " + value);
        }
    }

    /** 스위트 기본 OS: 검증 후 쉼표 구분. null 이면 null(유지), 빈 목록이면 ""(지움). */
    private String platformsCsv(List<String> platforms) {
        if (platforms == null) return null;
        if (platforms.isEmpty()) return "";
        return String.join(",", normalizePlatforms(platforms));
    }

    private void requireProject(Long projectId) {
        if (!projectRepository.existsById(projectId)) throw ApiException.notFound("프로젝트를 찾을 수 없습니다.");
    }

    private void requireUpdate(Long updateId) {
        if (!updateRepository.existsById(updateId)) throw ApiException.notFound("업데이트를 찾을 수 없습니다.");
    }

    private Long projectIdOf(Long updateId) {
        return updateRepository.findById(updateId)
            .orElseThrow(() -> ApiException.notFound("업데이트를 찾을 수 없습니다.")).getProject().getId();
    }

    /** 종료된 런은 다시 열기 전까지 결과·시나리오 정보를 바꿀 수 없다. */
    private TestRun requireOpenRun(Long runId) {
        TestRun run = findRun(runId);
        if (run.getClosedAt() != null) throw ApiException.conflict("종료된 런입니다. 수정하려면 다시 열어주세요.");
        return run;
    }

    private TestFlow findFlow(Long id) {
        return flowRepository.findById(id).orElseThrow(() -> ApiException.notFound("플로우를 찾을 수 없습니다."));
    }

    private TestRun findRun(Long id) {
        return runRepository.findById(id).orElseThrow(() -> ApiException.notFound("테스트 런을 찾을 수 없습니다."));
    }

    private List<TestingDto.RunResponse> withStats(List<TestRun> runs) {
        if (runs.isEmpty()) return List.of();
        List<Long> ids = runs.stream().map(TestRun::getId).toList();
        Map<Long, Map<String, Long>> counts = new HashMap<>();
        for (Object[] row : runCaseRepository.countResultsByRunIds(ids)) {
            counts.computeIfAbsent((Long) row[0], k -> new HashMap<>()).put((String) row[1], (Long) row[2]);
        }
        Map<Long, List<Long>> owners = mainOwners(ids);
        return runs.stream().map(r -> toRunResponse(r, statsOf(counts.getOrDefault(r.getId(), Map.of())),
            owners.getOrDefault(r.getId(), List.of()))).toList();
    }

    private TestingDto.RunStats statsOf(List<TestRunCase> items) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (TestRunCase c : items) counts.merge(c.getResult(), 1L, Long::sum);
        return statsOf(counts);
    }

    private TestingDto.RunStats statsOf(Map<String, Long> c) {
        long total = c.values().stream().mapToLong(Long::longValue).sum();
        return new TestingDto.RunStats(total, c.getOrDefault("PASS", 0L), c.getOrDefault("FAIL", 0L),
            c.getOrDefault("BLOCKED", 0L), c.getOrDefault("SKIP", 0L), c.getOrDefault("NT", 0L),
            c.getOrDefault("NA", 0L), c.getOrDefault("PENDING", 0L));
    }

    /** 런 id → 시나리오마다 담당자(정) id. 미지정은 null 로 남긴다. */
    private Map<Long, List<Long>> mainOwners(List<Long> runIds) {
        Map<Long, List<Long>> out = new HashMap<>();
        for (Object[] row : runSuiteRepository.findMainOwnersByRunIds(runIds)) {
            out.computeIfAbsent((Long) row[0], k -> new ArrayList<>()).add((Long) row[1]);
        }
        return out;
    }

    private TestingDto.RunResponse toRunResponse(TestRun r, TestingDto.RunStats stats) {
        return toRunResponse(r, stats, mainOwners(List.of(r.getId())).getOrDefault(r.getId(), List.of()));
    }

    private TestingDto.RunResponse toRunResponse(TestRun r, TestingDto.RunStats stats, List<Long> owners) {
        return new TestingDto.RunResponse(r.getId(), r.getUpdateId(), r.getName(), r.getClosedAt(), r.getCreatedAt(), stats,
            owners.stream().filter(Objects::nonNull).distinct().toList(), owners.stream().filter(Objects::isNull).count());
    }

    private TestingDto.RunCaseResponse toRunCaseResponse(TestRunCase c) {
        return new TestingDto.RunCaseResponse(c.getId(), c.getRunId(), c.getRunSuiteId(), c.getCaseId(), c.getPlatform(),
            c.getSortOrder(), c.getTitle(), c.getPrecondition(), MAPPER.readTree(c.getStepsJson()), c.getPriority(),
            c.getCode(), c.getCategoryMid(), c.getCategorySub(), c.getScreenId(), c.getRequirementId(), c.getTestData(),
            c.getResult(), c.getNote(), c.getQaItemId(), c.getExecutedAt(), c.getExecutedBy());
    }

    private TestingDto.CaseResponse toCaseResponse(TestCase c) {
        return new TestingDto.CaseResponse(c.getId(), c.getProjectId(), c.getSuiteId(), c.getTitle(),
            c.getPrecondition(), MAPPER.readTree(c.getStepsJson()), c.getPriority(), c.getOrigin(),
            c.getFlowId(), c.isFlowStale(), c.getCode(), c.getCategoryMid(), c.getCategorySub(), c.getScreenId(),
            c.getRequirementId(), c.getTestData(), c.getCreatedAt(), c.getUpdatedAt());
    }

    private TestingDto.FlowResponse toFlowResponse(TestFlow f) {
        return new TestingDto.FlowResponse(f.getId(), f.getProjectId(), f.getUpdateId(), f.getName(),
            MAPPER.readTree(f.getGraphJson()), f.getUpdatedAt());
    }
}
