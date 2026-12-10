package com.qamanager.testing;

import java.util.Locale;

/**
 * 테스트 케이스 중요도 (통합테스트 양식).
 * P0 오픈 필수 · 사업 영향 큼 / P1 사용자에게 충분히 노출 / P2 UI 확인 · 드문 기능.
 * QA 항목 우선순위(low~critical)와는 별개 어휘다 — 예전 값이 들어오면 P0~P2 로 바꿔 받는다.
 */
public final class TestPriority {
    public static final String DEFAULT = "P1";

    private TestPriority() {}

    /** @throws IllegalArgumentException 알 수 없는 값 */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) return DEFAULT;
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "p0", "critical", "high" -> "P0";
            case "p1", "medium" -> "P1";
            case "p2", "low" -> "P2";
            default -> throw new IllegalArgumentException(value);
        };
    }
}
