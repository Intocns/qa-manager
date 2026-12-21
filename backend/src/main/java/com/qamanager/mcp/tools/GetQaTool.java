package com.qamanager.mcp.tools;

import com.qamanager.mcp.McpProperties;
import com.qamanager.qa.item.QaItemService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** get_qa — QA 상세 + 웹 링크. */
@Component
public class GetQaTool implements McpTool {

    private final QaItemService qaItemService;
    private final McpProperties properties;

    public GetQaTool(QaItemService qaItemService, McpProperties properties) {
        this.qaItemService = qaItemService;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "get_qa";
    }

    @Override
    public String description() {
        return "QA 한 건의 상세(제목·본문·상태·우선순위·테스터·담당자, 나온 테스트 케이스 testCase 등)와 웹에서 볼 수 있는 주소(url)를 가져온다. "
                + "댓글은 list_comments 로 본다.";
    }

    @Override
    public String scope() {
        return SCOPE_READ;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object",
                "properties", Map.of("qaId", Map.of("type", "integer", "description", "QA id")),
                "required", List.of("qaId"));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        Long qaId = args.requireLong("qaId");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("qa", qaItemService.get(qaId));
        result.put("url", properties.frontendBaseUrl().replaceAll("/+$", "") + "/qa/" + qaId);
        return result;
    }
}
