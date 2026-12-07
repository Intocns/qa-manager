package com.qamanager.mcp.tools;

import com.qamanager.search.SearchDocument;
import com.qamanager.search.SearchDto;
import com.qamanager.search.SearchService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** find_qa_by_text — 기존 통합 검색을 QA·QA 댓글 문서로 한정해 QA 를 찾는다. */
@Component
public class FindQaByTextTool implements McpTool {

    static final int PAGE_SIZE = 20;
    static final int MAX_PAGE = 10000;
    static final List<String> TYPES = List.of(SearchDocument.TYPE_QA, SearchDocument.TYPE_COMMENT);

    /** type: qa | comment. qaId 는 일치한 문서가 속한 QA. */
    public record Hit(String type, Long qaId, String title, String snippet, String projectName, String status) {}

    public record Result(long total, int page, List<Hit> items) {}

    private final SearchService searchService;

    public FindQaByTextTool(SearchService searchService) {
        this.searchService = searchService;
    }

    @Override
    public String name() {
        return "find_qa_by_text";
    }

    @Override
    public String description() {
        return "QA 제목·본문·댓글 텍스트로 QA 를 찾는다(페이지당 20개, page 는 0부터). "
                + "결과는 QA id·제목·일치 부분이며, 자세한 내용은 get_qa 로 본다. 조건(상태·담당자 등)으로 찾을 때는 search_qa 를 쓴다.";
    }

    @Override
    public String scope() {
        return SCOPE_READ;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object",
                "properties", Map.of(
                        "keyword", Map.of("type", "string", "maxLength", 100, "description", "찾을 텍스트"),
                        "page", Map.of("type", "integer", "minimum", 0, "maximum", MAX_PAGE, "description", "0부터 시작")),
                "required", List.of("keyword"));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        String keyword = args.requireString("keyword", 100);
        int page = args.optInt("page", 0, 0, MAX_PAGE);
        SearchDto.Response response = searchService.search(keyword, TYPES, null, page, PAGE_SIZE);
        List<Hit> hits = response.items().stream()
                .map(item -> new Hit(item.type(), qaIdOf(item),
                        item.title(), item.snippet(), item.projectName(), item.status()))
                .toList();
        return new Result(response.total(), response.page(), hits);
    }

    /** 결과의 QA id. QA 결과는 자기 id 로 대신할 수 있지만, 댓글 id 를 QA id 로 내보내지는 않는다(없으면 null). */
    private static Long qaIdOf(SearchDto.Item item) {
        if (item.qaItemId() != null) {
            return item.qaItemId();
        }
        return SearchDocument.TYPE_QA.equals(item.type()) ? item.id() : null;
    }
}
