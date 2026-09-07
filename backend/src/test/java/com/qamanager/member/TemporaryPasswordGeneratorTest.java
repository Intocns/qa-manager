package com.qamanager.member;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TemporaryPasswordGeneratorTest {

    private final TemporaryPasswordGenerator generator = new TemporaryPasswordGenerator();

    @Test
    void 길이와_허용_문자만_쓴다() {
        for (int i = 0; i < 200; i++) {
            String pw = generator.generate();
            assertThat(pw).hasSize(TemporaryPasswordGenerator.LENGTH);
            for (char c : pw.toCharArray()) {
                assertThat(TemporaryPasswordGenerator.ALPHABET.indexOf(c)).as("char %s", c).isGreaterThanOrEqualTo(0);
            }
            // 헷갈리는 글자는 뺀다
            assertThat(pw).doesNotContain("0", "O", "1", "l", "I");
        }
    }

    @Test
    void 매번_다른_값을_만든다() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 100; i++) seen.add(generator.generate());
        assertThat(seen).hasSize(100);
    }
}
