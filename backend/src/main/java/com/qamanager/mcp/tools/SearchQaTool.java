package com.qamanager.mcp.tools;

import com.qamanager.qa.item.QaDto;
import com.qamanager.qa.item.QaItemService;
import com.qamanager.qa.shared.QaPriority;
import com.qamanager.qa.shared.QaStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** search_qa — 조건으로 QA 목록(페이지당 20). mine=true 면 내가 테스터이거나 담당자인 것만. */
@Component
public class SearchQaTool implements McpTool {

    static final int PAGE_SIZE = 20;
    static final int MAX_PAGE = 10000;
    static final List<String> STATUS_CODES = Arrays.stream(QaStatus.values()).map(QaStatus::getCode).toList();
    static final List<String> PRIORITY_CODES = Arrays.stream(QaPriority.values()).map(QaPriority::getCode).toList();

    private final QaItemService qaItemService;

    public SearchQaTool(QaItemService qaItemService) {
        this.qaItemService = qaItemService;
    }

    @Override
    public String name() {
        return "search_qa";
    }

    @Override
    public String description() {
        return "조건으로 QA 목록을 최신순으로 가져온다(페이지당 20개, page 는 0부터). "
                + "projectId·updateId·status·priority 로 거르고, mine=true 면 내가 테스터이거나 담당자인 QA 만 돌려준다. "
                + "testCaseId 를 주면 그 테스트 케이스에서 나온 QA 를 페이지 없이 모두 돌려준다(mine·page 무시). "
                + "각 QA 의 testCaseId 는 그 QA 가 나온 테스트 케이스(없으면 null) — QA 재확인 런은 이 값들을 create_test_run 의 caseIds 로 넘긴다. "
                + "제목·본문 텍스트로 찾을 때는 find_qa_by_text 를 쓴다.";
    }

    @Override
    public String scope() {
        return SCOPE_READ;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object", "properties", Map.of(
                "projectId", Map.of("type", "integer", "description", "프로젝트 id"),
                "updateId", Map.of("type", "integer", "description", "업데이트(버전) id"),
                "status", Map.of("type", "string", "enum", STATUS_CODES, "description", "QA 상태"),
                "priority", Map.of("type", "string", "enum", PRIORITY_CODES, "description", "우선순위"),
                "testCaseId", Map.of("type", "integer", "description", "이 테스트 케이스에서 나온 QA 만"),
                "mine", Map.of("type", "boolean", "description", "true 면 내가 테스터이거나 담당자인 QA 만"),
                "page", Map.of("type", "integer", "minimum", 0, "maximum", MAX_PAGE, "description", "0부터 시작")));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        Long projectId = args.optLong("projectId");
        Long updateId = args.optLong("updateId");
        QaStatus status = args.optEnumByCode("status", QaStatus::from, STATUS_CODES);
        QaPriority priority = args.optEnumByCode("priority", QaPriority::from, PRIORITY_CODES);
        boolean mine = args.optBool("mine", false);
        int page = args.optInt("page", 0, 0, MAX_PAGE);

        String statusCode = status == null ? null : status.getCode();
        String priorityCode = priority == null ? null : priority.getCode();
        Long testCaseId = args.optLong("testCaseId");
        if (testCaseId != null) {
            // 한 TC 에서 나온 QA 는 몇 건 안 된다 — 페이지 없이 전부
            List<QaDto.Response> all = qaItemService.list(projectId, updateId, statusCode, priorityCode, null, null, testCaseId);
            return new QaDto.PageResponse(all, 0, all.size(), all.size(), 1);
        }
        if (mine) {
            return qaItemService.pageMine(projectId, updateId, statusCode, priorityCode, memberId, page, PAGE_SIZE);
        }
        return qaItemService.page(projectId, updateId, statusCode, priorityCode, null, null, page, PAGE_SIZE);
    }
}
