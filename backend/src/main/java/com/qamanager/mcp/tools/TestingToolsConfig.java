package com.qamanager.mcp.tools;

import com.qamanager.projectupdate.ProjectUpdateService;
import com.qamanager.projectupdate.UpdateDto;
import com.qamanager.projectupdate.UpdateStatus;
import com.qamanager.testing.TestingDto;
import com.qamanager.testing.TestingService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static com.qamanager.mcp.tools.McpTool.SCOPE_READ;
import static com.qamanager.mcp.tools.McpTool.SCOPE_WRITE;
import static com.qamanager.mcp.tools.ToolSchemas.array;
import static com.qamanager.mcp.tools.ToolSchemas.bool;
import static com.qamanager.mcp.tools.ToolSchemas.integer;
import static com.qamanager.mcp.tools.ToolSchemas.object;
import static com.qamanager.mcp.tools.ToolSchemas.oneOf;
import static com.qamanager.mcp.tools.ToolSchemas.string;

/**
 * 업데이트 생성과 테스트(스위트·케이스·플로우·런) 도구.
 *
 * 웹 API 와 같은 서비스를 그대로 부른다 — 웹에서 멤버 누구나 쓰는 기능이라 별도 권한 구분은 없다.
 * 삭제 도구는 두지 않는다(되돌릴 수 없는 작업은 웹에서만).
 */
@Configuration
public class TestingToolsConfig {

    static final int NAME_MAX = 150;
    static final int SUITE_NAME_MAX = 100;
    static final int TITLE_MAX = 200;
    static final int TEXT_MAX = 4000;
    static final int NOTE_MAX = 2000;
    static final int VERSION_MAX = 50;
    /** 통합테스트 양식 필드 (TC ID · 시나리오 ID 는 50자, 나머지 100자) */
    static final int CODE_MAX = 50;
    static final int FIELD_MAX = 100;
    static final int MAX_CASES_PER_CALL = 50;
    static final int MAX_RUN_CASES = 500;
    static final int PAGE_DEFAULT = 50;
    static final int PAGE_MAX = 200;
    /** 테스트 케이스 중요도 (P0 오픈 필수 · P1 일반 · P2 UI·드문 기능) */
    static final List<String> PRIORITIES = List.of("P0", "P1", "P2");
    static final List<String> UPDATE_STATUSES = Arrays.stream(UpdateStatus.values()).map(UpdateStatus::getCode).toList();
    static final List<String> PLATFORMS = List.of("PC", "ANDROID", "IOS");
    private static final List<String> OWNER_PLATFORMS = List.of("PC", "ANDROID", "IOS", "COMMON");
    /** NT: 테스트 불가(환경 미비·Spec Out), NA: 미구현·플랫폼 미지원 */
    static final List<String> RESULTS = List.of("PENDING", "PASS", "FAIL", "BLOCKED", "SKIP", "NT", "NA");
    /** 결과를 남기는 칸 */
    static final List<String> RESULT_ROLES = List.of("MAIN", "SUB");
    /** 회차별 시나리오 상태 · 결과 */
    static final List<String> RUN_SUITE_STATUSES = List.of("NOT_STARTED", "IN_PROGRESS", "RETEST", "DONE");
    static final List<String> RUN_SUITE_RESULTS = List.of("PENDING", "PASS", "FAIL", "BLOCKED", "NT");

    private final TestingService testing;
    private final ProjectUpdateService updates;

    public TestingToolsConfig(TestingService testing, ProjectUpdateService updates) {
        this.testing = testing;
        this.updates = updates;
    }

    /* ─────────────── 업데이트 ─────────────── */

    @Bean
    McpTool createUpdateTool() {
        return new FunctionalTool("create_update", SCOPE_WRITE,
                "프로젝트에 업데이트(버전)를 새로 만든다. 같은 버전이 이미 있는지 list_updates 로 먼저 확인한다. "
                        + "projectId 는 list_projects 로 찾는다. 상태 기본값은 in_progress(진행 중).",
                object(List.of("projectId", "version", "title"),
                        "projectId", integer("프로젝트 id"),
                        "version", string("버전 (예: 1.2.0)", VERSION_MAX),
                        "title", string("제목", TITLE_MAX),
                        "description", string("내용 (Markdown)", TEXT_MAX),
                        "status", oneOf("상태(기본 in_progress)", UPDATE_STATUSES)),
                (args, memberId) -> {
                    Long projectId = args.requireLong("projectId");
                    String version = args.requireString("version", VERSION_MAX);
                    String title = args.requireString("title", TITLE_MAX);
                    String description = args.optString("description", TEXT_MAX);
                    UpdateStatus status = args.optEnumByCode("status", UpdateStatus::from, UPDATE_STATUSES);
                    return updates.create(projectId, new UpdateDto.CreateRequest(version, title, description,
                            status == null ? UpdateStatus.IN_PROGRESS : status));
                });
    }

    /* ─────────────── 스위트·케이스 ─────────────── */

