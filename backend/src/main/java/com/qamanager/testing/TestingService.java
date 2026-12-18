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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

@Service
@Transactional(readOnly = true)
public class TestingService {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    /** 시나리오 하나를 케이스별로 나눌 수 있는 최대 수 (프론트 MAX_VARIANTS 와 같은 값) */
    private static final int MAX_BRANCHES = 20;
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
    private final TestCaseHistoryRepository historyRepository;

    public TestingService(TestSuiteRepository suiteRepository,
                          TestCaseRepository caseRepository,
                          TestFlowRepository flowRepository,
                          TestRunRepository runRepository,
                          TestRunCaseRepository runCaseRepository,
                          TestRunSuiteRepository runSuiteRepository,
                          TeamMemberRepository memberRepository,
                          ProjectRepository projectRepository,
                          ProjectUpdateRepository updateRepository,
                          TestAssignmentService assignments,
                          TestCaseHistoryRepository historyRepository) {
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
        this.historyRepository = historyRepository;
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

    /**
     * 케이스를 고친다. 실제로 바뀐 항목이 있으면 수정 이력을 남기고, 종료되지 않은 런에 들어 있는 이 케이스의 실행 항목을
     * 새 내용으로 맞춘다. 수행 내용(제목·사전 조건·테스트 데이터·스텝)이 바뀌었으면 그 항목들의 정·부 결과와 메모도
     * 대기로 되돌리고 무엇을 되돌렸는지 이력에 함께 적는다. 종료된 런은 건드리지 않는다.
     */
    @Transactional
    public TestingDto.CaseResponse updateCase(Long id, TestingDto.CaseUpdateRequest req, Long memberId) {
        TestCase c = caseRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("테스트 케이스를 찾을 수 없습니다."));
        TestCaseChanges.Snapshot before = TestCaseChanges.Snapshot.of(c);
        String stepsJson = req.steps() != null ? writeSteps(req.steps()) : null;
        String priority = req.priority() != null ? normalizePriority(req.priority()) : null;
        Long prevSuiteId = c.getSuiteId();
        c.update(req.suiteId(), req.title(), req.precondition(), stepsJson, priority);
        c.updateDetails(req.code(), req.categoryMid(), req.categorySub(), req.screenId(), req.requirementId(), req.testData());
        // 사용자가 직접 손본 케이스는 stale 표시를 해제한다 (검토 완료로 간주).
        if (stepsJson != null || req.title() != null) c.markFlowStale(false);
        // 다른 스위트로 옮기면 그 스위트의 맨 뒤로
        if (!Objects.equals(prevSuiteId, c.getSuiteId())) c.changeSortOrder(caseRepository.maxSortOrder(c.getProjectId()) + 1);

        TestCaseChanges.Diff diff = TestCaseChanges.diff(before, c, MAPPER);
        if (diff.changes().isEmpty()) return toCaseResponse(c).withResets(0, 0);
        List<TestRunCase> reset = syncOpenRunItems(c);
        List<Map<String, Object>> resets = describeResets(reset);
        historyRepository.save(new TestCaseHistory(id, memberId, MAPPER.writeValueAsString(diff.changes()),
            resets.isEmpty() ? null : MAPPER.writeValueAsString(resets)));
        // 이력에 지우기 전 결과를 적은 뒤에 지운다
        reset.forEach(TestRunCase::resetResults);
        return toCaseResponse(c).withResets((int) reset.stream().map(TestRunCase::getRunId).distinct().count(), reset.size());
    }

    /**
     * 진행 중인 런의 실행 항목 내용을 지금 케이스로 맞춘다. 결과를 지울지는 항목마다 정한다 —
     * 그 항목이 담고 있던 수행 내용이 새 내용과 다를 때만 (이번 수정이 중요도뿐이어도, 항목이 더 옛 내용이면 지운다).
     * @return 결과를 지워야 하는(결과·메모가 있던) 항목
     */
    private List<TestRunCase> syncOpenRunItems(TestCase c) {
        List<TestRunCase> toReset = new ArrayList<>();
        for (TestRunCase item : runCaseRepository.findOpenByCaseIdForUpdate(c.getId())) {
            boolean changed = contentChanged(item, c);
            if (changed) item.markCaseUpdated(c, java.time.LocalDateTime.now()); // 실행 화면에 'TC 수정' 표시
            else item.refreshSnapshot(c);
            if (changed && item.hasRecord()) toReset.add(item);
        }
        return toReset;
    }

