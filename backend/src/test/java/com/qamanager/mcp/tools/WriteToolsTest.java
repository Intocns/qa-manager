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
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WriteToolsTest {

    private static final Long ME = 7L;

    private final QaItemService qaItemService = mock(QaItemService.class);
    private final QaCommentService commentService = mock(QaCommentService.class);
    private final TeamMemberRepository memberRepository = mock(TeamMemberRepository.class);
    private final CreateQaTool createQa = new CreateQaTool(qaItemService, memberRepository);
    private final AddCommentTool addComment = new AddCommentTool(commentService, memberRepository);

    private static McpToolArgs args(Object... kv) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return new McpToolArgs(map);
    }

    private void activeMember(Long id, String name) {
        TeamMember m = new TeamMember(name + id, "hash", name, "dev", null);
        ReflectionTestUtils.setField(m, "id", id);
        when(memberRepository.findByIdAndDeletedAtIsNull(id)).thenReturn(Optional.of(m));
    }

    private QaDto.CreateRequest captureCreate() {
        ArgumentCaptor<QaDto.CreateRequest> captor = ArgumentCaptor.forClass(QaDto.CreateRequest.class);
        verify(qaItemService).create(captor.capture(), eq(ME));
        return captor.getValue();
    }

    private CommentDto.CreateRequest captureComment(Long qaId) {
        ArgumentCaptor<CommentDto.CreateRequest> captor = ArgumentCaptor.forClass(CommentDto.CreateRequest.class);
        verify(commentService).create(eq(qaId), captor.capture(), eq(ME));
        return captor.getValue();
    }

    @Test
    void create_qa_는_테스터를_비워_현재_멤버가_되게_하고_기본_상태는_수정필요() {
        createQa.call(args("updateId", 5, "title", "제목", "priority", "high"), ME);

        QaDto.CreateRequest req = captureCreate();
        assertThat(req.updateId()).isEqualTo(5L);
        assertThat(req.title()).isEqualTo("제목");
        assertThat(req.status()).isEqualTo(QaStatus.NEEDS_FIX);
        assertThat(req.priority()).isEqualTo(QaPriority.HIGH);
        assertThat(req.testerId()).isNull();
        assertThat(req.images()).isNull();
        assertThat(req.createGithubIssue()).isFalse();
        assertThat(req.githubRepoOwner()).isNull();
        assertThat(req.githubRepoName()).isNull();
        assertThat(req.testCaseId()).isNull();
    }

    @Test
    void create_qa_는_testCaseId_를_넘긴다() {
        createQa.call(args("updateId", 5, "title", "제목", "testCaseId", 40), ME);

        assertThat(captureCreate().testCaseId()).isEqualTo(40L);
    }

    @Test
    void create_qa_는_담당자와_본문을_그대로_넘긴다() {
        activeMember(3L, "홍길동");
        createQa.call(args("updateId", 5, "title", "제목", "description", "본문", "category", "UI",
                "assignee1Id", 3, "createGithubIssue", true), ME);

        QaDto.CreateRequest req = captureCreate();
        assertThat(req.description()).isEqualTo("본문");
        assertThat(req.category()).isEqualTo("UI");
        assertThat(req.assignee1Id()).isEqualTo(3L);
        assertThat(req.createGithubIssue()).isTrue();
        assertThat(req.priority()).isEqualTo(QaPriority.MEDIUM);
    }

    @Test
    void create_qa_제목이_200자를_넘으면_서비스를_부르지_않고_오류() {
        assertThatThrownBy(() -> createQa.call(args("updateId", 5, "title", "가".repeat(201)), ME))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("200");
        verifyNoInteractions(qaItemService);
    }

    @Test
    void create_qa_설명이_4000자를_넘으면_오류() {
        assertThatThrownBy(() -> createQa.call(
                args("updateId", 5, "title", "제목", "description", "가".repeat(4001)), ME))
                .isInstanceOf(McpToolException.class);
        verifyNoInteractions(qaItemService);
    }

    @Test
    void create_qa_담당자가_없는_멤버면_오류() {
        activeMember(3L, "홍길동");
        assertThatThrownBy(() -> createQa.call(
                args("updateId", 5, "title", "제목", "assignee1Id", 3, "assignee2Id", 99), ME))
                .isInstanceOf(McpToolException.class)
                .hasMessage("멤버를 찾을 수 없습니다: id=99");
        verifyNoInteractions(qaItemService);
    }

    @Test
    void add_comment_는_멘션_id_를_그대로_서비스에_넘긴다() {
        activeMember(3L, "홍길동");
        addComment.call(args("qaId", 1, "content", "@홍길동 확인", "mentionMemberIds", List.of(3)), ME);

        CommentDto.CreateRequest req = captureComment(1L);
        assertThat(req.mentionedMemberIds()).containsExactly(3L);
        assertThat(req.content()).isEqualTo("@홍길동 확인");
        assertThat(req.parentId()).isNull();
        assertThat(req.images()).isNull();
    }

    @Test
    void add_comment_는_본문에_없는_멘션_이름만_앞에_붙인다() {
        activeMember(3L, "홍길동");
        activeMember(4L, "김철수");
        addComment.call(args("qaId", 1, "content", "@홍길동 확인 부탁", "mentionMemberIds", List.of(3, 4)), ME);

        CommentDto.CreateRequest req = captureComment(1L);
        assertThat(req.content()).isEqualTo("@김철수 @홍길동 확인 부탁");
        assertThat(req.mentionedMemberIds()).containsExactly(3L, 4L);
    }

    @Test
    void add_comment_는_여럿이_빠지면_입력_순서대로_붙인다() {
        activeMember(3L, "홍길동");
        activeMember(4L, "김철수");
        addComment.call(args("qaId", 1, "content", "확인 부탁", "mentionMemberIds", List.of(4, 3)), ME);

        assertThat(captureComment(1L).content()).isEqualTo("@김철수 @홍길동 확인 부탁");
    }

    @Test
    void add_comment_는_없는_멤버_id_가_하나라도_있으면_등록하지_않는다() {
        activeMember(3L, "홍길동");
        assertThatThrownBy(() -> addComment.call(
                args("qaId", 1, "content", "확인", "mentionMemberIds", List.of(3, 99)), ME))
                .isInstanceOf(McpToolException.class)
                .hasMessage("멤버를 찾을 수 없습니다: id=99");
        verifyNoInteractions(commentService);
    }

    @Test
    void add_comment_동명이인이어도_넘긴_id_는_바뀌지_않는다() {
        activeMember(3L, "홍길동");
        activeMember(9L, "홍길동");
        addComment.call(args("qaId", 1, "content", "@홍길동 봐주세요", "mentionMemberIds", List.of(9)), ME);

        CommentDto.CreateRequest req = captureComment(1L);
        assertThat(req.content()).isEqualTo("@홍길동 봐주세요");
        assertThat(req.mentionedMemberIds()).containsExactly(9L);
    }

    @Test
    void add_comment_는_더_긴_이름의_멘션을_짧은_이름의_멘션으로_보지_않는다() {
        activeMember(5L, "홍길");
        addComment.call(args("qaId", 1, "content", "@홍길동 확인", "mentionMemberIds", List.of(5)), ME);

        assertThat(captureComment(1L).content()).isEqualTo("@홍길 @홍길동 확인");
    }

    @Test
    void add_comment_는_이름_뒤가_끝_공백_문장부호면_이미_멘션된_것으로_본다() {
        activeMember(5L, "홍길");
        addComment.call(args("qaId", 1, "content", "확인 @홍길, 부탁 @홍길", "mentionMemberIds", List.of(5)), ME);
        assertThat(captureComment(1L).content()).isEqualTo("확인 @홍길, 부탁 @홍길");
    }

    @Test
    void add_comment_는_parentId_가_있으면_답글로_넘긴다() {
        addComment.call(args("qaId", 1, "content", "답글", "parentId", 55), ME);

        CommentDto.CreateRequest req = captureComment(1L);
        assertThat(req.parentId()).isEqualTo(55L);
        assertThat(req.mentionedMemberIds()).isEmpty();
    }

    @Test
    void add_comment_는_본문이_4000자를_넘거나_멘션이_20개를_넘으면_오류() {
        assertThatThrownBy(() -> addComment.call(args("qaId", 1, "content", "가".repeat(4001)), ME))
                .isInstanceOf(McpToolException.class);
        assertThatThrownBy(() -> addComment.call(args("qaId", 1, "content", "x",
                "mentionMemberIds", java.util.stream.LongStream.rangeClosed(1, 21).boxed().toList()), ME))
                .isInstanceOf(McpToolException.class);
        verifyNoInteractions(commentService);
    }

    @Test
    void 두_도구_모두_범위가_qa_write() {
        assertThat(createQa.scope()).isEqualTo("qa:write");
        assertThat(addComment.scope()).isEqualTo("qa:write");
        assertThat(createQa.name()).isEqualTo("create_qa");
        assertThat(addComment.name()).isEqualTo("add_comment");
    }
}
