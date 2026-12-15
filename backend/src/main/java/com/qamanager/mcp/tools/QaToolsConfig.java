package com.qamanager.mcp.tools;

import com.qamanager.member.TeamMemberRepository;
import com.qamanager.qa.comment.CommentDto;
import com.qamanager.qa.comment.QaCommentService;
import com.qamanager.qa.item.QaDto;
import com.qamanager.qa.item.QaItemService;
import com.qamanager.qa.shared.QaPriority;
import com.qamanager.qa.shared.QaStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.qamanager.mcp.tools.McpTool.SCOPE_READ;
import static com.qamanager.mcp.tools.McpTool.SCOPE_WRITE;
import static com.qamanager.mcp.tools.ToolSchemas.bool;
import static com.qamanager.mcp.tools.ToolSchemas.integer;
import static com.qamanager.mcp.tools.ToolSchemas.object;
import static com.qamanager.mcp.tools.ToolSchemas.oneOf;
import static com.qamanager.mcp.tools.ToolSchemas.string;

/**
 * QA 수정·삭제·변경 이력, 댓글 수정·삭제·반응, 대시보드 통계 도구.
 * 웹 컨트롤러와 같은 서비스 메서드를 불러 알림·변경 이력·권한 규칙이 그대로 적용된다.
 */
@Configuration
public class QaToolsConfig {

    static final int COMMENT_MAX = 4000;
    static final int EMOJI_MAX = 20;
    static final List<String> STATUS_CODES = Arrays.stream(QaStatus.values()).map(QaStatus::getCode).toList();
    static final List<String> PRIORITY_CODES = Arrays.stream(QaPriority.values()).map(QaPriority::getCode).toList();

    private final QaItemService qa;
    private final QaCommentService comments;
    private final TeamMemberRepository members;

    public QaToolsConfig(QaItemService qa, QaCommentService comments, TeamMemberRepository members) {
        this.qa = qa;
        this.comments = comments;
        this.members = members;
    }

    /* ─────────────── QA ─────────────── */

    @Bean
    McpTool updateQaTool() {
        return new FunctionalTool("update_qa", SCOPE_WRITE,
                "QA 하나를 고친다. 보낸 항목만 바뀐다. 상태를 바꾸면 웹과 같이 변경 이력이 남고 테스터·담당자에게 알림이 간다. "
                        + "testerId·assignee1Id·assignee2Id 에 0 을 보내면 지정을 푼다(멤버 id 는 list_members). "
                        + "updateId 를 주면 그 업데이트(버전)로 옮긴다. 첨부 이미지는 바꿀 수 없다.",
                object(List.of("qaId"),
                        "qaId", integer("QA id"),
                        "title", string("제목", CreateQaTool.TITLE_MAX),
                        "description", string("설명 (Markdown)", CreateQaTool.DESCRIPTION_MAX),
                        "category", string("분류", CreateQaTool.CATEGORY_MAX),
                        "status", oneOf("상태", STATUS_CODES),
                        "priority", oneOf("우선순위", PRIORITY_CODES),
                        "testerId", integer("테스터 멤버 id. 0 이면 해제"),
                        "assignee1Id", integer("담당자 1 멤버 id. 0 이면 해제"),
                        "assignee2Id", integer("담당자 2 멤버 id. 0 이면 해제"),
                        "updateId", integer("옮길 업데이트(버전) id")),
                (args, memberId) -> {
                    Long qaId = args.requireLong("qaId");
                    Long tester = memberSlot(args, "testerId");
                    Long a1 = memberSlot(args, "assignee1Id");
                    Long a2 = memberSlot(args, "assignee2Id");
                    QaDto.UpdateRequest req = new QaDto.UpdateRequest(
                            args.optLong("updateId"),
                            args.optString("title", CreateQaTool.TITLE_MAX),
                            args.optString("description", CreateQaTool.DESCRIPTION_MAX),
                            args.optString("category", CreateQaTool.CATEGORY_MAX),
                            args.optEnumByCode("status", QaStatus::from, STATUS_CODES),
                            positive(tester), positive(a1), positive(a2),
                            args.optEnumByCode("priority", QaPriority::from, PRIORITY_CODES),
                            null,
                            isClear(tester), isClear(a1), isClear(a2));
                    if (req.updateId() == null && req.title() == null && req.description() == null && req.category() == null
                            && req.status() == null && req.priority() == null && tester == null && a1 == null && a2 == null) {
                        throw new McpToolException("바꿀 항목이 없습니다. title, description, category, status, priority, "
                                + "testerId, assignee1Id, assignee2Id, updateId 중 하나 이상을 보내세요.");
                    }
                    return qa.update(qaId, req, memberId);
                });
    }

