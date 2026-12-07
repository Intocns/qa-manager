package com.qamanager.mcp.tools;

import com.qamanager.qa.shared.QaStatus;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpToolArgsTest {

    private static McpToolArgs args(Object... kv) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return new McpToolArgs(map);
    }

    @Test
    void 필수_문자열이_없거나_공백이면_어느_인자인지_알려준다() {
        assertThatThrownBy(() -> args().requireString("title", 200))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("title");
        assertThatThrownBy(() -> args("title", "   ").requireString("title", 200))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("title");
        assertThatThrownBy(() -> args("title", 3).requireString("title", 200))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("title");
        assertThat(args("title", " 제목 ").requireString("title", 200)).isEqualTo("제목");
    }

    @Test
    void 길이_제한을_넘으면_제한값을_알려준다() {
        assertThatThrownBy(() -> args("title", "a".repeat(201)).requireString("title", 200))
                .isInstanceOf(McpToolException.class)
                .hasMessage("title 은(는) 200자 이하여야 합니다.");
        assertThatThrownBy(() -> args("query", "a".repeat(11)).optString("query", 10))
                .isInstanceOf(McpToolException.class)
                .hasMessage("query 은(는) 10자 이하여야 합니다.");
        assertThat(args().optString("query", 10)).isNull();
        assertThat(args("query", "  ").optString("query", 10)).isNull();
    }

    @Test
    void 숫자가_문자열로_와도_읽고_숫자가_아니면_오류() {
        assertThat(args("qaId", "12").requireLong("qaId")).isEqualTo(12L);
        assertThat(args("qaId", 12).requireLong("qaId")).isEqualTo(12L);
        assertThat(args("qaId", 12.0).requireLong("qaId")).isEqualTo(12L);
        assertThat(args().optLong("qaId")).isNull();
        assertThatThrownBy(() -> args("qaId", "abc").requireLong("qaId"))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("qaId");
        assertThatThrownBy(() -> args().requireLong("qaId"))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("qaId");
    }

    @Test
    void 정수가_아니거나_long_범위를_벗어나면_오류() {
        assertThatThrownBy(() -> args("qaId", 1.5).requireLong("qaId"))
                .isInstanceOf(McpToolException.class)
                .hasMessage("qaId 은(는) 정수여야 합니다.");
        assertThatThrownBy(() -> args("qaId", "1.5").requireLong("qaId"))
                .isInstanceOf(McpToolException.class)
                .hasMessage("qaId 은(는) 정수여야 합니다.");
        assertThatThrownBy(() -> args("qaId", new BigInteger("99999999999999999999")).requireLong("qaId"))
                .isInstanceOf(McpToolException.class)
                .hasMessage("qaId 은(는) 허용 범위를 벗어났습니다.");
        assertThatThrownBy(() -> args("qaId", 1e30).requireLong("qaId"))
                .isInstanceOf(McpToolException.class)
                .hasMessage("qaId 은(는) 허용 범위를 벗어났습니다.");
        assertThatThrownBy(() -> args("qaId", Double.NaN).requireLong("qaId"))
                .isInstanceOf(McpToolException.class)
                .hasMessage("qaId 은(는) 정수여야 합니다.");
    }

    @Test
    void 정수는_범위를_벗어나면_오류() {
        assertThatThrownBy(() -> args("page", -1).optInt("page", 0, 0, 10000))
                .isInstanceOf(McpToolException.class)
                .hasMessage("page 은(는) 0 이상 10000 이하여야 합니다.");
        assertThat(args().optInt("page", 0, 0, 10000)).isZero();
        assertThat(args("page", "3").optInt("page", 0, 0, 10000)).isEqualTo(3);
    }

    @Test
    void 불리언은_true_false_만_받는다() {
        assertThat(args().optBool("mine", false)).isFalse();
        assertThat(args("mine", true).optBool("mine", false)).isTrue();
        assertThat(args("mine", "true").optBool("mine", false)).isTrue();
        assertThatThrownBy(() -> args("mine", "yes").optBool("mine", false))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("mine");
    }

    @Test
    void 정수_목록은_크기와_원소를_검사한다() {
        assertThat(args("ids", List.of(1, "2")).optLongList("ids", 3)).containsExactly(1L, 2L);
        assertThat(args().optLongList("ids", 3)).isEmpty();
        assertThatThrownBy(() -> args("ids", List.of(1, 2, 3, 4)).optLongList("ids", 3))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("3");
        assertThatThrownBy(() -> args("ids", "1,2").optLongList("ids", 3))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("ids");
        assertThatThrownBy(() -> args("ids", List.of(1.5)).optLongList("ids", 3))
                .isInstanceOf(McpToolException.class)
                .hasMessageContaining("ids");
    }

    @Test
    void 없는_열거값이면_허용_값_목록을_알려준다() {
        List<String> allowed = List.of("needs_fix", "in_progress", "fix_done", "confirmed", "on_hold", "needs_recheck");
        assertThat(args("status", "fix_done").optEnumByCode("status", QaStatus::from, allowed))
                .isEqualTo(QaStatus.FIX_DONE);
        assertThat(args().optEnumByCode("status", QaStatus::from, allowed)).isNull();
        assertThatThrownBy(() -> args("status", "done").optEnumByCode("status", QaStatus::from, allowed))
                .isInstanceOf(McpToolException.class)
                .hasMessage("status 값이 올바르지 않습니다. 허용 값: "
                        + "needs_fix, in_progress, fix_done, confirmed, on_hold, needs_recheck");
    }
}
