package com.qamanager.mcp.tools;

import com.qamanager.member.TeamMember;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.qa.comment.CommentDto;
import com.qamanager.qa.comment.QaCommentService;
import com.qamanager.qa.item.QaDto;
import com.qamanager.qa.item.QaItemService;
import com.qamanager.qa.shared.QaPriority;
import com.qamanager.qa.shared.QaStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

class QaToolsTest {

    private static final Long ME = 7L;

    private final QaItemService qa = mock(QaItemService.class);
    private final QaCommentService comments = mock(QaCommentService.class);
    private final TeamMemberRepository members = mock(TeamMemberRepository.class);
    private final QaToolsConfig config = new QaToolsConfig(qa, comments, members);

    private static McpToolArgs args(Object... kv) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) map.put((String) kv[i], kv[i + 1]);
        return new McpToolArgs(map);
    }

    @Test
    void update_qa_는_보낸_항목만_넘기고_0_은_지정_해제다() {
        when(members.findByIdAndDeletedAtIsNull(3L)).thenReturn(Optional.of(mock(TeamMember.class)));

        config.updateQaTool().call(args("qaId", 10, "status", "fix_done", "priority", "high",
                "assignee1Id", 3, "assignee2Id", 0), ME);

        ArgumentCaptor<QaDto.UpdateRequest> captor = ArgumentCaptor.forClass(QaDto.UpdateRequest.class);
        verify(qa).update(eq(10L), captor.capture(), eq(ME));
        QaDto.UpdateRequest r = captor.getValue();
        assertThat(r.status()).isEqualTo(QaStatus.FIX_DONE);
        assertThat(r.priority()).isEqualTo(QaPriority.HIGH);
        assertThat(r.assignee1Id()).isEqualTo(3L);
        assertThat(r.clearAssignee1()).isNull();
        assertThat(r.assignee2Id()).isNull();
        assertThat(r.clearAssignee2()).isTrue();
        assertThat(r.title()).isNull();
        assertThat(r.images()).isNull(); // 이미지는 그대로
        assertThat(r.clearTester()).isNull();
    }

    @Test
    void update_qa_는_빈_요청_없는_멤버_틀린_상태를_거부한다() {
        assertThatThrownBy(() -> config.updateQaTool().call(args("qaId", 10), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("바꿀 항목이 없습니다");
        when(members.findByIdAndDeletedAtIsNull(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> config.updateQaTool().call(args("qaId", 10, "testerId", 99), ME))
                .isInstanceOf(McpToolException.class).hasMessageContaining("멤버를 찾을 수 없습니다");
        assertThatThrownBy(() -> config.updateQaTool().call(args("qaId", 10, "status", "done"), ME))
                .isInstanceOf(McpToolException.class);
        verify(qa, never()).update(any(), any(), any());
    }

    @Test
    void 삭제_이력_되돌리기_통계는_서비스에_호출한_멤버로_넘긴다() {
        assertThat(config.deleteQaTool().call(args("qaId", 10), ME)).isEqualTo(Map.of("deleted", true, "qaId", 10L));
        verify(qa).delete(10L);

        config.listQaHistoryTool().call(args("qaId", 10), ME);
        verify(qa).history(10L, ME);

        config.revertQaHistoryTool().call(args("qaId", 10, "historyId", 4), ME);
        verify(qa).revert(10L, 4L, ME);

        config.qaDashboardStatsTool().call(args("mine", true), ME);
        verify(qa).dashboardStats(ME);
        config.qaDashboardStatsTool().call(args(), ME);
        verify(qa).dashboardStats(isNull());
    }

    @Test
    void 댓글_수정은_이미지를_유지하고_삭제_반응은_호출한_멤버로_넘긴다() {
        config.updateCommentTool().call(args("commentId", 5, "content", "고친 본문"), ME);
        ArgumentCaptor<CommentDto.UpdateRequest> captor = ArgumentCaptor.forClass(CommentDto.UpdateRequest.class);
        verify(comments).update(eq(5L), captor.capture(), eq(ME));
        assertThat(captor.getValue().content()).isEqualTo("고친 본문");
        assertThat(captor.getValue().images()).isNull();

        assertThat(config.deleteCommentTool().call(args("commentId", 5), ME))
                .isEqualTo(Map.of("deleted", true, "commentId", 5L));
        verify(comments).delete(5L, ME);

        config.toggleCommentReactionTool().call(args("commentId", 5, "emoji", "👍"), ME);
        verify(comments).toggleReaction(5L, "👍", ME);
    }

    static List<McpTool> tools(QaToolsConfig c) {
        return List.of(c.updateQaTool(), c.deleteQaTool(), c.listQaHistoryTool(), c.revertQaHistoryTool(),
                c.qaDashboardStatsTool(), c.updateCommentTool(), c.deleteCommentTool(), c.toggleCommentReactionTool());
    }

    @Test
    void QA_도구는_8개이고_읽기_쓰기_범위가_맞다() {
        assertThat(tools(config)).filteredOn(t -> t.scope().equals("qa:read")).extracting(McpTool::name)
                .containsExactlyInAnyOrder("list_qa_history", "get_qa_dashboard_stats");
        assertThat(tools(config)).hasSize(8);
    }
}