    @Bean
    McpTool deleteQaTool() {
        return new FunctionalTool("delete_qa", SCOPE_WRITE,
                "QA 를 지운다. 되돌릴 수 없고 댓글·변경 이력도 함께 사라진다. 사용자가 지우라고 한 QA 에만 쓴다.",
                object(List.of("qaId"), "qaId", integer("QA id")),
                (args, memberId) -> {
                    Long qaId = args.requireLong("qaId");
                    qa.delete(qaId);
                    return Map.of("deleted", true, "qaId", qaId);
                });
    }

    @Bean
    McpTool listQaHistoryTool() {
        return new FunctionalTool("list_qa_history", SCOPE_READ,
                "QA 의 변경 이력(필드 · 이전 값 · 새 값 · 바꾼 사람 · 시각), 최신부터. "
                        + "canRevert 가 true 인 항목은 revert_qa_history 로 되돌릴 수 있다(본인이 바꾼 것만).",
                object(List.of("qaId"), "qaId", integer("QA id")),
                (args, memberId) -> qa.history(args.requireLong("qaId"), memberId));
    }

    @Bean
    McpTool revertQaHistoryTool() {
        return new FunctionalTool("revert_qa_history", SCOPE_WRITE,
                "본인이 한 QA 변경 이력 한 건을 되돌려 그 필드를 이전 값으로 돌린다. 원래 이력은 '되돌림'으로 표시된다. "
                        + "historyId 는 list_qa_history 의 id 다.",
                object(List.of("qaId", "historyId"),
                        "qaId", integer("QA id"),
                        "historyId", integer("변경 이력 id")),
                (args, memberId) -> qa.revert(args.requireLong("qaId"), args.requireLong("historyId"), memberId));
    }

    @Bean
    McpTool qaDashboardStatsTool() {
        return new FunctionalTool("get_qa_dashboard_stats", SCOPE_READ,
                "QA 현황 집계(전체 · 상태별 · 긴급 등) — 웹 대시보드와 같은 숫자. mine=true 면 내가 테스터·담당자인 QA 만 센다.",
                object(List.of(), "mine", bool("내 QA 만 (기본 false)")),
                (args, memberId) -> qa.dashboardStats(args.optBool("mine", false) ? memberId : null));
    }

    /* ─────────────── 댓글 ─────────────── */

    @Bean
    McpTool updateCommentTool() {
        return new FunctionalTool("update_comment", SCOPE_WRITE,
                "본인이 쓴 댓글 본문을 고친다. 첨부 이미지는 그대로 둔다. commentId 는 list_comments 로 찾는다.",
                object(List.of("commentId", "content"),
                        "commentId", integer("댓글 id"),
                        "content", string("새 본문", COMMENT_MAX)),
                (args, memberId) -> comments.update(args.requireLong("commentId"),
                        new CommentDto.UpdateRequest(args.requireString("content", COMMENT_MAX), null), memberId));
    }

    @Bean
    McpTool deleteCommentTool() {
        return new FunctionalTool("delete_comment", SCOPE_WRITE,
                "본인이 쓴 댓글을 지운다. 되돌릴 수 없다. 사용자가 지우라고 한 댓글에만 쓴다.",
                object(List.of("commentId"), "commentId", integer("댓글 id")),
                (args, memberId) -> {
                    Long commentId = args.requireLong("commentId");
                    comments.delete(commentId, memberId);
                    return Map.of("deleted", true, "commentId", commentId);
                });
    }

    @Bean
    McpTool toggleCommentReactionTool() {
        return new FunctionalTool("toggle_comment_reaction", SCOPE_WRITE,
                "댓글에 이모지 반응을 단다. 이미 같은 반응을 달았으면 뗀다.",
                object(List.of("commentId", "emoji"),
                        "commentId", integer("댓글 id"),
                        "emoji", string("이모지 (예: 👍)", EMOJI_MAX)),
                (args, memberId) -> comments.toggleReaction(args.requireLong("commentId"),
                        args.requireString("emoji", EMOJI_MAX), memberId));
    }

    /** 멤버 칸: 없으면 null, 0 이면 0(해제), 그 외는 활성 멤버여야 한다. */
    private Long memberSlot(McpToolArgs args, String key) {
        Long id = args.optLong(key);
        if (id != null && id != 0 && members.findByIdAndDeletedAtIsNull(id).isEmpty()) {
            throw new McpToolException("멤버를 찾을 수 없습니다: id=" + id);
        }
        return id;
    }

    private static Long positive(Long id) {
        return id != null && id != 0 ? id : null;
    }

    private static Boolean isClear(Long id) {
        return id != null && id == 0 ? Boolean.TRUE : null;
    }
}