    private List<Map<String, Object>> describeResets(List<TestRunCase> items) {
        if (items.isEmpty()) return List.of();
        Map<Long, String> runNames = new HashMap<>();
        runRepository.findAllById(items.stream().map(TestRunCase::getRunId).distinct().toList())
            .forEach(r -> runNames.put(r.getId(), r.getName()));
        // 케이스별 분기로 같은 케이스가 여러 번 들어간 런은 어느 분기의 항목인지도 적는다
        Map<Long, String> branchLabels = new HashMap<>();
        runSuiteRepository.findAllById(items.stream().map(TestRunCase::getRunSuiteId).filter(Objects::nonNull).distinct().toList())
            .forEach(s -> branchLabels.put(s.getId(), s.getBranchLabel()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (TestRunCase item : items) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("runId", item.getRunId());
            m.put("runName", runNames.get(item.getRunId()));
            m.put("platform", item.getPlatform());
            m.put("branchLabel", branchLabels.get(item.getRunSuiteId()));
            m.put("mainResult", item.getMainResult());
            m.put("subResult", item.getSubResult());
            out.add(m);
        }
        return out;
    }

    /** 케이스 수정 이력, 최신부터 */
    public List<TestingDto.CaseHistoryResponse> listCaseHistory(Long caseId) {
        if (!caseRepository.existsById(caseId)) throw ApiException.notFound("테스트 케이스를 찾을 수 없습니다.");
        return historyRepository.findByCaseIdOrderByIdDesc(caseId).stream()
            .map(h -> new TestingDto.CaseHistoryResponse(h.getId(), h.getMemberId(), h.getCreatedAt(),
                MAPPER.readTree(h.getChangesJson()), h.getResetsJson() == null ? null : MAPPER.readTree(h.getResetsJson())))
            .toList();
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
        Map<Long, String> branchLabels = new HashMap<>();
        runSuiteRepository.findAllById(byRun.values().stream().flatMap(List::stream)
                .map(TestRunCase::getRunSuiteId).filter(Objects::nonNull).distinct().toList())
            .forEach(s -> branchLabels.put(s.getId(), s.getBranchLabel()));
        return runs.stream().map(run -> {
            List<TestRunCase> items = byRun.get(run.getId()).stream()
                .sorted(java.util.Comparator.comparing(TestRunCase::getSortOrder).thenComparing(TestRunCase::getId)).toList();
            boolean changed = items.stream().anyMatch(rc -> contentChanged(rc, tc));
            var u = updates.get(run.getUpdateId());
            return new TestingDto.CaseRunHistory(run.getId(), run.getName(), run.getUpdateId(),
                u != null ? u.getVersion() : null, u != null ? u.getTitle() : null,
                run.getCreatedAt(), run.getClosedAt(), changed,
                items.stream().map(rc -> TestingDto.CaseRunItem.from(rc, branchLabels.get(rc.getRunSuiteId()))).toList());
        }).toList();
    }

    /**
     * 런에 복사된 내용이 지금 케이스와 다른지 — 수행 방법에 영향을 주는 제목·사전 조건·테스트 데이터·스텝만 본다.
     * 비어 있음(null)과 빈 문자열, 앞뒤 공백 차이는 같게 본다. 스텝은 JSON 값으로 비교한다(키 순서 무관, 참고 이미지 변경은 다름).
     * 케이스 수정 이력({@link TestCaseChanges})과 같은 기준이다.
     */
    static boolean contentChanged(TestRunCase rc, TestCase tc) {
        return !sameText(rc.getTitle(), tc.getTitle()) || !sameText(rc.getPrecondition(), tc.getPrecondition())
            || !sameText(rc.getTestData(), tc.getTestData()) || !sameSteps(rc.getStepsJson(), tc.getStepsJson());
    }

    private static boolean sameText(String a, String b) {
        return Objects.equals(Texts.blankToNull(a), Texts.blankToNull(b));
    }

    private static boolean sameSteps(String a, String b) {
        return Objects.equals(a, b) || MAPPER.readTree(a).equals(MAPPER.readTree(b));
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
            if (rc.lastExecutedAt() != null) lastExecuted.merge(rc.getCaseId(), rc.lastExecutedAt(), (a, b) -> a.isAfter(b) ? a : b);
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
    public TestingDto.RunDetailResponse createRun(Long updateId, TestingDto.RunCreateRequest req, Long memberId) {
        Long projectId = projectIdOf(updateId);
        List<RunItem> wanted = runItems(req);
        List<TestCase> cases = caseRepository.findByIdIn(wanted.stream().map(RunItem::caseId).distinct().toList());
        if (cases.isEmpty()) throw ApiException.badRequest("선택된 테스트 케이스가 없습니다.");
        if (cases.stream().anyMatch(c -> !projectId.equals(c.getProjectId()))) {
            throw ApiException.badRequest("다른 프로젝트의 테스트 케이스가 있습니다.");
        }
        Map<Long, List<TestRunSuite>> ownersBySuite = ownersFrom(req.ownersFromRunId(), projectId);
        Map<Long, TestCase> byId = new HashMap<>();
        cases.forEach(c -> byId.put(c.getId(), c));

        // 시나리오(원본 스위트)마다 실행할 OS
        Map<Long, List<String>> platformsBySuite = new HashMap<>();
        for (RunItem item : wanted) {
            TestCase src = byId.get(item.caseId());
            if (src == null || src.getSuiteId() == null) continue;
            List<String> keys = platformsBySuite.computeIfAbsent(src.getSuiteId(), k -> new ArrayList<>());
            item.platforms().forEach(p -> keys.add(RunPlatforms.key(p)));
        }
        platformsBySuite.replaceAll((id, keys) -> RunPlatforms.sorted(keys));
        List<Placement> placements = placements(req, platformsBySuite.keySet());
        Map<Slot, Map<String, Long>> pickedOwners = pickedOwners(req.owners(), platformsBySuite, placements);
        Map<Long, List<String>> sourcePlatforms = RunPlatforms.bySuite(runCaseRepository,
            ownersBySuite.values().stream().flatMap(List::stream).map(TestRunSuite::getId).toList());

        TestRun run = new TestRun(updateId, req.name().trim());
        if (req.flow() != null) run.drawFlow(MAPPER.writeValueAsString(req.flow().graph()));
        run = runRepository.save(run);

        // 회차별 시나리오 수행 정보: 고른 케이스가 속한 스위트마다 하나, 흐름에서 케이스별로 나뉘면 케이스마다 하나.
        Map<Long, List<Long>> runSuiteIdsBySuite = new HashMap<>();
        List<TestAssignmentService.Change> picked = new ArrayList<>();
        int suiteOrder = 0;
        for (Placement p : placements) {
            Long suiteId = p.suite().getId();
            TestRunSuite runSuite = new TestRunSuite(run.getId(), p.suite(), suiteOrder++);
            if (p.node() != null) runSuite.placeInFlow(p.node(), p.branchKey(), p.branchLabel());
            inheritOwners(runSuite, platformsBySuite.get(suiteId), ownersBySuite.getOrDefault(suiteId, List.of()), sourcePlatforms);
            // 이어받은 담당자는 알리지 않고, 이번에 새로 고른 담당자에게만 알린다
            picked.add(new TestAssignmentService.Change(runSuite, TestAssignmentService.Assignees.of(runSuite)));
            pickedOwners.getOrDefault(new Slot(suiteId, null), Map.of()).forEach(runSuite::assignOwner);
            pickedOwners.getOrDefault(new Slot(suiteId, p.branchKey()), Map.of()).forEach(runSuite::assignOwner);
            runSuiteIdsBySuite.computeIfAbsent(suiteId, k -> new ArrayList<>()).add(runSuiteRepository.save(runSuite).getId());
        }
        int order = 0;
        List<TestRunCase> items = new ArrayList<>();
        for (RunItem item : wanted) {
            TestCase src = byId.get(item.caseId());
            if (src == null) continue; // 사이 삭제된 케이스는 조용히 제외
            List<Long> runSuiteIds = src.getSuiteId() == null ? null : runSuiteIdsBySuite.get(src.getSuiteId());
            if (runSuiteIds == null) runSuiteIds = java.util.Collections.singletonList(null);
            for (Long runSuiteId : runSuiteIds) {
                for (String platform : item.platforms()) {
                    items.add(new TestRunCase(run.getId(), runSuiteId, src, order++, platform));
                }
            }
        }
        runCaseRepository.saveAll(items);
        assignments.publishNewlyAssigned(run, picked, memberId);
        return getRunDetail(run.getId());
    }

    /** 런에 놓을 시나리오 하나. 흐름이 없으면 node 는 null, branchKey 는 빈 문자열 */
    private record Placement(TestSuite suite, String node, String branchKey, String branchLabel) {}

    /** 담당자를 지정할 자리. branchKey null 은 그 시나리오의 모든 케이스 */
    private record Slot(Long suiteId, String branchKey) {}

    /** 런에 놓을 시나리오를 수행 순서대로. 흐름이 있으면 흐름 그대로, 없으면 시나리오마다 하나씩. */
    private List<Placement> placements(TestingDto.RunCreateRequest req, Set<Long> suiteIds) {
        if (req.flow() == null) {
            return orderedSuites(suiteIds, req.suiteOrder()).stream().map(s -> new Placement(s, null, "", null)).toList();
        }
        if (req.suiteOrder() != null) throw ApiException.badRequest("flow 와 suiteOrder 는 함께 보낼 수 없습니다.");
        List<TestingDto.RunFlowScenario> scenarios = req.flow().scenarios();
        Map<Long, Integer> count = new HashMap<>();
        Set<Slot> seen = new HashSet<>();
        for (TestingDto.RunFlowScenario s : scenarios) {
            if (!seen.add(new Slot(s.suiteId(), s.branchKey()))) throw ApiException.badRequest("흐름에 같은 시나리오와 케이스가 두 번 들어 있습니다.");
            if (count.merge(s.suiteId(), 1, Integer::sum) > MAX_BRANCHES) {
                throw ApiException.badRequest("시나리오 하나는 케이스 " + MAX_BRANCHES + "개까지 나눌 수 있습니다.");
            }
        }
        if (!count.keySet().equals(suiteIds)) throw ApiException.badRequest("흐름의 시나리오가 선택한 테스트 케이스의 시나리오와 다릅니다.");
        Map<Long, TestSuite> byId = new HashMap<>();
        suiteRepository.findAllById(suiteIds).forEach(s -> byId.put(s.getId(), s));
        return scenarios.stream().filter(s -> byId.containsKey(s.suiteId()))
            .map(s -> new Placement(byId.get(s.suiteId()), s.node(), s.branchKey(), s.branchLabel())).toList();
    }

    /** 요청의 시나리오 × OS 담당자(정). 자리 → (OS 키 → 멤버 id, 미지정은 null 값). */
    private Map<Slot, Map<String, Long>> pickedOwners(List<TestingDto.RunOwnerRequest> requested,
                                                      Map<Long, List<String>> platformsBySuite, List<Placement> placements) {
        Map<Slot, Map<String, Long>> out = new HashMap<>();
        if (requested == null) return out;
        Set<Slot> slots = new HashSet<>();
        placements.forEach(p -> slots.add(new Slot(p.suite().getId(), p.branchKey())));
        for (TestingDto.RunOwnerRequest o : requested) {
            String key = TestAssignmentService.ownerKey(o.platform());
            Slot slot = new Slot(o.suiteId(), o.branchKey());
            if (!platformsBySuite.getOrDefault(o.suiteId(), List.of()).contains(key)
                || (o.branchKey() != null && !slots.contains(slot))) {
                throw ApiException.badRequest("담당자를 지정한 시나리오나 OS가 이 런에 없습니다.");
            }
            if (o.memberId() != 0 && !memberRepository.existsById(o.memberId())) {
                throw ApiException.badRequest("존재하지 않는 멤버입니다: " + o.memberId());
            }
            out.computeIfAbsent(slot, k -> new HashMap<>()).put(key, o.memberId() == 0 ? null : o.memberId());
        }
        return out;
    }

    /** 런의 시나리오 순서: 요청한 순서, 나머지는 프로젝트 순서로 뒤에. */
    private List<TestSuite> orderedSuites(Set<Long> suiteIds, List<Long> requested) {
        List<Long> first = requested == null ? List.of() : requested;
        if (new HashSet<>(first).size() != first.size() || !suiteIds.containsAll(first)) {
            throw ApiException.badRequest("시나리오 순서에 이 런에 없거나 중복된 시나리오가 있습니다.");
        }
        return suiteRepository.findAllById(suiteIds).stream()
            .sorted(Comparator.comparingInt((TestSuite s) -> first.contains(s.getId()) ? first.indexOf(s.getId()) : first.size())
                .thenComparingInt(TestSuite::getSortOrder).thenComparing(TestSuite::getId))
            .toList();
    }

    /**
     * 이전 런의 담당자·확인자를 이어받는다. 같은 케이스가 있으면 그 케이스에서, 없으면 모든 케이스에서 같은 사람일 때만.
     * 이전 런에 없던 OS는 그때 담당자(정)가 모든 OS에서 같은 사람이었을 때만 그 사람으로.
     */
    private static void inheritOwners(TestRunSuite target, List<String> platforms, List<TestRunSuite> sources,
                                      Map<Long, List<String>> sourcePlatforms) {
        List<TestRunSuite> same = sources.stream().filter(s -> s.getBranchKey().equals(target.getBranchKey())).toList();
        List<TestRunSuite> from = same.isEmpty() ? sources : same;
        for (String key : platforms) {
            target.assignOwner(key, shared(from, s -> {
                List<String> had = sourcePlatforms.getOrDefault(s.getId(), List.of());
                return had.contains(key) ? s.getOwners().get(key) : s.commonOwner(had);
            }));
        }
        target.assign(shared(from, TestRunSuite::getOwnerSubId), shared(from, TestRunSuite::getReviewerId));
    }

    /** 모두 같은 값이면 그 값, 아니면 null */
    private static Long shared(List<TestRunSuite> suites, java.util.function.Function<TestRunSuite, Long> value) {
        Set<Long> values = new HashSet<>();
        suites.forEach(s -> values.add(value.apply(s)));
        return values.size() == 1 ? values.iterator().next() : null;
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

    /** 원본 스위트 id → 담당자를 이어받을 이전 런의 시나리오(케이스마다 하나). runId 가 없으면 빈 맵. */
    private Map<Long, List<TestRunSuite>> ownersFrom(Long runId, Long projectId) {
        if (runId == null) return Map.of();
        if (!projectId.equals(projectIdOf(findRun(runId).getUpdateId()))) {
            throw ApiException.badRequest("다른 프로젝트의 테스트 런입니다.");
        }
        Map<Long, List<TestRunSuite>> out = new HashMap<>();
        for (TestRunSuite s : runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(runId)) {
            if (s.getSuiteId() != null) out.computeIfAbsent(s.getSuiteId(), k -> new ArrayList<>()).add(s);
        }
        return out;
    }

    public TestingDto.RunDetailResponse getRunDetail(Long runId) {
        TestRun run = findRun(runId);
        List<TestRunCase> items = runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(runId);
        List<TestingDto.RunCaseResponse> cases = items.stream().map(this::toRunCaseResponse).toList();
        Map<Long, List<String>> platforms = platformsOf(items);
        List<TestRunSuite> suites = runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(runId);
        return new TestingDto.RunDetailResponse(toRunResponse(run, countsOf(items), suites, platforms),
            suites.stream().map(s -> TestingDto.RunSuiteResponse.from(s, platforms.getOrDefault(s.getId(), List.of()))).toList(),
            cases, run.getFlowJson() == null ? null : MAPPER.readTree(run.getFlowJson()));
    }

    @Transactional
    public TestingDto.RunResponse updateRun(Long runId, TestingDto.RunUpdateRequest req) {
        TestRun run = findRun(runId);
        run.setClosed(req.closed());
        List<TestRunCase> items = runCaseRepository.findByRunIdOrderBySortOrderAscIdAsc(runId);
        return toRunResponse(run, countsOf(items), runSuiteRepository.findByRunIdOrderBySortOrderAscIdAsc(runId), platformsOf(items));
    }

    /**
     * 런을 같은 업데이트에 복제한다 — 실행 항목과 회차별 시나리오 정보·담당자는 항상 옮긴다.
     * keepResults 면 결과·메모·테스터·연결 QA 까지, 아니면 모두 대기 상태로. 복제본은 진행 중(열림) 상태로 시작한다.
     * 케이스 내용은 지금 TC 내용으로 채우고, 수행 내용이 바뀐 항목은 keepResults 여도 대기로 시작한다. 그런 항목에는 '수정됨' 표시를 남긴다.
     */
    @Transactional
    public TestingDto.RunDetailResponse duplicateRun(Long runId, String name, boolean keepResults) {
        TestRun src = findRun(runId);
        String copyName = name == null || name.isBlank() ? src.getName() + " (복제)" : name.trim();
        if (copyName.length() > 150) copyName = copyName.substring(0, 150);
        TestRun copy = new TestRun(src.getUpdateId(), copyName);
        copy.drawFlow(src.getFlowJson());
        TestRun run = runRepository.save(copy);
        TestRunCopier.copyItems(runSuiteRepository, runCaseRepository, src.getId(), run.getId(), keepResults, Map.of(), caseRepository);
        return getRunDetail(run.getId());
    }

    @Transactional
    public void deleteRun(Long runId) {
        runRepository.delete(findRun(runId)); // 없으면 404. 실행 항목·런 시나리오는 DB CASCADE 로 함께 삭제
    }

    @Transactional
    public TestingDto.RunCaseResponse updateRunCase(Long id, TestingDto.RunCaseUpdateRequest req, Long memberId) {
        TestRunCase c = runCaseRepository.findForUpdateById(id)
            .orElseThrow(() -> ApiException.notFound("실행 항목을 찾을 수 없습니다."));
        requireOpenRun(c.getRunId());
        if (req.result() != null) validateEnum(TestRunCase.Result.class, req.result(), "결과 값");
        c.recordResult(slotToRecord(c, req.role(), memberId), req.result(), req.note(), req.qaItemId(), memberId);
        return toRunCaseResponse(c);
    }

    /** 결과를 남길 칸. 역할을 안 보내면 그 OS의 정이 아닌 부담당자만 부의 칸에 남긴다. */
    private TestRunCase.Slot slotToRecord(TestRunCase c, String role, Long memberId) {
        if (role != null) validateEnum(TestRunCase.Slot.class, role, "역할");
        if (TestRunCase.Slot.MAIN.name().equals(role)) return TestRunCase.Slot.MAIN;
        TestRunSuite s = c.getRunSuiteId() == null ? null : runSuiteRepository.findById(c.getRunSuiteId()).orElse(null);
        Long sub = s == null ? null : s.getOwnerSubId();
        if (role != null) {
            if (sub == null && !c.hasSubRecord()) throw ApiException.badRequest("담당자(부)가 없는 시나리오입니다.");
            return TestRunCase.Slot.SUB;
        }
        boolean mine = sub != null && sub.equals(memberId)
            && !sub.equals(s.getOwners().get(RunPlatforms.key(c.getPlatform())));
        return mine ? TestRunCase.Slot.SUB : TestRunCase.Slot.MAIN;
    }

    public TestingDto.RunSuiteResponse getRunSuite(Long id) {
        TestRunSuite s = runSuiteRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("런 시나리오를 찾을 수 없습니다."));
        return TestingDto.RunSuiteResponse.from(s, platformsOf(s));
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
        List<String> platforms = platformsOf(s);
        Map<String, Long> owners = new HashMap<>();
        for (TestingDto.SuiteOwner o : req.owners() == null ? List.<TestingDto.SuiteOwner>of() : req.owners()) {
            String key = TestAssignmentService.ownerKey(o.platform());
            if (!platforms.contains(key)) throw ApiException.badRequest("이 시나리오에 없는 OS입니다: " + RunPlatforms.label(key));
            if (o.memberId() == null || o.memberId() == 0) continue;
            if (!memberRepository.existsById(o.memberId())) throw ApiException.badRequest("존재하지 않는 멤버입니다: " + o.memberId());
            owners.put(key, o.memberId());
        }
        TestAssignmentService.Assignees before = TestAssignmentService.Assignees.of(s);
        if (req.owners() != null) platforms.forEach(key -> s.assignOwner(key, owners.get(key)));
        else if (req.ownerMainId() != null) platforms.forEach(key -> s.assignOwner(key, req.ownerMainId()));
        s.replace(req.ownerSubId(), req.reviewerId(), req.status(), req.result(), req.note(),
            req.startedAt(), req.completedAt(), req.reviewedAt());
        assignments.publishNewlyAssigned(run, List.of(new TestAssignmentService.Change(s, before)), memberId);
        return TestingDto.RunSuiteResponse.from(s, platforms);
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
        Map<Long, ResultCounts> counts = new HashMap<>();
        for (Object[] row : runCaseRepository.countResultsByRunIds(ids)) {
            counts.computeIfAbsent((Long) row[0], k -> new ResultCounts()).add((String) row[1], (String) row[2], (Long) row[3]);
        }
        Map<Long, List<TestRunSuite>> suites = new HashMap<>();
        for (TestRunSuite s : runSuiteRepository.findByRunIdInOrderBySortOrderAscIdAsc(ids)) {
            suites.computeIfAbsent(s.getRunId(), k -> new ArrayList<>()).add(s);
        }
        Map<Long, List<String>> platforms = RunPlatforms.bySuite(runCaseRepository,
            suites.values().stream().flatMap(List::stream).map(TestRunSuite::getId).toList());
        return runs.stream().map(r -> toRunResponse(r, counts.getOrDefault(r.getId(), new ResultCounts()),
            suites.getOrDefault(r.getId(), List.of()), platforms)).toList();
    }

    /** 런 하나의 OS × 결과별 항목 수 */
    private static final class ResultCounts {
        private final Map<String, Map<String, Long>> byPlatform = new TreeMap<>(RunPlatforms::compare);

        void add(String platform, String result, long n) {
            byPlatform.computeIfAbsent(RunPlatforms.key(platform), k -> new HashMap<>()).merge(result, n, Long::sum);
        }

        TestingDto.RunStats total() {
            Map<String, Long> sum = new HashMap<>();
            byPlatform.values().forEach(m -> m.forEach((result, n) -> sum.merge(result, n, Long::sum)));
            return statsOf(sum);
        }

        /** OS 구분이 없는 런(공통뿐)은 비운다 */
        List<TestingDto.PlatformStats> perPlatform() {
            if (byPlatform.keySet().stream().allMatch(RunPlatforms.COMMON::equals)) return List.of();
            return byPlatform.entrySet().stream()
                .map(e -> new TestingDto.PlatformStats(RunPlatforms.platform(e.getKey()), statsOf(e.getValue()))).toList();
        }
    }

    private static ResultCounts countsOf(List<TestRunCase> items) {
        ResultCounts out = new ResultCounts();
        for (TestRunCase c : items) out.add(c.getPlatform(), c.getResult(), 1);
        return out;
    }

    private static TestingDto.RunStats statsOf(Map<String, Long> c) {
        long total = c.values().stream().mapToLong(Long::longValue).sum();
        return new TestingDto.RunStats(total, c.getOrDefault("PASS", 0L), c.getOrDefault("FAIL", 0L),
            c.getOrDefault("BLOCKED", 0L), c.getOrDefault("SKIP", 0L), c.getOrDefault("NT", 0L),
            c.getOrDefault("NA", 0L), c.getOrDefault("PENDING", 0L));
    }

    /** 런 시나리오 id → 실행 항목이 있는 OS 키 */
    private static Map<Long, List<String>> platformsOf(List<TestRunCase> items) {
        Map<Long, List<String>> out = new HashMap<>();
        for (TestRunCase c : items) {
            if (c.getRunSuiteId() != null) {
                out.computeIfAbsent(c.getRunSuiteId(), k -> new ArrayList<>()).add(RunPlatforms.key(c.getPlatform()));
            }
        }
        out.replaceAll((id, keys) -> RunPlatforms.sorted(keys));
        return out;
    }

    private List<String> platformsOf(TestRunSuite s) {
        return RunPlatforms.bySuite(runCaseRepository, List.of(s.getId())).getOrDefault(s.getId(), List.of());
    }

    private TestingDto.RunResponse toRunResponse(TestRun r, ResultCounts counts, List<TestRunSuite> suites,
                                                 Map<Long, List<String>> platforms) {
        List<Long> owners = new ArrayList<>();
        long unassigned = 0;
        for (TestRunSuite s : suites) {
            List<Long> own = new ArrayList<>();
            for (String key : platforms.getOrDefault(s.getId(), List.of())) own.add(s.getOwners().get(key));
            if (own.contains(null)) unassigned++;
            own.stream().filter(id -> id != null && !owners.contains(id)).forEach(owners::add);
        }
        return new TestingDto.RunResponse(r.getId(), r.getUpdateId(), r.getName(), r.getClosedAt(), r.getCreatedAt(),
            counts.total(), owners, unassigned, counts.perPlatform());
    }

    private TestingDto.RunCaseResponse toRunCaseResponse(TestRunCase c) {
        return new TestingDto.RunCaseResponse(c.getId(), c.getRunId(), c.getRunSuiteId(), c.getCaseId(), c.getPlatform(),
            c.getSortOrder(), c.getTitle(), c.getPrecondition(), MAPPER.readTree(c.getStepsJson()), c.getPriority(),
            c.getCode(), c.getCategoryMid(), c.getCategorySub(), c.getScreenId(), c.getRequirementId(), c.getTestData(),
            c.getResult(), c.getNote(), c.getQaItemId(), c.getExecutedAt(), c.getExecutedBy(),
            c.getMainResult(), TestingDto.SubResult.from(c), c.getCaseUpdatedAt());
    }

    private TestingDto.CaseResponse toCaseResponse(TestCase c) {
        return new TestingDto.CaseResponse(c.getId(), c.getProjectId(), c.getSuiteId(), c.getTitle(),
            c.getPrecondition(), MAPPER.readTree(c.getStepsJson()), c.getPriority(), c.getOrigin(),
            c.getFlowId(), c.isFlowStale(), c.getCode(), c.getCategoryMid(), c.getCategorySub(), c.getScreenId(),
            c.getRequirementId(), c.getTestData(), c.getCreatedAt(), c.getUpdatedAt(), null, null);
    }

    private TestingDto.FlowResponse toFlowResponse(TestFlow f) {
        return new TestingDto.FlowResponse(f.getId(), f.getProjectId(), f.getUpdateId(), f.getName(),
            MAPPER.readTree(f.getGraphJson()), f.getUpdatedAt());
    }
}
