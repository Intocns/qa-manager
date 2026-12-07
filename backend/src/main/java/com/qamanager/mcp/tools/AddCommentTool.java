package com.qamanager.mcp.tools;

import com.qamanager.member.TeamMember;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.qa.comment.CommentDto;
import com.qamanager.qa.comment.QaCommentService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * add_comment — 댓글/답글 등록. 작성자는 호출한 멤버.
 * mentionMemberIds 의 멤버 이름이 본문에 없으면 웹 자동완성과 같은 형식(@이름 )으로 본문 앞에 붙인다.
 */
@Component
public class AddCommentTool implements McpTool {

    static final int CONTENT_MAX = 4000;
    static final int MENTION_MAX = 20;

    private final QaCommentService commentService;
    private final TeamMemberRepository memberRepository;

    public AddCommentTool(QaCommentService commentService, TeamMemberRepository memberRepository) {
        this.commentService = commentService;
        this.memberRepository = memberRepository;
    }

    @Override
    public String name() {
        return "add_comment";
    }

    @Override
    public String description() {
        return "QA 에 댓글을 단다(parentId 를 주면 그 댓글의 답글). 작성자는 연결한 본인이다. "
                + "멘션할 멤버는 list_members 로 id 를 확인해 mentionMemberIds 로 넘기면 인앱 알림이 가고, "
                + "본문에 @이름 이 없으면 앞에 자동으로 붙는다. 본문 4000자, 멘션 20명 이내.";
    }

    @Override
    public String scope() {
        return SCOPE_WRITE;
    }

    @Override
    public Map<String, Object> inputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("qaId", Map.of("type", "integer", "description", "QA id"));
        props.put("content", Map.of("type", "string", "maxLength", CONTENT_MAX, "description", "댓글 본문"));
        props.put("parentId", Map.of("type", "integer", "description", "답글일 때 부모 댓글 id"));
        props.put("mentionMemberIds", Map.of("type", "array", "maxItems", MENTION_MAX,
                "items", Map.of("type", "integer"), "description", "멘션할 멤버 id 목록"));
        return Map.of("type", "object", "properties", props, "required", List.of("qaId", "content"));
    }

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        Long qaId = args.requireLong("qaId");
        String content = args.requireString("content", CONTENT_MAX);
        Long parentId = args.optLong("parentId");
        List<Long> mentionIds = List.copyOf(new LinkedHashSet<>(args.optLongList("mentionMemberIds", MENTION_MAX)));

        // ① 전부 활성 멤버인지 먼저 확인 — 하나라도 아니면 등록하지 않는다.
        List<TeamMember> mentioned = new ArrayList<>(mentionIds.size());
        for (Long id : mentionIds) {
            mentioned.add(memberRepository.findByIdAndDeletedAtIsNull(id)
                    .orElseThrow(() -> new McpToolException("멤버를 찾을 수 없습니다: id=" + id)));
        }

        // ② 본문에 @이름 이 없는 멤버만 입력 순서대로 앞에 붙인다(웹: "@이름 ").
        StringBuilder prefix = new StringBuilder();
        for (TeamMember member : mentioned) {
            String tag = "@" + member.getName();
            if (!isMentioned(content, tag)) {
                prefix.append(tag).append(' ');
            }
        }
        String finalContent = prefix + content;
        if (finalContent.length() > CONTENT_MAX) {
            throw new McpToolException("멘션을 포함한 content 가 " + CONTENT_MAX + "자를 넘습니다.");
        }

        return commentService.create(qaId, new CommentDto.CreateRequest(parentId, finalContent, null, mentionIds), memberId);
    }

    /**
     * 본문에 tag(@이름)가 이름 경계에서 끝나는 형태로 있는지. 뒤가 글 끝·공백·문장부호(글자·숫자가 아닌 문자)여야 한다
     * — "@홍길동" 이 "@홍길" 멘션으로 잘못 읽히지 않게.
     */
    static boolean isMentioned(String content, String tag) {
        for (int i = content.indexOf(tag); i >= 0; i = content.indexOf(tag, i + 1)) {
            int end = i + tag.length();
            if (end == content.length() || !Character.isLetterOrDigit(content.codePointAt(end))) {
                return true;
            }
        }
        return false;
    }
}
