package com.qamanager.mcp.tools;

import com.qamanager.qa.comment.QaCommentService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** list_comments — QA 의 댓글·답글 (작성자, 본문, 시각). */
@Component
public class ListCommentsTool implements McpTool {

    private final QaCommentService qaCommentService;

    public ListCommentsTool(QaCommentService qaCommentService) {
        this.qaCommentService = qaCommentService;
    }

    @Override
    public String name() {
        return "list_comments";
    }

    @Override
    public String description() {
        return "QA 의 댓글과 답글을 작성 순으로 가져온다(작성자·본문·시각). 답글은 parentId 로 부모 댓글을 가리킨다.";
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
        return qaCommentService.list(args.requireLong("qaId"));
    }
}
