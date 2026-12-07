package com.qamanager.mcp.tools;

import com.qamanager.member.MemberService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** list_members — 활성 멤버 id·이름·username (담당자 지정·멘션용). */
@Component
public class ListMembersTool implements McpTool {

    public record Member(Long id, String name, String username) {}

    private final MemberService memberService;

    public ListMembersTool(MemberService memberService) {
        this.memberService = memberService;
    }

    @Override
    public String name() {
        return "list_members";
    }

    @Override
    public String description() {
        return "활성 멤버의 id·이름·username 을 가져온다. 담당자를 지정하거나 멘션하기 전에 이 도구로 멤버 id 를 찾는다. "
                + "query 를 주면 이름 또는 username 에 그 문자열이 들어간 멤버만 돌려준다(대소문자 무시).";
    }

    @Override
    public String scope() {
        return SCOPE_READ;
    }

    @Override
    public Map<String, Object> inputSchema() {
        return Map.of("type", "object", "properties", Map.of(
                "query", Map.of("type", "string", "maxLength", 100, "description", "이름·username 부분 일치")));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        String query = args.optString("query", 100);
        String needle = query == null ? null : query.toLowerCase(Locale.ROOT);
        return memberService.list().stream()
                .filter(m -> needle == null || contains(m.name(), needle) || contains(m.username(), needle))
                .map(m -> new Member(m.id(), m.name(), m.username()))
                .toList();
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }
}
