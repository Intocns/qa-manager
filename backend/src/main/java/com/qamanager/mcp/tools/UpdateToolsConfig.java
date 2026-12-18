package com.qamanager.mcp.tools;

import com.qamanager.projectupdate.ProjectUpdateService;
import com.qamanager.projectupdate.UpdateDto;
import com.qamanager.projectupdate.UpdateDuplicateService;
import com.qamanager.projectupdate.UpdateStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

import static com.qamanager.mcp.tools.McpTool.SCOPE_WRITE;
import static com.qamanager.mcp.tools.TestingToolsConfig.TEXT_MAX;
import static com.qamanager.mcp.tools.TestingToolsConfig.TITLE_MAX;
import static com.qamanager.mcp.tools.TestingToolsConfig.UPDATE_STATUSES;
import static com.qamanager.mcp.tools.TestingToolsConfig.VERSION_MAX;
import static com.qamanager.mcp.tools.ToolSchemas.array;
import static com.qamanager.mcp.tools.ToolSchemas.bool;
import static com.qamanager.mcp.tools.ToolSchemas.integer;
import static com.qamanager.mcp.tools.ToolSchemas.object;
import static com.qamanager.mcp.tools.ToolSchemas.oneOf;
import static com.qamanager.mcp.tools.ToolSchemas.string;

/** 업데이트(버전) 수정·삭제·복제·순서 변경 도구. 조회는 list_updates, 생성은 create_update. */
@Configuration
public class UpdateToolsConfig {

    static final int MAX_UPDATES = 500;

    private final ProjectUpdateService updates;
    private final UpdateDuplicateService duplicates;

    public UpdateToolsConfig(ProjectUpdateService updates, UpdateDuplicateService duplicates) {
        this.updates = updates;
        this.duplicates = duplicates;
    }

    @Bean
    McpTool updateUpdateTool() {
        return new FunctionalTool("update_update", SCOPE_WRITE,
                "업데이트(버전) 하나를 고친다 — 버전·제목·내용·상태. 보낸 항목만 바뀐다. updateId 는 list_updates 로 찾는다.",
                object(List.of("updateId"),
                        "updateId", integer("업데이트 id"),
                        "version", string("버전 (예: 1.2.0)", VERSION_MAX),
                        "title", string("제목", TITLE_MAX),
                        "description", string("내용 (Markdown)", TEXT_MAX),
                        "status", oneOf("상태", UPDATE_STATUSES)),
                (args, memberId) -> {
                    UpdateDto.UpdateRequest req = new UpdateDto.UpdateRequest(
                            args.optString("version", VERSION_MAX),
                            args.optString("title", TITLE_MAX),
                            args.optString("description", TEXT_MAX),
                            args.optEnumByCode("status", UpdateStatus::from, UPDATE_STATUSES));
                    if (req.version() == null && req.title() == null && req.description() == null && req.status() == null) {
                        throw new McpToolException("바꿀 항목이 없습니다. version, title, description, status 중 하나 이상을 보내세요.");
                    }
                    return updates.update(args.requireLong("updateId"), req);
                });
    }

    @Bean
    McpTool deleteUpdateTool() {
        return new FunctionalTool("delete_update", SCOPE_WRITE,
                "업데이트(버전)를 지운다. 되돌릴 수 없고 그 안의 QA·테스트 런도 함께 사라진다. 사용자가 지우라고 한 업데이트에만 쓴다.",
                object(List.of("updateId"), "updateId", integer("업데이트 id")),
                (args, memberId) -> {
                    Long updateId = args.requireLong("updateId");
                    updates.delete(updateId);
                    return Map.of("deleted", true, "updateId", updateId);
                });
    }

    @Bean
    McpTool duplicateUpdateTool() {
        return new FunctionalTool("duplicate_update", SCOPE_WRITE,
                "업데이트(버전)를 새 버전으로 복제한다. 테스트 런은 항상 함께 복제된다. "
                        + "copyQaItems 면 QA 도 복사하고, copyTestResults 면 런의 결과까지 가져간다(아니면 미수행으로). "
                        + "excludeConfirmedQa 면 확인완료 상태의 QA 는 빼고 복사한다. 런의 케이스는 TC 의 최신 내용으로 채워진다.",
                object(List.of("updateId", "version", "title"),
                        "updateId", integer("복제할 업데이트 id"),
                        "version", string("새 버전", VERSION_MAX),
                        "title", string("새 제목", TITLE_MAX),
                        "description", string("새 내용 (Markdown, 생략하면 원본 내용)", TEXT_MAX),
                        "copyQaItems", bool("QA 도 복사 (기본 false)"),
                        "copyTestResults", bool("테스트 결과까지 복사 (기본 false)"),
                        "excludeConfirmedQa", bool("QA 를 복사할 때 확인완료 상태는 제외 (기본 false, copyQaItems 가 false 면 무시)")),
                (args, memberId) -> duplicates.duplicate(args.requireLong("updateId"), new UpdateDto.DuplicateRequest(
                        args.requireString("version", VERSION_MAX),
                        args.requireString("title", TITLE_MAX),
                        args.optString("description", TEXT_MAX),
                        args.optBool("copyQaItems", false),
                        args.optBool("copyTestResults", false),
                        args.optBool("excludeConfirmedQa", false))));
    }

    @Bean
    McpTool reorderUpdatesTool() {
        return new FunctionalTool("reorder_updates", SCOPE_WRITE,
                "프로젝트의 업데이트 노출 순서를 바꾼다. 프로젝트의 업데이트 id 를 빠짐없이 위→아래 순서로 보낸다(list_updates 로 얻는다).",
                object(List.of("projectId", "updateIds"),
                        "projectId", integer("프로젝트 id"),
                        "updateIds", array("업데이트 id 전부, 새 순서대로", Map.of("type", "integer"))),
                (args, memberId) -> {
                    List<Long> ids = args.optLongList("updateIds", MAX_UPDATES);
                    if (ids.isEmpty()) {
                        throw new McpToolException("updateIds 은(는) 필수이고 하나 이상 있어야 합니다.");
                    }
                    return updates.reorder(args.requireLong("projectId"), new UpdateDto.ReorderRequest(ids));
                });
    }
}
