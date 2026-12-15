package com.qamanager.search;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownTextTest {

    @Test
    void 서식_기호를_걷어내고_글자만_남긴다() {
        assertThat(MarkdownText.toPlain("## 결제 개선\n\n- **결제(PG)**를 *교체*\n- [x] ~~구버전~~ `v1` 제거\n\n> [문서](https://a.com/x_(1)) 참고"))
            .isEqualTo("결제 개선\n\n결제(PG)를 교체\n구버전 v1 제거\n\n문서 참고");
    }

    @Test
    void 편집기가_이스케이프한_글자는_원래대로_되돌린다() {
        assertThat(MarkdownText.toPlain("snake\\_case \\*별표\\* &lt;token&gt; a &amp;&amp; b")).isEqualTo("snake_case *별표* <token> a && b");
    }

    @Test
    void 표_구분선과_코드_울타리는_빼고_코드는_남긴다() {
        assertThat(MarkdownText.toPlain("| a | b |\n| --- | --- |\n| 1 | 2 |\n\n```js\nlet x = 1\n```")).isEqualTo("| a | b |\n| 1 | 2 |\n\nlet x = 1");
    }

    @Test
    void 서식이_없는_기존_설명은_그대로_둔다() {
        assertThat(MarkdownText.toPlain("기존 PG사 연동 방식 개선 및 신규 간편결제 수단 추가.")).isEqualTo("기존 PG사 연동 방식 개선 및 신규 간편결제 수단 추가.");
        assertThat(MarkdownText.toPlain("snake_case (v1.2) 1. 항목\n둘째 줄")).isEqualTo("snake_case (v1.2) 1. 항목\n둘째 줄");
        assertThat(MarkdownText.toPlain(null)).isNull();
    }
}
