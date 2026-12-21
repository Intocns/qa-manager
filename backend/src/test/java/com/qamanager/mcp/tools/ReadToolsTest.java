package com.qamanager.mcp.tools;

import com.qamanager.mcp.McpProperties;
import com.qamanager.member.AccountRole;
import com.qamanager.member.MemberDto;
import com.qamanager.member.MemberService;
import com.qamanager.project.ProjectService;
import com.qamanager.project.ProjectStatus;
import com.qamanager.qa.item.QaDto;
import com.qamanager.qa.item.QaItemService;
import com.qamanager.search.SearchDocument;
import com.qamanager.search.SearchDto;
import com.qamanager.search.SearchService;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReadToolsTest {

    private static final Long ME = 7L;

    private final QaItemService qaItemService = mock(QaItemService.class);
    private final MemberService memberService = mock(MemberService.class);
    private final SearchService searchService = mock(SearchService.class);
    private final ProjectService projectService = mock(ProjectService.class);
    private final McpProperties properties = new McpProperties(true, "http://localhost:8080",
            "https://qa.example.com/", List.of("claude.ai"), 30, 90);

    private static McpToolArgs args(Object... kv) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return new McpToolArgs(map);
    }

    private static MemberDto.Response member(Long id, String username, String name) {
        return new MemberDto.Response(id, username, name, username + "@example.com", "dev",
                AccountRole.MEMBER, null, false, false);
    }

    @Test
    void search_qa_는_mine_이면_pageMine_을_현재_멤버로_부른다() {
        new SearchQaTool(qaItemService).call(
                args("mine", true, "projectId", 3, "status", "needs_fix", "priority", "high", "page", 2), ME);

        verify(qaItemService).pageMine(3L, null, "needs_fix", "high", ME, 2, 20);
        verify(qaItemService, never()).page(any(), any(), any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void search_qa_는_testCaseId_가_있으면_그_TC_의_QA_를_페이지_없이_돌려준다() {
        when(qaItemService.list(3L, null, null, null, null, null, 40L)).thenReturn(List.of());

        Object result = new SearchQaTool(qaItemService).call(args("projectId", 3, "testCaseId", 40, "mine", true), ME);

        assertThat(result).isInstanceOf(com.qamanager.qa.item.QaDto.PageResponse.class);
        verify(qaItemService, never()).pageMine(any(), any(), any(), any(), anyLong(), anyInt(), anyInt());
        verify(qaItemService, never()).page(any(), any(), any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void search_qa_는_page_크기_20_으로_부른다() {
        new SearchQaTool(qaItemService).call(args("updateId", "5"), ME);

        verify(qaItemService).page(null, 5L, null, null, null, null, 0, 20);
        verify(qaItemService, never()).pageMine(any(), any(), any(), any(), anyLong(), anyInt(), anyInt());
    }

    @Test
    void search_qa_는_page_가_음수면_오류() {
        assertThatThrownBy(() -> new SearchQaTool(qaItemService).call(args("page", -1), ME))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("page");
        verifyNoInteractions(qaItemService);
    }

    @Test
    void search_qa_는_없는_상태값이면_허용_값을_알려준다() {
        assertThatThrownBy(() -> new SearchQaTool(qaItemService).call(args("status", "NEEDS_FIX"), ME))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("needs_fix");
        verifyNoInteractions(qaItemService);
    }

    @Test
    void list_projects_는_상태_코드를_열거값으로_넘긴다() {
        new ListProjectsTool(projectService).call(args("status", "paused"), ME);

        verify(projectService).list(ME, ProjectStatus.PAUSED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void list_members_는_query_로_이름과_username_을_걸러낸다() {
        when(memberService.list()).thenReturn(List.of(
                member(1L, "kimdev", "김개발"),
                member(2L, "parkqa", "박테스트"),
                member(3L, "KIMQA", "이큐에이")));

        List<ListMembersTool.Member> found = (List<ListMembersTool.Member>)
                new ListMembersTool(memberService).call(args("query", "kim"), ME);
        List<ListMembersTool.Member> byName = (List<ListMembersTool.Member>)
                new ListMembersTool(memberService).call(args("query", "테스트"), ME);
        List<ListMembersTool.Member> all = (List<ListMembersTool.Member>)
                new ListMembersTool(memberService).call(args(), ME);

        assertThat(found).extracting(ListMembersTool.Member::id).containsExactly(1L, 3L);
        assertThat(byName).containsExactly(new ListMembersTool.Member(2L, "박테스트", "parkqa"));
        assertThat(all).hasSize(3);
    }

    @Test
    @SuppressWarnings("unchecked")
    void get_qa_는_웹_주소를_포함한다() {
        QaDto.Response qa = mock(QaDto.Response.class);
        when(qaItemService.get(42L)).thenReturn(qa);

        Map<String, Object> result = (Map<String, Object>)
                new GetQaTool(qaItemService, properties).call(args("qaId", 42), ME);

        assertThat(result).containsEntry("qa", qa)
                .containsEntry("url", "https://qa.example.com/qa/42");
    }

    @Test
    void find_qa_by_text_는_QA_와_댓글_타입만_검색한다() {
        when(searchService.search(anyString(), any(), any(), anyInt(), anyInt())).thenReturn(
                new SearchDto.Response("로그인", 2, Map.of(), List.of(
                        new SearchDto.Item(SearchDocument.TYPE_QA, 9L, "로그인 실패", "…로그인…", 1L, "앱",
                                2L, 9L, "needs_fix", "2026-12-07 10:00"),
                        new SearchDto.Item(SearchDocument.TYPE_COMMENT, 30L, "#9 로그인 실패", "…다시 로그인…",
                                1L, "앱", 2L, 9L, "needs_fix", "2026-12-07 10:00")),
                        1, 20));

        Object result = new FindQaByTextTool(searchService).call(args("keyword", " 로그인 ", "page", 1), ME);

        verify(searchService).search(eq("로그인"),
                eq(List.of(SearchDocument.TYPE_QA, SearchDocument.TYPE_COMMENT)), isNull(), eq(1), eq(20));
        assertThat(result).isInstanceOf(FindQaByTextTool.Result.class);
        FindQaByTextTool.Result r = (FindQaByTextTool.Result) result;
        assertThat(r.total()).isEqualTo(2);
        assertThat(r.items()).extracting(FindQaByTextTool.Hit::qaId).containsExactly(9L, 9L);
        assertThat(r.items()).extracting(FindQaByTextTool.Hit::type).containsExactly("qa", "comment");
    }

    @Test
    void find_qa_by_text_는_QA_id_가_없는_댓글_결과에_댓글_id_를_qaId_로_주지_않는다() {
        when(searchService.search(anyString(), any(), any(), anyInt(), anyInt())).thenReturn(
                new SearchDto.Response("로그인", 2, Map.of(), List.of(
                        new SearchDto.Item(SearchDocument.TYPE_QA, 9L, "로그인 실패", "…", 1L, "앱",
                                2L, null, "needs_fix", "2026-12-07 10:00"),
                        new SearchDto.Item(SearchDocument.TYPE_COMMENT, 30L, "댓글", "…",
                                1L, "앱", 2L, null, "needs_fix", "2026-12-07 10:00")),
                        0, 20));

        FindQaByTextTool.Result r = (FindQaByTextTool.Result)
                new FindQaByTextTool(searchService).call(args("keyword", "로그인"), ME);

        assertThat(r.items()).extracting(FindQaByTextTool.Hit::qaId).containsExactly(9L, null);
    }

    @Test
    void find_qa_by_text_는_keyword_가_없으면_오류() {
        assertThatThrownBy(() -> new FindQaByTextTool(searchService).call(args(), ME))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("keyword");
        verifyNoInteractions(searchService);
    }
}
