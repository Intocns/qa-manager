package com.qamanager.mcp.tools;

import com.qamanager.project.ProjectService;
import com.qamanager.project.ProjectStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** list_projects — 프로젝트 목록. */
@Component
public class ListProjectsTool implements McpTool {

    static final List<String> STATUS_CODES = Arrays.stream(ProjectStatus.values()).map(ProjectStatus::getCode).toList();

    private final ProjectService projectService;

    public ListProjectsTool(ProjectService projectService) {
        this.projectService = projectService;
    }

    @Override
    public String name() {
        return "list_projects";
    }

    @Override
    public String description() {
        return "QA Manager 의 프로젝트 목록을 가져온다. status 로 상태(active·completed·paused)를 거를 수 있다. "
                + "프로젝트 id 는 list_updates·search_qa 에 쓴다.";
    }

    @Override
    public String scope() {
        return SCOPE_READ;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object", "properties", Map.of(
                "status", Map.of("type", "string", "enum", STATUS_CODES, "description", "프로젝트 상태")));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        ProjectStatus status = args.optEnumByCode("status", ProjectStatus::from, STATUS_CODES);
        return projectService.list(memberId, status);
    }
}
