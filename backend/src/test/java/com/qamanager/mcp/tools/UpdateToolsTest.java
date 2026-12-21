package com.qamanager.mcp.tools;

import com.qamanager.projectupdate.ProjectUpdateService;
import com.qamanager.projectupdate.UpdateDto;
import com.qamanager.projectupdate.UpdateDuplicateService;
import com.qamanager.projectupdate.UpdateStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class UpdateToolsTest {

    private static final Long ME = 7L;

    private final ProjectUpdateService updates = mock(ProjectUpdateService.class);
    private final UpdateDuplicateService duplicates = mock(UpdateDuplicateService.class);
    private final UpdateToolsConfig config = new UpdateToolsConfig(updates, duplicates);

    private static McpToolArgs args(Object... kv) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) map.put((String) kv[i], kv[i + 1]);
        return new McpToolArgs(map);
    }

    @Test
    void update_update_는_보낸_항목만_넘기고_빈_요청은_거부한다() {
        config.updateUpdateTool().call(args("updateId", 3, "status", "released"), ME);
        ArgumentCaptor<UpdateDto.UpdateRequest> captor = ArgumentCaptor.forClass(UpdateDto.UpdateRequest.class);
        verify(updates).update(eq(3L), captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(UpdateStatus.RELEASED);
        assertThat(captor.getValue().version()).isNull();

        assertThatThrownBy(() -> config.updateUpdateTool().call(args("updateId", 3), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("바꿀 항목이 없습니다");
    }

    @Test
    void 삭제_복제_순서변경은_서비스로_넘긴다() {
        assertThat(config.deleteUpdateTool().call(args("updateId", 3), ME)).isEqualTo(Map.of("deleted", true, "updateId", 3L));
        verify(updates).delete(3L);

        config.duplicateUpdateTool().call(args("updateId", 3, "version", "1.1.0", "title", "다음 버전", "moveQaItems", true), ME);
        ArgumentCaptor<UpdateDto.DuplicateRequest> dup = ArgumentCaptor.forClass(UpdateDto.DuplicateRequest.class);
        verify(duplicates).duplicate(eq(3L), dup.capture(), eq(ME));
        assertThat(dup.getValue().moveQaItems()).isTrue();
        assertThat(dup.getValue().copyTestResults()).isFalse();

        config.reorderUpdatesTool().call(args("projectId", 1, "updateIds", List.of(5, 3, 4)), ME);
        ArgumentCaptor<UpdateDto.ReorderRequest> order = ArgumentCaptor.forClass(UpdateDto.ReorderRequest.class);
        verify(updates).reorder(eq(1L), order.capture());
        assertThat(order.getValue().updateIds()).containsExactly(5L, 3L, 4L);
        assertThatThrownBy(() -> config.reorderUpdatesTool().call(args("projectId", 1, "updateIds", List.of()), ME))
                .isInstanceOf(McpToolException.class);
    }

    static List<McpTool> tools(UpdateToolsConfig c) {
        return List.of(c.updateUpdateTool(), c.deleteUpdateTool(), c.duplicateUpdateTool(), c.reorderUpdatesTool());
    }
}
