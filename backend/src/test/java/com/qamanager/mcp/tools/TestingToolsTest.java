package com.qamanager.mcp.tools;

import com.qamanager.projectupdate.ProjectUpdateService;
import com.qamanager.projectupdate.UpdateDto;
import com.qamanager.projectupdate.UpdateStatus;
import com.qamanager.testing.TestingDto;
import com.qamanager.testing.TestingService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TestingToolsTest {

    private static final Long ME = 7L;
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final TestingService testing = mock(TestingService.class);
    private final ProjectUpdateService updates = mock(ProjectUpdateService.class);
    private final TestingToolsConfig config = new TestingToolsConfig(testing, updates);

    private static McpToolArgs args(Object... kv) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return new McpToolArgs(map);
    }

    private static Map<String, Object> step(String action, String expected) {
        Map<String, Object> m = new HashMap<>();
        m.put("action", action);
        if (expected != null) m.put("expected", expected);
        return m;
    }

    private static Map<String, Object> node(String id, String type, String label) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("type", type);
        if (label != null) m.put("label", label);
        return m;
    }

    private static Map<String, Object> graph(List<Map<String, Object>> nodes, List<Map<String, Object>> edges) {
        return Map.of("nodes", nodes, "edges", edges);
    }

    private static TestingDto.CaseResponse caseRow(long id, Long suiteId, String title) {
        return new TestingDto.CaseResponse(id, 1L, suiteId, title, null, MAPPER.createArrayNode(),
                "P1", "MANUAL", null, false, null, null, null, null, null, null, null, null, null, null);
    }

    /* ─────────────── 업데이트 ─────────────── */

    @Test
    void create_update_는_상태를_비우면_진행중으로_만든다() {
        config.createUpdateTool().call(args("projectId", 3, "version", " 1.2.0 ", "title", "결제 개편"), ME);

        ArgumentCaptor<UpdateDto.CreateRequest> captor = ArgumentCaptor.forClass(UpdateDto.CreateRequest.class);
        verify(updates).create(eq(3L), captor.capture());
        assertThat(captor.getValue().version()).isEqualTo("1.2.0");
        assertThat(captor.getValue().status()).isEqualTo(UpdateStatus.IN_PROGRESS);
    }

    @Test
    void create_update_는_모르는_상태를_거부한다() {
        assertThatThrownBy(() -> config.createUpdateTool()
                .call(args("projectId", 3, "version", "1", "title", "t", "status", "done"), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("in_progress");
        verifyNoInteractions(updates);
    }

    /* ─────────────── 케이스 ─────────────── */

    @Test
    void list_test_cases_는_스위트와_제목으로_거르고_쪽을_나눈다() {
        when(testing.listCases(1L)).thenReturn(List.of(
                caseRow(1, 10L, "로그인 성공"), caseRow(2, null, "로그인 실패"), caseRow(3, 10L, "결제"), caseRow(4, 10L, "LOGIN 로그인")));

        @SuppressWarnings("unchecked")
        Map<String, Object> bySuite = (Map<String, Object>) config.listTestCasesTool()
                .call(args("projectId", 1, "suiteId", 10, "text", "로그인", "limit", 1, "offset", 1), ME);
        assertThat(bySuite.get("total")).isEqualTo(2);
        assertThat((List<?>) bySuite.get("items")).extracting("id").containsExactly(4L);

        @SuppressWarnings("unchecked")
        Map<String, Object> unassigned = (Map<String, Object>) config.listTestCasesTool()
                .call(args("projectId", 1, "suiteId", 0), ME);
        assertThat((List<?>) unassigned.get("items")).extracting("id").containsExactly(2L);
    }

    @Test
    void create_test_cases_는_스텝을_화면_형식으로_고정해_일괄_등록한다() {
        Map<String, Object> withExtra = step("버튼 클릭", null);
        withExtra.put("image", "https://evil.example/x.png");
        config.createTestCasesTool().call(args("projectId", 1, "suiteId", 10, "cases", List.of(
                Map.of("title", "로그인", "steps", List.of(step("아이디 입력", "입력됨"), withExtra), "priority", "P0"),
                Map.of("title", "로그아웃", "steps", List.of(step("메뉴 클릭", "로그아웃됨")), "suiteId", 11))), ME);

        ArgumentCaptor<TestingDto.CaseBulkCreateRequest> captor = ArgumentCaptor.forClass(TestingDto.CaseBulkCreateRequest.class);
        verify(testing).bulkCreateCases(eq(1L), captor.capture());
        TestingDto.CaseBulkCreateRequest req = captor.getValue();
        assertThat(req.suiteId()).isEqualTo(10L);
        assertThat(req.flowId()).isNull();
        assertThat(req.cases()).hasSize(2);
        assertThat(req.cases().get(0).priority()).isEqualTo("P0");
        assertThat(req.cases().get(1).suiteId()).isEqualTo(11L);
        JsonNode steps = req.cases().get(0).steps();
        assertThat(steps.toString())
                .isEqualTo("[{\"action\":\"아이디 입력\",\"expected\":\"입력됨\"},{\"action\":\"버튼 클릭\",\"expected\":\"\"}]");
    }

    @Test
    void create_test_suite_와_create_test_cases_는_통합테스트_양식_필드를_넘긴다() {
        config.createTestSuiteTool().call(args("projectId", 1, "name", "플로팅 진입", "code", "스캔-진입-001",
                "category", "진입·공통", "priority", "P0", "precondition", "로그인 상태", "expectedResult", "펼쳐진다",
                "platforms", List.of("IOS", "ANDROID")), ME);
        ArgumentCaptor<TestingDto.SuiteCreateRequest> suite = ArgumentCaptor.forClass(TestingDto.SuiteCreateRequest.class);
        verify(testing).createSuite(eq(1L), suite.capture());
        assertThat(suite.getValue().code()).isEqualTo("스캔-진입-001");
        assertThat(suite.getValue().category()).isEqualTo("진입·공통");
        assertThat(suite.getValue().platforms()).containsExactly("IOS", "ANDROID");
        assertThat(List.of(suite.getValue().priority(), suite.getValue().precondition())).containsExactly("P0", "로그인 상태");
        assertThatThrownBy(() -> config.createTestSuiteTool().call(args("projectId", 1, "name", "x", "priority", "CRITICAL"), ME))
                .isInstanceOf(McpToolException.class);

        config.createTestCasesTool().call(args("projectId", 1, "suiteId", 10, "cases", List.of(
                Map.of("title", "버튼 노출", "priority", "P0", "code", "TC-001", "categoryMid", "앱 홈",
                        "categorySub", "플로팅 버튼", "screenId", "AI_01_011", "testData", "개 1마리 계정",
                        "steps", List.of(Map.of("action", "앱 실행", "expected", "버튼이 보인다"))))), ME);
        ArgumentCaptor<TestingDto.CaseBulkCreateRequest> bulk = ArgumentCaptor.forClass(TestingDto.CaseBulkCreateRequest.class);
        verify(testing).bulkCreateCases(eq(1L), bulk.capture());
        TestingDto.CaseCreateRequest c = bulk.getValue().cases().get(0);
        assertThat(List.of(c.code(), c.categoryMid(), c.categorySub(), c.screenId(), c.testData()))
                .containsExactly("TC-001", "앱 홈", "플로팅 버튼", "AI_01_011", "개 1마리 계정");
        assertThat(c.requirementId()).isNull();
    }

    @Test
    void update_test_suite_는_보낸_항목만_넘기고_빈_문자열은_지움으로_보낸다() {
        config.updateTestSuiteTool().call(args("suiteId", 3, "code", "스캔-진입-009", "category", ""), ME);
        ArgumentCaptor<TestingDto.SuiteUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.SuiteUpdateRequest.class);
        verify(testing).updateSuite(eq(3L), captor.capture());
        assertThat(captor.getValue().code()).isEqualTo("스캔-진입-009");
        assertThat(captor.getValue().category()).isEmpty();
        assertThat(captor.getValue().name()).isNull();
        assertThat(captor.getValue().platforms()).isNull(); // 안 보냈으면 유지

        assertThatThrownBy(() -> config.updateTestSuiteTool().call(args("suiteId", 3), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("바꿀 항목이 없습니다");

        config.updateTestSuiteTool().call(args("suiteId", 4, "priority", "", "precondition", "로그인 상태"), ME);
        verify(testing).updateSuite(eq(4L), captor.capture());
        assertThat(captor.getValue().priority()).isEmpty(); // 빈 문자열 = 지움
        assertThat(captor.getValue().precondition()).isEqualTo("로그인 상태");
    }

    @Test
    void reorder_suite_cases_는_케이스_id_순서를_그대로_넘긴다() {
        config.reorderSuiteCasesTool().call(args("suiteId", 3, "caseIds", List.of(12, 10, 11)), ME);
        verify(testing).reorderSuiteCases(3L, List.of(12L, 10L, 11L));
        assertThatThrownBy(() -> config.reorderSuiteCasesTool().call(args("suiteId", 3, "caseIds", List.of()), ME))
                .isInstanceOf(McpToolException.class);
    }

    @Test
    void delete_도구는_서비스_삭제를_부른다() {
        assertThat(config.deleteTestSuiteTool().call(args("suiteId", 3), ME)).isEqualTo(Map.of("deleted", true, "suiteId", 3L));
        verify(testing).deleteSuite(3L);
        config.deleteTestCaseTool().call(args("caseId", 9), ME);
        verify(testing).deleteCase(9L);
        assertThat(config.deleteTestRunTool().call(args("runId", 5), ME)).isEqualTo(Map.of("deleted", true, "runId", 5L));
        verify(testing).deleteRun(5L);
    }

    @Test
    void update_test_run_suite_는_안_보낸_항목을_지금_값으로_채운다() {
        when(testing.getRunSuite(4L)).thenReturn(new TestingDto.RunSuiteResponse(4L, 1L, 3L, 0, "스캔-진입-001", "진입", null, null, null, null,
                11L, 12L, 13L, "IN_PROGRESS", "PENDING", "메모", java.time.LocalDate.of(2027, 1, 2), null, null,
                List.of(new TestingDto.SuiteOwner("ANDROID", 11L), new TestingDto.SuiteOwner("IOS", 11L)), null, "", null));

        config.updateTestRunSuiteTool().call(args("runSuiteId", 4, "status", "DONE", "ownerSubId", 0,
                "note", "", "completedAt", "2027-01-05"), ME);

        ArgumentCaptor<TestingDto.RunSuiteUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.RunSuiteUpdateRequest.class);
        verify(testing).updateRunSuite(eq(4L), captor.capture(), eq(ME));
        TestingDto.RunSuiteUpdateRequest r = captor.getValue();
        assertThat(r.ownerMainId()).isNull(); // 담당자(정)는 보내지 않으면 그대로
        assertThat(r.owners()).isNull();
        assertThat(r.ownerSubId()).isNull();
        assertThat(r.reviewerId()).isEqualTo(13L);
        assertThat(r.status()).isEqualTo("DONE");
        assertThat(r.result()).isEqualTo("PENDING");
        assertThat(r.note()).isNull();
        assertThat(r.startedAt()).isEqualTo(java.time.LocalDate.of(2027, 1, 2));
        assertThat(r.completedAt()).isEqualTo(java.time.LocalDate.of(2027, 1, 5));

        assertThatThrownBy(() -> config.updateTestRunSuiteTool().call(args("runSuiteId", 4, "startedAt", "1월 2일"), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("YYYY-MM-DD");
    }

    @Test
    void update_test_run_suite_의_담당자는_OS_하나나_전체에_지정한다() {
        when(testing.getRunSuite(4L)).thenReturn(new TestingDto.RunSuiteResponse(4L, 1L, 3L, 0, null, "진입", null, null, null, null,
                null, null, null, "IN_PROGRESS", "PENDING", null, null, null, null,
                List.of(new TestingDto.SuiteOwner("ANDROID", 11L), new TestingDto.SuiteOwner("IOS", null)), null, "", null));

        config.updateTestRunSuiteTool().call(args("runSuiteId", 4, "ownerMainId", 12, "platform", "IOS"), ME);
        config.updateTestRunSuiteTool().call(args("runSuiteId", 4, "ownerMainId", 0), ME);

        ArgumentCaptor<TestingDto.RunSuiteUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.RunSuiteUpdateRequest.class);
        verify(testing, org.mockito.Mockito.times(2)).updateRunSuite(eq(4L), captor.capture(), eq(ME));
        assertThat(captor.getAllValues().get(0).owners()).containsExactly(
                new TestingDto.SuiteOwner("ANDROID", 11L), new TestingDto.SuiteOwner("IOS", 12L));
        assertThat(captor.getAllValues().get(1).owners()).containsExactly(
                new TestingDto.SuiteOwner("ANDROID", null), new TestingDto.SuiteOwner("IOS", null));

        assertThatThrownBy(() -> config.updateTestRunSuiteTool().call(args("runSuiteId", 4, "ownerMainId", 12, "platform", "PC"), ME))
                .isInstanceOf(McpToolException.class);
        assertThatThrownBy(() -> config.updateTestRunSuiteTool().call(args("runSuiteId", 4, "platform", "IOS"), ME))
                .isInstanceOf(McpToolException.class);
    }

    @Test
    void create_test_cases_는_하나라도_틀리면_어느_케이스인지_알리고_등록하지_않는다() {
        assertThatThrownBy(() -> config.createTestCasesTool().call(args("projectId", 1, "cases", List.of(
                Map.of("title", "정상", "steps", List.of(step("a", "b"))),
                Map.of("title", "스텝 없음", "steps", List.of()))), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("cases[1]").hasMessageContaining("steps");

        assertThatThrownBy(() -> config.createTestCasesTool().call(args("projectId", 1, "cases", List.of(
                Map.of("title", "동작 없음", "steps", List.of(Map.of("expected", "x"))))), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("steps[0].action");

        assertThatThrownBy(() -> config.createTestCasesTool().call(args("projectId", 1, "cases", List.of()), ME))
                .isInstanceOf(McpToolException.class);
        assertThatThrownBy(() -> config.createTestCasesTool().call(args("projectId", 1, "cases", "문자열"), ME))
                .isInstanceOf(McpToolException.class);
        verifyNoInteractions(testing);
    }

    @Test
    void update_test_case_는_보낸_항목만_넘기고_빈_요청은_거부한다() {
        config.updateTestCaseTool().call(args("caseId", 5, "title", "새 제목", "suiteId", 0), ME);

        ArgumentCaptor<TestingDto.CaseUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.CaseUpdateRequest.class);
        verify(testing).updateCase(eq(5L), captor.capture(), eq(ME));
        assertThat(captor.getValue().title()).isEqualTo("새 제목");
        assertThat(captor.getValue().suiteId()).isZero();
        assertThat(captor.getValue().steps()).isNull();
        assertThat(captor.getValue().priority()).isNull();

        assertThatThrownBy(() -> config.updateTestCaseTool().call(args("caseId", 5), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("바꿀 항목");
        assertThatThrownBy(() -> config.updateTestCaseTool().call(args("caseId", 5, "steps", List.of()), ME))
                .isInstanceOf(McpToolException.class);
    }

    /* ─────────────── 플로우 ─────────────── */

    @Test
    void create_test_flow_는_좌표가_없으면_왼쪽에서_오른쪽으로_배치한다() {
        when(testing.createFlow(eq(1L), any())).thenReturn(
                new TestingDto.FlowResponse(9L, 1L, null, "로그인", MAPPER.createObjectNode(), null));

        config.createTestFlowTool().call(args("projectId", 1, "name", "로그인", "graph", graph(
                List.of(node("s", "start", null), node("login", "screen", "로그인 화면"),
                        node("ok", "decision", "성공?"), node("e", "end", null), node("err", "screen", "오류 안내")),
                List.of(Map.of("source", "s", "target", "login"), Map.of("source", "login", "target", "ok"),
                        Map.of("source", "ok", "target", "e", "label", "예"),
                        Map.of("source", "ok", "target", "err", "label", "아니오"),
                        Map.of("source", "err", "target", "login")))), ME);

        ArgumentCaptor<TestingDto.FlowUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.FlowUpdateRequest.class);
        verify(testing).updateFlow(eq(9L), captor.capture());
        JsonNode g = captor.getValue().graph();
        assertThat(g.path("nodes")).hasSize(5);
        assertThat(g.path("nodes").get(0).path("label").asString()).isEqualTo("시작");
        assertThat(g.path("nodes").get(0).path("position").path("x").asInt()).isEqualTo(80);
        assertThat(g.path("nodes").get(1).path("position").path("x").asInt()).isEqualTo(300);
        assertThat(g.path("nodes").get(2).path("position").path("x").asInt()).isEqualTo(520);
        // 같은 열(분기 뒤)의 두 노드는 세로로 나뉜다
        assertThat(g.path("nodes").get(3).path("position").path("x").asInt()).isEqualTo(740);
        assertThat(g.path("nodes").get(4).path("position").path("x").asInt()).isEqualTo(740);
        assertThat(g.path("nodes").get(3).path("position").path("y").asInt())
                .isNotEqualTo(g.path("nodes").get(4).path("position").path("y").asInt());
        assertThat(g.path("edges")).hasSize(5);
        assertThat(g.path("edges").get(2).path("label").asString()).isEqualTo("예");
        assertThat(g.path("edges").get(0).path("id").asString()).isEqualTo("e1");
    }

    @Test
    void create_test_flow_는_그래프가_틀리면_플로우를_만들지_않는다() {
        assertThatThrownBy(() -> config.createTestFlowTool().call(args("projectId", 1, "name", "f", "graph", graph(
                List.of(node("s", "start", null), node("a", "screen", "A")), List.of())), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("end");
        assertThatThrownBy(() -> config.createTestFlowTool().call(args("projectId", 1, "name", "f", "graph", graph(
                List.of(node("s", "start", null), node("e", "end", null)),
                List.of(Map.of("source", "s", "target", "없는노드")))), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("edges[0]");
        assertThatThrownBy(() -> config.createTestFlowTool().call(args("projectId", 1, "name", "f", "graph", graph(
                List.of(node("s", "start", null), node("s", "end", null)), List.of())), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("두 번");
        assertThatThrownBy(() -> config.createTestFlowTool().call(args("projectId", 1, "name", "f", "graph", graph(
                List.of(node("s", "start", null), node("e", "end", null), node("x", "popup", "X")), List.of())), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("nodes[2]");
        assertThatThrownBy(() -> config.createTestFlowTool().call(args("projectId", 1, "name", "f", "graph", graph(
                List.of(node("s", "start", null), node("e", "end", null), node("x", "screen", null)), List.of())), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("label");
        verifyNoInteractions(testing);
    }

    @Test
    void create_test_flow_는_그래프가_없으면_빈_플로우만_만든다() {
        config.createTestFlowTool().call(args("projectId", 1, "name", "빈 플로우", "updateId", 4), ME);

        ArgumentCaptor<TestingDto.FlowCreateRequest> captor = ArgumentCaptor.forClass(TestingDto.FlowCreateRequest.class);
        verify(testing).createFlow(eq(1L), captor.capture());
        assertThat(captor.getValue().updateId()).isEqualTo(4L);
        verify(testing, org.mockito.Mockito.never()).updateFlow(any(), any());
    }

    @Test
    void update_test_flow_는_보낸_좌표를_쓰고_기존_이미지만_이어받는다() {
        JsonNode existing = MAPPER.readTree(
                "{\"nodes\":[{\"id\":\"a\",\"type\":\"screen\",\"label\":\"A\",\"image\":\"/api/files/1\",\"position\":{\"x\":1,\"y\":2}}],\"edges\":[]}");
        when(testing.getFlow(9L)).thenReturn(new TestingDto.FlowResponse(9L, 1L, null, "f", existing, null));

        Map<String, Object> a = node("a", "screen", "A 수정");
        a.put("position", Map.of("x", 100.4, "y", 50));
        a.put("image", "https://evil.example/x.png");
        Map<String, Object> s = node("s", "start", null);
        s.put("position", Map.of("x", 0, "y", 50));
        Map<String, Object> e = node("e", "end", null);
        e.put("position", Map.of("x", 300, "y", 50));
        config.updateTestFlowTool().call(args("flowId", 9, "graph", graph(List.of(s, a, e), List.of())), ME);

        ArgumentCaptor<TestingDto.FlowUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.FlowUpdateRequest.class);
        verify(testing).updateFlow(eq(9L), captor.capture());
        JsonNode node = captor.getValue().graph().path("nodes").get(1);
        assertThat(node.path("image").asString()).isEqualTo("/api/files/1");
        assertThat(node.path("position").path("x").asInt()).isEqualTo(100);
        assertThat(node.path("label").asString()).isEqualTo("A 수정");
        assertThat(captor.getValue().graph().path("nodes").get(0).has("image")).isFalse();
    }

    @Test
    void update_test_flow_는_빈_요청을_거부한다() {
        assertThatThrownBy(() -> config.updateTestFlowTool().call(args("flowId", 9), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("바꿀 항목");
        verifyNoInteractions(testing);
    }

    /* ─────────────── 런 ─────────────── */

    @Test
    void list_test_runs_는_업데이트나_프로젝트_중_하나가_필요하다() {
        config.listTestRunsTool().call(args("updateId", 4), ME);
        verify(testing).listRunsByUpdate(4L);
        config.listTestRunsTool().call(args("projectId", 1), ME);
        verify(testing).listRunsByProject(1L);
        assertThatThrownBy(() -> config.listTestRunsTool().call(args(), ME)).isInstanceOf(McpToolException.class);
    }

    @Test
    void create_test_run_은_플랫폼을_검증하고_중복을_없앤다() {
        config.createTestRunTool().call(args("updateId", 4, "name", "1차", "caseIds", List.of(1, "2"),
                "platforms", List.of("PC", "IOS", "PC")), ME);

        ArgumentCaptor<TestingDto.RunCreateRequest> captor = ArgumentCaptor.forClass(TestingDto.RunCreateRequest.class);
        verify(testing).createRun(eq(4L), captor.capture(), eq(ME));
        assertThat(captor.getValue().caseIds()).containsExactly(1L, 2L);
        assertThat(captor.getValue().platforms()).containsExactly("PC", "IOS");

        assertThatThrownBy(() -> config.createTestRunTool().call(
                args("updateId", 4, "name", "x", "caseIds", List.of(1), "platforms", List.of("WEB")), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("ANDROID");
        assertThatThrownBy(() -> config.createTestRunTool().call(args("updateId", 4, "name", "x", "caseIds", List.of()), ME))
                .isInstanceOf(McpToolException.class);
    }

    @Test
    void get_test_run_은_결과로_거를_수_있다() {
        TestingDto.RunResponse run = new TestingDto.RunResponse(2L, 4L, "1차", null, null,
                new TestingDto.RunStats(2, 1, 1, 0, 0, 0, 0, 0), List.of(), 0, List.of());
        when(testing.getRunDetail(2L)).thenReturn(new TestingDto.RunDetailResponse(run, List.of(), List.of(
                runCase(1, "PASS"), runCase(2, "FAIL")), null));

        TestingDto.RunDetailResponse out = (TestingDto.RunDetailResponse) config.getTestRunTool()
                .call(args("runId", 2, "result", "FAIL"), ME);
        assertThat(out.cases()).extracting(TestingDto.RunCaseResponse::id).containsExactly(2L);
        assertThat(out.run().stats().total()).isEqualTo(2);
    }

    private static TestingDto.RunCaseResponse runCase(long id, String result) {
        return new TestingDto.RunCaseResponse(id, 2L, null, id, null, 0, "t", null, MAPPER.createArrayNode(),
                "P1", null, null, null, null, null, null, result, null, null, null, null, result, null, null);
    }

    @Test
    void record_test_result_는_결과값을_검증하고_빈_요청을_거부한다() {
        config.recordTestResultTool().call(args("runCaseId", 11, "result", "FAIL", "note", "버튼이 안 눌림", "qaItemId", 30), ME);

        ArgumentCaptor<TestingDto.RunCaseUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.RunCaseUpdateRequest.class);
        verify(testing).updateRunCase(eq(11L), captor.capture(), eq(ME));
        assertThat(captor.getValue().result()).isEqualTo("FAIL");
        assertThat(captor.getValue().qaItemId()).isEqualTo(30L);
        assertThat(captor.getValue().role()).isNull();

        config.recordTestResultTool().call(args("runCaseId", 12, "result", "PASS", "role", "SUB"), ME);
        verify(testing).updateRunCase(12L, new TestingDto.RunCaseUpdateRequest("PASS", null, null, "SUB"), ME);

        assertThatThrownBy(() -> config.recordTestResultTool().call(args("runCaseId", 11, "result", "pass"), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("PASS");
        assertThatThrownBy(() -> config.recordTestResultTool().call(args("runCaseId", 11), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("기록할 항목");
    }

    @Test
    void close_test_run_은_기본이_종료다() {
        config.closeTestRunTool().call(args("runId", 2), ME);
        config.closeTestRunTool().call(args("runId", 2, "closed", false), ME);

        ArgumentCaptor<TestingDto.RunUpdateRequest> captor = ArgumentCaptor.forClass(TestingDto.RunUpdateRequest.class);
        verify(testing, org.mockito.Mockito.times(2)).updateRun(eq(2L), captor.capture());
        assertThat(captor.getAllValues()).extracting(TestingDto.RunUpdateRequest::closed).containsExactly(true, false);
    }

    @Test
    void 테스트_도구는_13개이고_읽기_쓰기_범위가_맞다() {
        List<McpTool> tools = tools(config);
        assertThat(tools).hasSize(13);
        assertThat(tools).filteredOn(t -> t.scope().equals("qa:read")).extracting(McpTool::name)
                .containsExactlyInAnyOrder("list_test_suites", "list_test_cases", "list_test_case_last_results",
                        "list_test_runs", "get_test_run");
        assertThat(tools).filteredOn(t -> t.scope().equals("qa:write")).extracting(McpTool::name)
                .containsExactlyInAnyOrder("create_update", "create_test_suite", "reorder_suite_cases", "create_test_cases",
                        "update_test_case", "create_test_run", "record_test_result", "close_test_run");
        assertThat(tools).noneMatch(t -> t.name().startsWith("delete"));
    }

    static List<McpTool> tools(TestingToolsConfig c) {
        return List.of(c.createUpdateTool(), c.listTestSuitesTool(), c.createTestSuiteTool(), c.reorderSuiteCasesTool(), c.listTestCasesTool(), c.listTestCaseLastResultsTool(),
                c.createTestCasesTool(), c.updateTestCaseTool(), c.listTestRunsTool(), c.getTestRunTool(),
                c.createTestRunTool(), c.recordTestResultTool(), c.closeTestRunTool());
    }
}