    @Bean
    McpTool listTestSuitesTool() {
        return new FunctionalTool("list_test_suites", SCOPE_READ,
                "프로젝트의 테스트 스위트(통합테스트 시나리오) 목록 — 시나리오 중요도(P0~P2) · 공통 사전조건 · 예상결과 포함. "
                        + "케이스를 스위트에 넣을 때 필요한 suiteId 를 여기서 얻는다.",
                object(List.of("projectId"), "projectId", integer("프로젝트 id")),
                (args, memberId) -> testing.listSuites(args.requireLong("projectId")));
    }

    @Bean
    McpTool createTestSuiteTool() {
        return new FunctionalTool("create_test_suite", SCOPE_WRITE,
                "프로젝트에 테스트 스위트(통합테스트 시나리오)를 만든다. 같은 이름이 있는지 list_test_suites 로 먼저 확인한다. "
                        + "platforms 는 이 시나리오를 수행할 기본 OS 로, 테스트 런을 만들 때 기본 선택된다.",
                object(List.of("projectId", "name"),
                        "projectId", integer("프로젝트 id"),
                        "name", string("스위트 이름(시나리오 제목)", SUITE_NAME_MAX),
                        "code", string("시나리오 ID (예: 스캔-진입-001)", CODE_MAX),
                        "category", string("대분류 — 화면에서 스위트를 이 값으로 묶는다", FIELD_MAX),
                        "categoryMid", string("중분류", FIELD_MAX),
                        "screenId", string("화면 ID", FIELD_MAX),
                        "requirementId", string("요구사항 ID", FIELD_MAX),
                        "priority", oneOf("시나리오 중요도. 업데이트에서 빈 문자열이면 지움", PRIORITIES),
                        "precondition", string("시나리오 공통 사전조건 — 소속 TC 모두에 앞서 적용", TEXT_MAX),
                        "expectedResult", string("시나리오 예상결과", TEXT_MAX),
                        "platforms", array("기본 수행 OS", Map.of("type", "string", "enum", PLATFORMS))),
                (args, memberId) -> testing.createSuite(args.requireLong("projectId"),
                        new TestingDto.SuiteCreateRequest(args.requireString("name", SUITE_NAME_MAX),
                                args.optString("code", CODE_MAX),
                                args.optString("category", FIELD_MAX),
                                args.optString("categoryMid", FIELD_MAX),
                                args.optString("screenId", FIELD_MAX),
                                args.optString("requirementId", FIELD_MAX),
                                args.optOneOf("priority", PRIORITIES),
                                args.optString("precondition", TEXT_MAX),
                                args.optString("expectedResult", TEXT_MAX),
                                args.optStringList("platforms", PLATFORMS))));
    }

    @Bean
    McpTool updateTestSuiteTool() {
        return new FunctionalTool("update_test_suite", SCOPE_WRITE,
                "테스트 스위트(시나리오) 하나를 고친다. 보낸 항목만 바뀐다. 이름을 뺀 항목은 빈 문자열(\"\")을 보내면 지운다. "
                        + "platforms 는 보낸 목록으로 통째로 바뀌고, 빈 배열이면 지운다. suiteId 는 list_test_suites 로 찾는다.",
                object(List.of("suiteId"),
                        "suiteId", integer("스위트 id"),
                        "name", string("스위트 이름(시나리오 제목)", SUITE_NAME_MAX),
                        "code", string("시나리오 ID", CODE_MAX),
                        "category", string("대분류", FIELD_MAX),
                        "categoryMid", string("중분류", FIELD_MAX),
                        "screenId", string("화면 ID", FIELD_MAX),
                        "requirementId", string("요구사항 ID", FIELD_MAX),
                        "priority", oneOf("시나리오 중요도. 업데이트에서 빈 문자열이면 지움", PRIORITIES),
                        "precondition", string("시나리오 공통 사전조건 — 소속 TC 모두에 앞서 적용", TEXT_MAX),
                        "expectedResult", string("시나리오 예상결과", TEXT_MAX),
                        "platforms", array("기본 수행 OS", Map.of("type", "string", "enum", PLATFORMS))),
                (args, memberId) -> {
                    TestingDto.SuiteUpdateRequest req = new TestingDto.SuiteUpdateRequest(
                            args.optString("name", SUITE_NAME_MAX), null,
                            clearable(args, "code", CODE_MAX),
                            clearable(args, "category", FIELD_MAX),
                            clearable(args, "categoryMid", FIELD_MAX),
                            clearable(args, "screenId", FIELD_MAX),
                            clearable(args, "requirementId", FIELD_MAX),
                            clearablePriority(args),
                            clearable(args, "precondition", TEXT_MAX),
                            clearable(args, "expectedResult", TEXT_MAX),
                            args.has("platforms") ? args.optStringList("platforms", PLATFORMS) : null);
                    if (req.name() == null && req.code() == null && req.category() == null && req.categoryMid() == null
                            && req.screenId() == null && req.requirementId() == null && req.priority() == null && req.precondition() == null
                            && req.expectedResult() == null
                            && req.platforms() == null) {
                        throw new McpToolException("바꿀 항목이 없습니다. name, code, category, categoryMid, screenId, "
                                + "requirementId, priority, precondition, expectedResult, platforms 중 하나 이상을 보내세요.");
                    }
                    return testing.updateSuite(args.requireLong("suiteId"), req);
                });
    }

