package com.qamanager.mcp.tools;

import com.qamanager.auth.AuthPrincipal;
import com.qamanager.common.ApiException;
import com.qamanager.mcp.McpAuth;
import com.qamanager.mcp.McpProperties;
import com.qamanager.member.AccountRole;
import com.qamanager.member.MemberService;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.project.ProjectService;
import com.qamanager.projectupdate.ProjectUpdateService;
import com.qamanager.qa.comment.QaCommentService;
import com.qamanager.qa.item.QaItemService;
import com.qamanager.search.SearchService;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class McpToolRegistryTest {

    private static final AuthPrincipal PRINCIPAL =
            new AuthPrincipal(7L, "user", "hash", "User", AccountRole.MEMBER, false);

    /** 테스트용 도구: 넘겨받은 동작을 실행한다. */
    private record StubTool(String name, String scope, java.util.function.BiFunction<McpToolArgs, Long, Object> body)
            implements McpTool {
        @Override public String description() { return name + " 설명"; }
        @Override public Map<String, Object> inputSchema() { return Map.of("type", "object"); }
        @Override public Object call(McpToolArgs args, Long memberId) { return body.apply(args, memberId); }
    }

    private static McpAuth auth(String... scopes) {
        return new McpAuth(PRINCIPAL, 11L, Set.of(scopes));
    }

    private static McpToolRegistry registry(McpTool... tools) {
        return new McpToolRegistry(List.of(tools), JsonMapper.builder().build());
    }

    @Test
    void 정상_호출은_결과를_JSON_으로_담고_현재_멤버를_넘긴다() {
        AtomicReference<Long> seen = new AtomicReference<>();
        McpToolRegistry registry = registry(new StubTool("echo", "qa:read", (args, memberId) -> {
            seen.set(memberId);
            return Map.of("value", args.requireString("text", 10));
        }));

        ToolResult result = registry.call("echo", Map.of("text", "hi"), auth("qa:read"));

        assertThat(result.isError()).isFalse();
        assertThat(result.jsonText()).isEqualTo("{\"value\":\"hi\"}");
        assertThat(seen.get()).isEqualTo(7L);
    }

    @Test
    void 인자가_null_이면_빈_인자로_부른다() {
        McpToolRegistry registry = registry(new StubTool("echo", "qa:read",
                (args, memberId) -> Map.of("page", args.optInt("page", 0, 0, 10))));

        ToolResult result = registry.call("echo", null, auth("qa:read"));

        assertThat(result.isError()).isFalse();
        assertThat(result.jsonText()).isEqualTo("{\"page\":0}");
    }

    @Test
    void 범위가_부족하면_도구를_부르지_않고_오류_결과() {
        AtomicBoolean called = new AtomicBoolean();
        McpToolRegistry registry = registry(new StubTool("write_it", "qa:write", (args, memberId) -> {
            called.set(true);
            return Map.of();
        }));

        ToolResult result = registry.call("write_it", Map.of(), auth("qa:read"));

        assertThat(result.isError()).isTrue();
        assertThat(result.jsonText()).contains("qa:write");
        assertThat(called).isFalse();
    }

    @Test
    void 없는_도구_이름이면_오류_결과() {
        ToolResult result = registry().call("nope", Map.of(), auth("qa:read"));

        assertThat(result.isError()).isTrue();
        assertThat(result.jsonText()).contains("nope");
    }

    @Test
    void McpToolException_은_메시지를_그대로_담은_오류_결과() {
        McpToolRegistry registry = registry(new StubTool("bad", "qa:read",
                (args, memberId) -> args.requireString("title", 10)));

        ToolResult result = registry.call("bad", Map.of(), auth("qa:read"));

        assertThat(result.isError()).isTrue();
        assertThat(result.jsonText()).isEqualTo("{\"error\":\"title 은(는) 필수입니다.\"}");
    }

    @Test
    void ApiException_은_메시지를_그대로_담은_오류_결과() {
        McpToolRegistry registry = registry(new StubTool("missing", "qa:read", (args, memberId) -> {
            throw ApiException.notFound("QA 항목을 찾을 수 없습니다. id=5");
        }));

        ToolResult result = registry.call("missing", Map.of(), auth("qa:read"));

        assertThat(result.isError()).isTrue();
        assertThat(result.jsonText()).isEqualTo("{\"error\":\"QA 항목을 찾을 수 없습니다. id=5\"}");
    }

    @Test
    void 예상_못한_예외는_내부_메시지를_노출하지_않는다() {
        McpToolRegistry registry = registry(new StubTool("boom", "qa:read", (args, memberId) -> {
            throw new IllegalStateException("SQL syntax error near secret_table");
        }));

        ToolResult result = registry.call("boom", Map.of(), auth("qa:read"));

        assertThat(result.isError()).isTrue();
        assertThat(result.jsonText()).isEqualTo("{\"error\":\"내부 오류가 발생했습니다.\"}");
    }

    @Test
    void 메시지가_null_인_예외도_오류_결과로_바꾼다() {
        McpToolRegistry registry = registry(
                new StubTool("nullmsg", "qa:read", (args, memberId) -> { throw new McpToolException(null); }),
                new StubTool("nullapi", "qa:read", (args, memberId) -> {
                    throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "BAD_REQUEST", null);
                }));

        ToolResult tool = registry.call("nullmsg", Map.of(), auth("qa:read"));
        ToolResult api = registry.call("nullapi", Map.of(), auth("qa:read"));

        assertThat(tool.isError()).isTrue();
        assertThat(tool.jsonText()).isEqualTo("{\"error\":\"요청을 처리하지 못했습니다.\"}");
        assertThat(api.isError()).isTrue();
        assertThat(api.jsonText()).isEqualTo("{\"error\":\"요청을 처리하지 못했습니다.\"}");
    }

    @Test
    void 예상_못한_예외의_로그에는_도구_이름과_예외_종류만_남고_인자는_남지_않는다() {
        Logger logger = (Logger) LoggerFactory.getLogger(McpToolRegistry.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            McpToolRegistry registry = registry(new StubTool("boom", "qa:read", (args, memberId) -> {
                throw new IllegalStateException("bad value " + args.requireString("secret", 50));
            }));

            registry.call("boom", Map.of("secret", "arg-secret-123"), auth("qa:read"));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getFormattedMessage()).contains("tool=boom").contains("IllegalStateException")
                .doesNotContain("arg-secret-123");
        assertThat(event.getThrowableProxy()).isNull();
    }

    @Test
    void 같은_이름의_도구가_두_개면_만들_수_없다() {
        StubTool a = new StubTool("dup", "qa:read", (args, memberId) -> null);
        StubTool b = new StubTool("dup", "qa:read", (args, memberId) -> null);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> registry(a, b))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dup");
    }

    @Test
    void 도구_이름은_24개이고_서로_다르다() {
        McpProperties properties = new McpProperties(true, "http://localhost:8080", "http://localhost:3000",
                List.of("claude.ai"), 30, 90);
        QaItemService qaItemService = mock(QaItemService.class);
        List<McpTool> tools = List.of(
                new ListProjectsTool(mock(ProjectService.class)),
                new ListUpdatesTool(mock(ProjectUpdateService.class)),
                new ListMembersTool(mock(MemberService.class)),
                new SearchQaTool(qaItemService),
                new FindQaByTextTool(mock(SearchService.class)),
                new GetQaTool(qaItemService, properties),
                new ListCommentsTool(mock(QaCommentService.class)),
                new CreateQaTool(qaItemService, mock(TeamMemberRepository.class)),
                new AddCommentTool(mock(QaCommentService.class), mock(TeamMemberRepository.class)));
        tools = new java.util.ArrayList<>(tools);
        tools.addAll(TestingToolsTest.tools(new TestingToolsConfig(
                mock(com.qamanager.testing.TestingService.class), mock(ProjectUpdateService.class))));
        tools.addAll(QaToolsTest.tools(new QaToolsConfig(qaItemService, mock(QaCommentService.class),
                mock(TeamMemberRepository.class))));
        tools.addAll(UpdateToolsTest.tools(new UpdateToolsConfig(mock(ProjectUpdateService.class),
                mock(com.qamanager.projectupdate.UpdateDuplicateService.class))));

        McpToolRegistry registry = new McpToolRegistry(tools, JsonMapper.builder().build());

        List<String> names = registry.tools().stream().map(McpTool::name).toList();
        assertThat(names).hasSize(34);
        assertThat(new HashSet<>(names)).hasSize(34).contains(
                "list_projects", "list_updates", "list_members", "search_qa",
                "find_qa_by_text", "get_qa", "list_comments", "create_qa", "add_comment",
                "create_update", "create_test_cases", "create_test_run", "record_test_result", "reorder_suite_cases",
                "update_qa", "delete_qa", "list_qa_history", "revert_qa_history", "get_qa_dashboard_stats",
                "update_comment", "delete_comment", "toggle_comment_reaction",
                "update_update", "delete_update", "duplicate_update", "reorder_updates")
            .doesNotContain("list_test_flows", "get_test_flow", "create_test_flow", "update_test_flow");
        assertThat(registry.tools()).allSatisfy(tool -> {
            assertThat(tool.scope()).isIn("qa:read", "qa:write");
            assertThat(tool.description()).isNotBlank();
            assertThat(tool.inputSchema()).containsEntry("type", "object");
        });
    }
}
