package com.qamanager.mcp.tools;

import com.qamanager.projectupdate.ProjectUpdateService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** list_updates — 프로젝트의 업데이트(버전) 목록. */
@Component
public class ListUpdatesTool implements McpTool {

    private final ProjectUpdateService projectUpdateService;

    public ListUpdatesTool(ProjectUpdateService projectUpdateService) {
        this.projectUpdateService = projectUpdateService;
    }

    @Override
    public String name() {
        return "list_updates";
    }

    @Override
    public String description() {
        return "프로젝트의 업데이트(버전) 목록을 가져온다. QA 를 등록하거나 버전별로 QA 를 찾을 때 필요한 updateId 를 여기서 얻는다. "
                + "projectId 는 list_projects 로 찾는다.";
    }

    @Override
    public String scope() {
        return SCOPE_READ;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object",
                "properties", Map.of("projectId", Map.of("type", "integer", "description", "프로젝트 id")),
                "required", List.of("projectId"));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        return projectUpdateService.listByProject(args.requireLong("projectId"));
    }
}
