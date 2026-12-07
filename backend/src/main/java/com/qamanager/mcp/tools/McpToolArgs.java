package com.qamanager.mcp.tools;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 도구 인자(JSON 객체) 래퍼. 형식·범위가 맞지 않으면 어느 인자가 왜 틀렸는지 담은 {@link McpToolException} 을 던진다.
 *
 * - 숫자는 JSON 숫자와 숫자 문자열("12") 모두 받는다. 소수(1.5)·long 범위 밖은 거부한다.
 * - 선택 문자열이 공백뿐이면 없는 것으로 본다.
 */
public final class McpToolArgs {

    private static final BigDecimal LONG_MIN = BigDecimal.valueOf(Long.MIN_VALUE);
    private static final BigDecimal LONG_MAX = BigDecimal.valueOf(Long.MAX_VALUE);

    private final Map<String, Object> values;

    public McpToolArgs(Map<String, Object> values) {
        this.values = values == null ? Map.of() : values;
    }

    public String requireString(String key, int maxLen) {
        String value = optString(key, maxLen);
        if (value == null) {
            throw new McpToolException(key + " 은(는) 필수입니다.");
        }
        return value;
    }

    /** 앞뒤 공백을 뗀 값. 없거나 공백뿐이면 null. */
    public String optString(String key, int maxLen) {
        Object raw = values.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String s)) {
            throw new McpToolException(key + " 은(는) 문자열이어야 합니다.");
        }
        String trimmed = s.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLen) {
            throw new McpToolException(key + " 은(는) " + maxLen + "자 이하여야 합니다.");
        }
        return trimmed;
    }

    public Long requireLong(String key) {
        Long value = optLong(key);
        if (value == null) {
            throw new McpToolException(key + " 은(는) 필수입니다.");
        }
        return value;
    }

    public Long optLong(String key) {
        Object raw = values.get(key);
        if (raw == null || (raw instanceof String s && s.isBlank())) {
            return null;
        }
        return toLong(key, raw);
    }

    public int optInt(String key, int def, int min, int max) {
        Long value = optLong(key);
        if (value == null) {
            return def;
        }
        if (value < min || value > max) {
            throw new McpToolException(key + " 은(는) " + min + " 이상 " + max + " 이하여야 합니다.");
        }
        return value.intValue();
    }

    public boolean optBool(String key, boolean def) {
        Object raw = values.get(key);
        if (raw == null) {
            return def;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        if (raw instanceof String s) {
            if (s.trim().equalsIgnoreCase("true")) return true;
            if (s.trim().equalsIgnoreCase("false")) return false;
        }
        throw new McpToolException(key + " 은(는) true 또는 false 여야 합니다.");
    }

    /** 정수 목록. 없으면 빈 목록. */
    public List<Long> optLongList(String key, int maxSize) {
        Object raw = values.get(key);
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new McpToolException(key + " 은(는) 정수 배열이어야 합니다.");
        }
        if (list.size() > maxSize) {
            throw new McpToolException(key + " 은(는) 최대 " + maxSize + "개까지 넣을 수 있습니다.");
        }
        List<Long> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item == null) {
                throw new McpToolException(key + " 에 빈 값이 있습니다.");
            }
            result.add(toLong(key, item));
        }
        return List.copyOf(result);
    }

    /** 인자가 (null 이 아닌 값으로) 들어왔는지. */
    public boolean has(String key) {
        return values.get(key) != null;
    }

    /** JSON 객체 인자. 없으면 null. */
    public McpToolArgs optObject(String key) {
        Object raw = values.get(key);
        if (raw == null) {
            return null;
        }
        return new McpToolArgs(asObject(key, raw));
    }

    /** JSON 객체 배열 인자. 없으면 null (빈 배열과 구분한다). */
    public List<McpToolArgs> optObjectList(String key, int maxSize) {
        Object raw = values.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof List<?> list)) {
            throw new McpToolException(key + " 은(는) 객체 배열이어야 합니다.");
        }
        if (list.size() > maxSize) {
            throw new McpToolException(key + " 은(는) 최대 " + maxSize + "개까지 넣을 수 있습니다.");
        }
        List<McpToolArgs> result = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            result.add(new McpToolArgs(asObject(key + "[" + i + "]", list.get(i))));
        }
        return List.copyOf(result);
    }

    /** 허용 값만 받는 문자열 배열. 없으면 빈 목록. 중복은 제거한다. */
    public List<String> optStringList(String key, List<String> allowed) {
        Object raw = values.get(key);
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new McpToolException(key + " 은(는) 문자열 배열이어야 합니다.");
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String s) || !allowed.contains(s)) {
                throw new McpToolException(key + " 값이 올바르지 않습니다. 허용 값: " + String.join(", ", allowed));
            }
            if (!result.contains(s)) {
                result.add(s);
            }
        }
        return List.copyOf(result);
    }

    /** 허용 값 중 하나인 문자열. 없으면 null. */
    public String optOneOf(String key, List<String> allowed) {
        String value = optString(key, 100);
        if (value != null && !allowed.contains(value)) {
            throw new McpToolException(key + " 값이 올바르지 않습니다. 허용 값: " + String.join(", ", allowed));
        }
        return value;
    }

    /** 유한한 실수. 없으면 null. */
    public Double optDouble(String key) {
        Object raw = values.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number n && Double.isFinite(n.doubleValue())) {
            return n.doubleValue();
        }
        throw new McpToolException(key + " 은(는) 숫자여야 합니다.");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(String key, Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new McpToolException(key + " 은(는) 객체여야 합니다.");
        }
        for (Object k : map.keySet()) {
            if (!(k instanceof String)) {
                throw new McpToolException(key + " 은(는) 객체여야 합니다.");
            }
        }
        return (Map<String, Object>) map;
    }

    /**
     * 코드 문자열을 열거값으로. 없으면 null, 허용되지 않은 값이면 허용 값 목록을 알려준다.
     * fromCode 는 모르는 코드에 IllegalArgumentException 을 던지는 기존 enum 팩토리(QaStatus::from 등).
     */
    public <E extends Enum<E>> E optEnumByCode(String key, Function<String, E> fromCode, List<String> allowed) {
        String code = optString(key, 100);
        if (code == null) {
            return null;
        }
        if (allowed.contains(code)) {
            try {
                return fromCode.apply(code);
            } catch (IllegalArgumentException ignored) {
                // 아래 공통 오류로
            }
        }
        throw new McpToolException(key + " 값이 올바르지 않습니다. 허용 값: " + String.join(", ", allowed));
    }

    private static long toLong(String key, Object raw) {
        BigDecimal number;
        try {
            number = switch (raw) {
                case Integer i -> BigDecimal.valueOf(i);
                case Long l -> BigDecimal.valueOf(l);
                case Short s -> BigDecimal.valueOf(s);
                case Byte b -> BigDecimal.valueOf(b);
                case Number n -> new BigDecimal(n.toString()); // Double·Float·BigInteger·BigDecimal
                case String s -> new BigDecimal(s.trim());
                default -> throw new McpToolException(key + " 은(는) 정수여야 합니다.");
            };
        } catch (NumberFormatException e) { // "abc", NaN, Infinity
            throw new McpToolException(key + " 은(는) 정수여야 합니다.");
        }
        if (number.signum() != 0 && number.stripTrailingZeros().scale() > 0) {
            throw new McpToolException(key + " 은(는) 정수여야 합니다.");
        }
        if (number.compareTo(LONG_MIN) < 0 || number.compareTo(LONG_MAX) > 0) {
            throw new McpToolException(key + " 은(는) 허용 범위를 벗어났습니다.");
        }
        return number.longValue();
    }
}