    @Bean
    McpTool reorderSuiteCasesTool() {
        return new FunctionalTool("reorder_suite_cases", SCOPE_WRITE,
                "테스트 스위트 안 케이스 순서를 바꾼다. 스위트에 속한 케이스 id 를 빠짐없이 새 순서대로 보낸다 "
                        + "(list_test_cases 에 suiteId 를 주면 지금 순서와 id 를 얻는다). 이후 만드는 테스트 런도 이 순서를 따른다.",
                object(List.of("suiteId", "caseIds"),
                        "suiteId", integer("스위트 id"),
                        "caseIds", array("스위트의 케이스 id 전부, 새 순서대로", Map.of("type", "integer"))),
                (args, memberId) -> {
                    List<Long> caseIds = args.optLongList("caseIds", MAX_RUN_CASES);
                    if (caseIds.isEmpty()) {
                        throw new McpToolException("caseIds 은(는) 필수이고 케이스가 하나 이상 있어야 합니다.");
                    }
                    return testing.reorderSuiteCases(args.requireLong("suiteId"), caseIds);
                });
    }

    @Bean
    McpTool deleteTestSuiteTool() {
        return new FunctionalTool("delete_test_suite", SCOPE_WRITE,
                "테스트 스위트를 지운다. 되돌릴 수 없다. 소속 케이스는 지워지지 않고 미분류로 옮겨진다. "
                        + "이미 만든 테스트 런의 기록은 그대로 남는다. 사용자가 지우라고 한 스위트에만 쓴다.",
                object(List.of("suiteId"), "suiteId", integer("스위트 id")),
                (args, memberId) -> {
                    Long suiteId = args.requireLong("suiteId");
                    testing.deleteSuite(suiteId);
                    return Map.of("deleted", true, "suiteId", suiteId);
                });
    }

    @Bean
    McpTool listTestCasesTool() {
        return new FunctionalTool("list_test_cases", SCOPE_READ,
                "프로젝트의 테스트 케이스 목록(스텝 포함). 스위트 안 순서대로 온다. suiteId 로 스위트를, text 로 제목을 걸러낼 수 있다. "
                        + "결과의 total 이 items 수보다 크면 offset 을 늘려 다음 쪽을 가져온다.",
                object(List.of("projectId"),
                        "projectId", integer("프로젝트 id"),
                        "suiteId", integer("스위트 id. 0 이면 미분류 케이스만"),
                        "text", string("제목 또는 TC ID 에 들어 있는 글자", TITLE_MAX),
                        "limit", integer("한 번에 가져올 수 (기본 " + PAGE_DEFAULT + ", 최대 " + PAGE_MAX + ")"),
                        "offset", integer("건너뛸 수 (기본 0)")),
                (args, memberId) -> {
                    Long suiteId = args.optLong("suiteId");
                    String text = args.optString("text", TITLE_MAX);
                    int limit = args.optInt("limit", PAGE_DEFAULT, 1, PAGE_MAX);
                    int offset = args.optInt("offset", 0, 0, Integer.MAX_VALUE);
                    String needle = text == null ? null : text.toLowerCase(Locale.ROOT);
                    List<TestingDto.CaseResponse> matched = testing.listCases(args.requireLong("projectId")).stream()
                            .filter(c -> suiteId == null
                                    || (suiteId == 0 ? c.suiteId() == null : suiteId.equals(c.suiteId())))
                            .filter(c -> needle == null || c.title().toLowerCase(Locale.ROOT).contains(needle)
                                    || (c.code() != null && c.code().toLowerCase(Locale.ROOT).contains(needle)))
                            .toList();
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("total", matched.size());
                    out.put("items", matched.stream().skip(offset).limit(limit).toList());
                    return out;
                });
    }

