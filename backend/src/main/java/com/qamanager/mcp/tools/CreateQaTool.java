package com.qamanager.mcp.tools;

import com.qamanager.member.TeamMemberRepository;
import com.qamanager.qa.item.QaDto;
import com.qamanager.qa.item.QaItemService;
import com.qamanager.qa.shared.QaPriority;
import com.qamanager.qa.shared.QaStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** create_qa — QA 등록. 테스터는 호출한 멤버(서비스가 지정), 상태는 기본 "수정필요". */
@Component
public class CreateQaTool implements McpTool {

    static final int TITLE_MAX = 200;
    static final int DESCRIPTION_MAX = 4000;
    static final int CATEGORY_MAX = 50;
    private static final List<String> STATUS_CODES = Arrays.stream(QaStatus.values()).map(QaStatus::getCode).toList();
    private static final List<String> PRIORITY_CODES = Arrays.stream(QaPriority.values()).map(QaPriority::getCode).toList();

    private final QaItemService qaItemService;
    private final TeamMemberRepository memberRepository;

    public CreateQaTool(QaItemService qaItemService, TeamMemberRepository memberRepository) {
        this.qaItemService = qaItemService;
        this.memberRepository = memberRepository;
    }

    @Override
    public String name() {
        return "create_qa";
    }

    @Override
    public String description() {
        return "QA 를 새로 등록한다. 테스터는 연결한 본인으로 지정되고 상태는 기본 '수정필요'다. "
                + "updateId 는 list_updates 로, 담당자 id 는 list_members 로 먼저 확인한다. "
                + "제목 200자·설명 4000자·분류 50자 이내. "
                + "테스트 런에서 FAIL 난 항목으로 만들 때는 그 항목의 caseId(get_test_run 의 cases[].caseId)를 testCaseId 로 넘기고, "
                + "만든 뒤 record_test_result 의 qaItemId 로 실행 항목에 연결한다. 그래야 같은 테스트 케이스에서 나온 QA 로 묶인다.";
    }

    @Override
    public String scope() {
        return SCOPE_WRITE;
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("updateId", Map.of("type", "integer", "description", "QA 를 등록할 업데이트(버전) id"));
        props.put("title", Map.of("type", "string", "maxLength", TITLE_MAX, "description", "제목"));
        props.put("description", Map.of("type", "string", "maxLength", DESCRIPTION_MAX, "description", "설명 (Markdown)"));
        props.put("category", Map.of("type", "string", "maxLength", CATEGORY_MAX, "description", "분류"));
        props.put("priority", Map.of("type", "string", "enum", PRIORITY_CODES, "description", "우선순위(기본 medium)"));
        props.put("status", Map.of("type", "string", "enum", STATUS_CODES, "description", "상태(기본 needs_fix)"));
        props.put("assignee1Id", Map.of("type", "integer", "description", "담당자 1 멤버 id"));
        props.put("assignee2Id", Map.of("type", "integer", "description", "담당자 2 멤버 id"));
        props.put("testCaseId", Map.of("type", "integer", "description", "이 QA 가 나온 테스트 케이스 id (런에서 FAIL 로 만들 때만)"));
        props.put("createGithubIssue", Map.of("type", "boolean", "description", "true 면 연결된 GitHub repo 에 이슈도 생성(기본 false)"));
        return Map.of("type", "object", "properties", props, "required", List.of("updateId", "title"));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        Long updateId = args.requireLong("updateId");
        String title = args.requireString("title", TITLE_MAX);
        String description = args.optString("description", DESCRIPTION_MAX);
        String category = args.optString("category", CATEGORY_MAX);
        QaPriority priority = args.optEnumByCode("priority", QaPriority::from, PRIORITY_CODES);
        QaStatus status = args.optEnumByCode("status", QaStatus::from, STATUS_CODES);
        Long assignee1Id = args.optLong("assignee1Id");
        Long assignee2Id = args.optLong("assignee2Id");
        boolean createGithubIssue = args.optBool("createGithubIssue", false);

        requireActiveMember(assignee1Id);
        requireActiveMember(assignee2Id);

        QaDto.CreateRequest request = new QaDto.CreateRequest(updateId, title, description, category,
                status == null ? QaStatus.NEEDS_FIX : status,
                null, assignee1Id, assignee2Id,
                priority == null ? QaPriority.MEDIUM : priority,
                null, createGithubIssue, null, null, args.optLong("testCaseId"));
        return qaItemService.create(request, memberId);
    }

    private void requireActiveMember(Long id) {
        if (id != null && memberRepository.findByIdAndDeletedAtIsNull(id).isEmpty()) {
            throw new McpToolException("멤버를 찾을 수 없습니다: id=" + id);
        }
    }
}