    @Bean
    McpTool createTestCasesTool() {
        Map<String, Object> caseSchema = object(List.of("title", "steps"),
                "title", string("케이스 제목", TITLE_MAX),
                "precondition", string("이 케이스만의 사전 조건 — 시나리오 공통 조건은 스위트 precondition 에", TEXT_MAX),
                "steps", TestingToolInputs.stepsSchema("스텝 목록(1개 이상)"),
                "priority", oneOf("중요도(기본 P1)", PRIORITIES),
                "suiteId", integer("이 케이스만 다른 스위트에 넣을 때"),
                "code", string("TC ID (예: TC-001)", CODE_MAX),
                "categoryMid", string("중분류", FIELD_MAX),
                "categorySub", string("소분류", FIELD_MAX),
                "screenId", string("화면 ID", FIELD_MAX),
                "requirementId", string("요구사항 ID", FIELD_MAX),
                "testData", string("테스트 데이터(계정·입력값 등)", TEXT_MAX));
        return new FunctionalTool("create_test_cases", SCOPE_WRITE,
                "테스트 케이스를 한 번에 여러 건(최대 " + MAX_CASES_PER_CALL + "건) 등록한다. 하나라도 형식이 틀리면 아무것도 등록하지 않는다. "
                        + "suiteId 는 list_test_suites 로 찾고, 비우면 미분류로 들어간다. "
                        + "비슷한 케이스가 이미 있는지 list_test_cases 로 먼저 확인한다.",
                object(List.of("projectId", "cases"),
                        "projectId", integer("프로젝트 id"),
                        "suiteId", integer("케이스를 넣을 스위트 id (전체 공통)"),
                        "cases", array("등록할 케이스 목록", caseSchema)),
                (args, memberId) -> {
                    Long projectId = args.requireLong("projectId");
                    Long suiteId = args.optLong("suiteId");
                    List<McpToolArgs> raw = args.optObjectList("cases", MAX_CASES_PER_CALL);
                    if (raw == null || raw.isEmpty()) {
                        throw new McpToolException("cases 은(는) 필수이고 케이스가 하나 이상 있어야 합니다.");
                    }
                    List<TestingDto.CaseCreateRequest> cases = new ArrayList<>(raw.size());
                    for (int i = 0; i < raw.size(); i++) {
                        McpToolArgs c = raw.get(i);
                        try {
                            cases.add(new TestingDto.CaseCreateRequest(
                                    c.optLong("suiteId"),
                                    c.requireString("title", TITLE_MAX),
                                    c.optString("precondition", TEXT_MAX),
                                    TestingToolInputs.requireSteps(c, "steps"),
                                    c.optOneOf("priority", PRIORITIES),
                                    c.optString("code", CODE_MAX),
                                    c.optString("categoryMid", FIELD_MAX),
                                    c.optString("categorySub", FIELD_MAX),
                                    c.optString("screenId", FIELD_MAX),
                                    c.optString("requirementId", FIELD_MAX),
                                    c.optString("testData", TEXT_MAX)));
                        } catch (McpToolException e) {
                            throw new McpToolException("cases[" + i + "]: " + e.getMessage());
                        }
                    }
                    return testing.bulkCreateCases(projectId, new TestingDto.CaseBulkCreateRequest(suiteId, null, cases));
                });
    }

    @Bean
    McpTool updateTestCaseTool() {
        return new FunctionalTool("update_test_case", SCOPE_WRITE,
                "테스트 케이스 하나를 고친다. 보낸 항목만 바뀐다. code·categoryMid·categorySub·screenId·requirementId·testData 는 "
                        + "빈 문자열(\"\")을 보내면 지운다. steps 를 보내면 스텝 전체가 그 내용으로 바뀌고, "
                        + "화면에서 스텝에 붙인 참고 이미지는 사라진다. caseId 는 list_test_cases 로 찾는다. "
                        + "수정은 이력으로 남는다. 제목·사전 조건·테스트 데이터·스텝을 바꾸면 종료되지 않은 런에 들어 있는 "
                        + "이 케이스의 결과·메모가 미수행으로 초기화되고(응답의 resetRuns·resetItems), 내용도 새 것으로 바뀐다.",
                object(List.of("caseId"),
                        "caseId", integer("테스트 케이스 id"),
                        "title", string("제목", TITLE_MAX),
                        "precondition", string("이 케이스만의 사전 조건 — 시나리오 공통 조건은 스위트 precondition 에", TEXT_MAX),
                        "steps", TestingToolInputs.stepsSchema("새 스텝 목록(전체 교체)"),
                        "priority", oneOf("중요도", PRIORITIES),
                        "suiteId", integer("옮길 스위트 id. 0 이면 미분류로"),
                        "code", string("TC ID", CODE_MAX),
                        "categoryMid", string("중분류", FIELD_MAX),
                        "categorySub", string("소분류", FIELD_MAX),
                        "screenId", string("화면 ID", FIELD_MAX),
                        "requirementId", string("요구사항 ID", FIELD_MAX),
                        "testData", string("테스트 데이터", TEXT_MAX)),
                (args, memberId) -> {
                    Long caseId = args.requireLong("caseId");
                    JsonNode steps = TestingToolInputs.steps(args, "steps");
                    if (steps != null && steps.isEmpty()) {
                        throw new McpToolException("steps 를 보낼 때는 스텝이 하나 이상 있어야 합니다.");
                    }
                    TestingDto.CaseUpdateRequest req = new TestingDto.CaseUpdateRequest(
                            args.optLong("suiteId"),
                            args.optString("title", TITLE_MAX),
                            args.optString("precondition", TEXT_MAX),
                            steps,
                            args.optOneOf("priority", PRIORITIES),
                            clearable(args, "code", CODE_MAX),
                            clearable(args, "categoryMid", FIELD_MAX),
                            clearable(args, "categorySub", FIELD_MAX),
                            clearable(args, "screenId", FIELD_MAX),
                            clearable(args, "requirementId", FIELD_MAX),
                            clearable(args, "testData", TEXT_MAX));
                    if (req.suiteId() == null && req.title() == null && req.precondition() == null
                            && req.steps() == null && req.priority() == null && req.code() == null
                            && req.categoryMid() == null && req.categorySub() == null && req.screenId() == null
                            && req.requirementId() == null && req.testData() == null) {
                        throw new McpToolException("바꿀 항목이 없습니다. title, precondition, steps, priority, suiteId, "
                                + "code, categoryMid, categorySub, screenId, requirementId, testData 중 하나 이상을 보내세요.");
                    }
                    return testing.updateCase(caseId, req, memberId);
                });
    }

    @Bean
    McpTool listTestCaseRunsTool() {
        return new FunctionalTool("list_test_case_runs", SCOPE_READ,
                "테스트 케이스 하나가 어떤 테스트 런에서 어떤 결과였는지 최신 런부터 돌려준다. 런마다 플랫폼별 결과·테스터(멤버 id)·"
                        + "수행 시각·메모·연결 QA 가 있고, snapshotChanged 가 true 면 그 런은 지금과 다른(수정 전) 케이스 내용으로 수행했다.",
                object(List.of("caseId"), "caseId", integer("테스트 케이스 id")),
                (args, memberId) -> testing.listCaseRuns(args.requireLong("caseId")));
    }

    @Bean
    McpTool listTestCaseLastResultsTool() {
        return new FunctionalTool("list_test_case_last_results", SCOPE_READ,
                "프로젝트 케이스별 가장 최근 런의 플랫폼별 결과와 마지막 수행 시각 (목록 화면의 「최근 결과」「최근 테스트」). "
                        + "changedSinceRun 이 true 면 그 런 이후 케이스 내용이 바뀌었다. 한 케이스의 전체 이력은 list_test_case_runs.",
                object(List.of("projectId"), "projectId", integer("프로젝트 id")),
                (args, memberId) -> testing.listCaseLastResults(args.requireLong("projectId")));
    }

    @Bean
    McpTool deleteTestCaseTool() {
        return new FunctionalTool("delete_test_case", SCOPE_WRITE,
                "테스트 케이스 하나를 지운다. 되돌릴 수 없다. 이미 만든 테스트 런의 실행 항목은 당시 내용 그대로 남는다. "
                        + "사용자가 지우라고 한 케이스에만 쓴다. caseId 는 list_test_cases 로 찾는다.",
                object(List.of("caseId"), "caseId", integer("테스트 케이스 id")),
                (args, memberId) -> {
                    Long caseId = args.requireLong("caseId");
                    testing.deleteCase(caseId);
                    return Map.of("deleted", true, "caseId", caseId);
                });
    }

    /** 보내지 않았으면 null(유지), 빈 문자열이면 ""(지움), 그 밖엔 다듬은 값 */
    private static String clearable(McpToolArgs args, String key, int maxLen) {
        String value = args.optString(key, maxLen);
        return value == null && args.has(key) ? "" : value;
    }

    /** 스위트 중요도 — 빈 문자열은 지움, 그 외는 P0/P1/P2 만 */
    private static String clearablePriority(McpToolArgs args) {
        String value = clearable(args, "priority", CODE_MAX);
        return value == null || value.isEmpty() ? value : args.optOneOf("priority", PRIORITIES);
    }

    /* ─────────────── 플로우 ─────────────── */

    // 테스트 플로우는 화면에서 비활성화 — MCP 에도 등록하지 않는다. 다시 켜려면 @Bean 을 되돌린다.
    McpTool listTestFlowsTool() {
        return new FunctionalTool("list_test_flows", SCOPE_READ,
                "프로젝트의 테스트 플로우(화면 흐름도) 목록. 그래프 내용은 get_test_flow 로 본다.",
                object(List.of("projectId"), "projectId", integer("프로젝트 id")),
                (args, memberId) -> testing.listFlows(args.requireLong("projectId")));
    }

    // 테스트 플로우는 화면에서 비활성화 — MCP 에도 등록하지 않는다. 다시 켜려면 @Bean 을 되돌린다.
    McpTool getTestFlowTool() {
        return new FunctionalTool("get_test_flow", SCOPE_READ,
                "테스트 플로우 하나의 그래프(노드·연결선)를 가져온다. flowId 는 list_test_flows 로 찾는다.",
                object(List.of("flowId"), "flowId", integer("플로우 id")),
                (args, memberId) -> testing.getFlow(args.requireLong("flowId")));
    }

    // 테스트 플로우는 화면에서 비활성화 — MCP 에도 등록하지 않는다. 다시 켜려면 @Bean 을 되돌린다.
    McpTool createTestFlowTool() {
        return new FunctionalTool("create_test_flow", SCOPE_WRITE,
                "테스트 플로우를 만든다. graph 를 함께 보내면 흐름도까지 채우고, 빼면 빈 플로우가 된다. "
                        + "노드 종류: start(시작), end(종료), screen(화면), action(동작), decision(분기). "
                        + "분기에서 나가는 연결선에는 label(예/아니오 등)을 붙인다.",
                object(List.of("projectId", "name"),
                        "projectId", integer("프로젝트 id"),
                        "name", string("플로우 이름", NAME_MAX),
                        "updateId", integer("연결할 업데이트 id (선택)"),
                        "graph", TestingToolInputs.graphSchema()),
                (args, memberId) -> {
                    Long projectId = args.requireLong("projectId");
                    String name = args.requireString("name", NAME_MAX);
                    Long updateId = args.optLong("updateId");
                    JsonNode graph = TestingToolInputs.graph(args, "graph", null); // 저장 전에 형식부터 확인
                    TestingDto.FlowResponse created = testing.createFlow(projectId, new TestingDto.FlowCreateRequest(name, updateId));
                    if (graph == null) {
                        return created;
                    }
                    return testing.updateFlow(created.id(), new TestingDto.FlowUpdateRequest(null, null, graph));
                });
    }

    // 테스트 플로우는 화면에서 비활성화 — MCP 에도 등록하지 않는다. 다시 켜려면 @Bean 을 되돌린다.
    McpTool updateTestFlowTool() {
        return new FunctionalTool("update_test_flow", SCOPE_WRITE,
                "테스트 플로우의 이름·연결된 업데이트·그래프를 고친다. graph 를 보내면 그래프 전체가 그 내용으로 바뀌므로, "
                        + "일부만 고칠 때도 get_test_flow 로 받은 전체에 수정한 부분을 반영해 보낸다. 노드 id 를 그대로 두면 화면에서 붙인 이미지가 유지된다. "
                        + "그래프가 바뀌면 이 플로우에서 만든 케이스에 '원본 변경' 표시가 붙는다.",
                object(List.of("flowId"),
                        "flowId", integer("플로우 id"),
                        "name", string("플로우 이름", NAME_MAX),
                        "updateId", integer("연결할 업데이트 id. 0 이면 연결 해제"),
                        "graph", TestingToolInputs.graphSchema()),
                (args, memberId) -> {
                    Long flowId = args.requireLong("flowId");
                    String name = args.optString("name", NAME_MAX);
                    Long updateId = args.optLong("updateId");
                    JsonNode graph = null;
                    if (args.has("graph")) {
                        graph = TestingToolInputs.graph(args, "graph", testing.getFlow(flowId).graph());
                    }
                    if (name == null && updateId == null && graph == null) {
                        throw new McpToolException("바꿀 항목이 없습니다. name, updateId, graph 중 하나 이상을 보내세요.");
                    }
                    return testing.updateFlow(flowId, new TestingDto.FlowUpdateRequest(name, updateId, graph));
                });
    }

    /* ─────────────── 런 ─────────────── */

    @Bean
    McpTool listTestRunsTool() {
        return new FunctionalTool("list_test_runs", SCOPE_READ,
                "테스트 런(실행 회차) 목록과 결과 집계(통과·실패·보류 수). updateId 나 projectId 중 하나를 준다.",
                object(List.of(),
                        "updateId", integer("업데이트 id"),
                        "projectId", integer("프로젝트 id (updateId 가 없을 때)")),
                (args, memberId) -> {
                    Long updateId = args.optLong("updateId");
                    Long projectId = args.optLong("projectId");
                    if (updateId != null) {
                        return testing.listRunsByUpdate(updateId);
                    }
                    if (projectId != null) {
                        return testing.listRunsByProject(projectId);
                    }
                    throw new McpToolException("updateId 또는 projectId 중 하나는 필수입니다.");
                });
    }

    @Bean
    McpTool getTestRunTool() {
        return new FunctionalTool("get_test_run", SCOPE_READ,
                "테스트 런 하나의 집계, 시나리오(suites — 중요도·사전조건·예상결과·담당자·상태. 흐름이 갈리는 런은 같은 시나리오가 케이스마다 하나씩 있고 branchLabel 이 케이스 이름)와 실행 항목(케이스별 결과·메모·연결된 QA)을 가져온다. "
                        + "결과를 기록할 때 필요한 runCaseId 는 여기 cases 의 id 다. cases 의 result 는 담당자(정) 결과 mainResult 와 담당자(부) 결과 sub 를 합친 값이고, result 로 그 값이 같은 것만 볼 수 있다.",
                object(List.of("runId"),
                        "runId", integer("테스트 런 id"),
                        "result", oneOf("이 결과인 항목만", RESULTS)),
                (args, memberId) -> {
                    TestingDto.RunDetailResponse detail = testing.getRunDetail(args.requireLong("runId"));
                    String result = args.optOneOf("result", RESULTS);
                    if (result == null) {
                        return detail;
                    }
                    return new TestingDto.RunDetailResponse(detail.run(), detail.suites(),
                            detail.cases().stream().filter(c -> result.equals(c.result())).toList(), detail.flow());
                });
    }

    @Bean
    McpTool createTestRunTool() {
        return new FunctionalTool("create_test_run", SCOPE_WRITE,
                "업데이트에 테스트 런을 만든다. 고른 케이스와 그 스위트(시나리오 중요도·사전조건·예상결과)의 현재 내용이 런에 복사된다. "
                        + "런 안 순서는 caseIds 순서이니 list_test_cases 순서대로 넘긴다. "
                        + "platforms 를 여러 개 주면 케이스마다 플랫폼별 실행 항목이 생긴다. caseIds 는 list_test_cases 로 찾는다. 흐름이 갈리는 런은 웹에서만 만들 수 있다. "
                        + "QA 재확인 런: search_qa 로 원하는 상태(보통 fix_done)의 QA 를 찾아 testCaseId 가 있는 것만 중복 없이 caseIds 로 넘긴다(testCaseId 가 없는 QA 는 런에 넣을 수 없다).",
                object(List.of("updateId", "name", "caseIds"),
                        "updateId", integer("업데이트 id"),
                        "name", string("런 이름", NAME_MAX),
                        "caseIds", array("실행할 테스트 케이스 id 목록(최대 " + MAX_RUN_CASES + "개)", Map.of("type", "integer")),
                        "platforms", array("실행 플랫폼. 비우면 구분 없이 1회", Map.of("type", "string", "enum", PLATFORMS))),
                (args, memberId) -> {
                    Long updateId = args.requireLong("updateId");
                    String name = args.requireString("name", NAME_MAX);
                    List<Long> caseIds = args.optLongList("caseIds", MAX_RUN_CASES);
                    if (caseIds.isEmpty()) {
                        throw new McpToolException("caseIds 은(는) 필수이고 케이스가 하나 이상 있어야 합니다.");
                    }
                    List<String> platforms = args.optStringList("platforms", PLATFORMS);
                    return testing.createRun(updateId, new TestingDto.RunCreateRequest(name, caseIds, platforms), memberId);
                });
    }

    @Bean
    McpTool duplicateTestRunTool() {
        return new FunctionalTool("duplicate_test_run", SCOPE_WRITE,
                "테스트 런을 같은 업데이트에 복제한다. 실행 항목과 회차별 시나리오 정보·담당자가 복사되고, 결과·메모·테스터·연결 QA 도 "
                        + "유지된다. keepResults 를 false 로 주면 모든 실행 항목이 미수행으로 시작한다. "
                        + "복제본은 진행 중(열림) 상태로 시작한다. name 을 비우면 「원본 이름 (복제)」.",
                object(List.of("runId"),
                        "runId", integer("복제할 테스트 런 id"),
                        "name", string("복제본 이름", NAME_MAX),
                        "keepResults", bool("현재 점검 상태(결과·메모·테스터·연결 QA) 유지 (기본 true)")),
                (args, memberId) -> testing.duplicateRun(args.requireLong("runId"), args.optString("name", NAME_MAX),
                        args.optBool("keepResults", true)));
    }

    @Bean
    McpTool deleteTestRunTool() {
        return new FunctionalTool("delete_test_run", SCOPE_WRITE,
                "테스트 런 하나를 지운다. 되돌릴 수 없다. 런의 실행 항목·결과·회차별 시나리오 정보가 모두 함께 지워진다"
                        + "(테스트 케이스와 연결된 QA 는 남는다). 사용자가 지우라고 한 런에만 쓴다. runId 는 list_test_runs 로 찾는다.",
                object(List.of("runId"), "runId", integer("테스트 런 id")),
                (args, memberId) -> {
                    Long runId = args.requireLong("runId");
                    testing.deleteRun(runId);
                    return Map.of("deleted", true, "runId", runId);
                });
    }

    @Bean
    McpTool recordTestResultTool() {
        return new FunctionalTool("record_test_result", SCOPE_WRITE,
                "테스트 런의 실행 항목 하나에 결과를 기록한다. 보낸 항목만 바뀐다. runCaseId 는 get_test_run 의 cases[].id 다. "
                        + "담당자(정)와 담당자(부)가 결과·메모를 따로 남기고, 한쪽이라도 FAIL 이면 항목 결과가 FAIL 이 된다. "
                        + "실패한 항목은 create_qa 로 QA 를 등록한 뒤(testCaseId 에 항목의 caseId) qaItemId 로 연결할 수 있다. 종료된 런은 다시 열어야 기록할 수 있다. "
                        + "기록 뒤에는 search_qa(testCaseId=항목의 caseId)로 같은 테스트 케이스에서 나온 QA 를 보고 상태 변경을 사용자에게 제안한다 — "
                        + "PASS 면 fix_done·needs_recheck → confirmed, FAIL 이면 fix_done·confirmed → needs_fix. 사용자가 동의할 때만 update_qa 로 바꾼다.",
                object(List.of("runCaseId"),
                        "runCaseId", integer("실행 항목 id"),
                        "result", oneOf("결과. PENDING 은 미실행으로 되돌림", RESULTS),
                        "note", string("메모", NOTE_MAX),
                        "qaItemId", integer("연결할 QA id. 0 이면 연결 해제"),
                        "role", oneOf("결과·메모를 남길 칸. MAIN 은 담당자(정), SUB 는 담당자(부). 생략하면 내가 그 OS의 정이 아닌 부담당자일 때만 SUB", RESULT_ROLES)),
                (args, memberId) -> {
                    Long runCaseId = args.requireLong("runCaseId");
                    String result = args.optOneOf("result", RESULTS);
                    String note = args.optString("note", NOTE_MAX);
                    Long qaItemId = args.optLong("qaItemId");
                    if (result == null && note == null && qaItemId == null) {
                        throw new McpToolException("기록할 항목이 없습니다. result, note, qaItemId 중 하나 이상을 보내세요.");
                    }
                    return testing.updateRunCase(runCaseId, new TestingDto.RunCaseUpdateRequest(result, note, qaItemId,
                            args.optOneOf("role", RESULT_ROLES)), memberId);
                });
    }

    @Bean
    McpTool updateTestRunSuiteTool() {
        return new FunctionalTool("update_test_run_suite", SCOPE_WRITE,
                "테스트 런의 회차별 시나리오 정보(담당자·확인자·상태·결과·날짜·비고)를 고친다. 보낸 항목만 바뀐다. "
                        + "runSuiteId 는 get_test_run 의 suites[].id, 멤버 id 는 list_members 로 찾는다. "
                        + "멤버 id 에 0 을 보내면 지정을 풀고, note·날짜에 빈 문자열(\"\")을 보내면 지운다. 종료된 런은 다시 열어야 고칠 수 있다.",
                object(List.of("runSuiteId"),
                        "runSuiteId", integer("런 시나리오 id"),
                        "ownerMainId", integer("담당자(정) 멤버 id. platform 을 생략하면 모든 OS에 지정"),
                        "platform", oneOf("담당자(정)를 지정할 OS. COMMON 은 OS 구분 없는 항목", OWNER_PLATFORMS),
                        "ownerSubId", integer("담당자(부) 멤버 id"),
                        "reviewerId", integer("확인자 멤버 id"),
                        "status", oneOf("상태", RUN_SUITE_STATUSES),
                        "result", oneOf("시나리오 결과 — 연결 TC가 모두 끝난 뒤 확인자가 정한다", RUN_SUITE_RESULTS),
                        "note", string("비고(결함별 요약)", NOTE_MAX),
                        "startedAt", string("테스트 수행일 YYYY-MM-DD", 10),
                        "completedAt", string("테스트 완료일 YYYY-MM-DD", 10),
                        "reviewedAt", string("확인일 YYYY-MM-DD", 10)),
                (args, memberId) -> {
                    Long id = args.requireLong("runSuiteId");
                    List<String> keys = List.of("ownerMainId", "ownerSubId", "reviewerId", "status", "result", "note",
                            "startedAt", "completedAt", "reviewedAt");
                    if (keys.stream().noneMatch(args::has)) {
                        throw new McpToolException("바꿀 항목이 없습니다. " + String.join(", ", keys) + " 중 하나 이상을 보내세요.");
                    }
                    if (args.has("platform") && !args.has("ownerMainId")) {
                        throw new McpToolException("platform 은 ownerMainId 와 함께 보내세요.");
                    }
                    TestingDto.RunSuiteResponse cur = testing.getRunSuite(id);
                    String status = args.optOneOf("status", RUN_SUITE_STATUSES);
                    String result = args.optOneOf("result", RUN_SUITE_RESULTS);
                    String note = clearable(args, "note", NOTE_MAX);
                    return testing.updateRunSuite(id, new TestingDto.RunSuiteUpdateRequest(
                            null, // 담당자(정)는 아래 owners 로 보낸다
                            member(args, "ownerSubId", cur.ownerSubId()),
                            member(args, "reviewerId", cur.reviewerId()),
                            status != null ? status : cur.status(),
                            result != null ? result : cur.result(),
                            note == null ? cur.note() : note.isEmpty() ? null : note,
                            date(args, "startedAt", cur.startedAt()),
                            date(args, "completedAt", cur.completedAt()),
                            date(args, "reviewedAt", cur.reviewedAt()),
                            owners(args, cur.owners())), memberId);
                });
    }

    /** 보내지 않았으면 지금 값, 0 이면 지정 해제 */
    private static Long member(McpToolArgs args, String key, Long current) {
        if (!args.has(key)) return current;
        Long id = args.optLong(key);
        return id == null || id == 0 ? null : id;
    }

    /** 바뀐 담당자(정)를 반영한 OS별 목록. ownerMainId 를 보내지 않았으면 null(그대로). */
    private static List<TestingDto.SuiteOwner> owners(McpToolArgs args, List<TestingDto.SuiteOwner> current) {
        if (!args.has("ownerMainId")) return null;
        Long owner = member(args, "ownerMainId", null);
        String key = args.optOneOf("platform", OWNER_PLATFORMS);
        if (key == null) {
            return current.stream().map(o -> new TestingDto.SuiteOwner(o.platform(), owner)).toList();
        }
        String platform = "COMMON".equals(key) ? null : key;
        if (current.stream().noneMatch(o -> Objects.equals(o.platform(), platform))) {
            throw new McpToolException("이 시나리오에는 " + key + " 실행 항목이 없습니다.");
        }
        return current.stream()
                .map(o -> Objects.equals(o.platform(), platform) ? new TestingDto.SuiteOwner(platform, owner) : o).toList();
    }

    /** 보내지 않았으면 지금 값, 빈 문자열이면 지움, 그 밖엔 YYYY-MM-DD */
    private static LocalDate date(McpToolArgs args, String key, LocalDate current) {
        if (!args.has(key)) return current;
        String value = args.optString(key, 10);
        if (value == null) return null;
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new McpToolException(key + " 은(는) YYYY-MM-DD 형식이어야 합니다.");
        }
    }

    @Bean
    McpTool closeTestRunTool() {
        return new FunctionalTool("close_test_run", SCOPE_WRITE,
                "테스트 런을 종료하거나(closed=true, 기본) 다시 연다(closed=false).",
                object(List.of("runId"),
                        "runId", integer("테스트 런 id"),
                        "closed", bool("true 면 종료, false 면 다시 열기 (기본 true)")),
                (args, memberId) -> testing.updateRun(args.requireLong("runId"),
                        new TestingDto.RunUpdateRequest(args.optBool("closed", true))));
    }
}
