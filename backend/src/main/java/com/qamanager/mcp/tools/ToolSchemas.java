package com.qamanager.mcp.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 도구 입력 JSON Schema 를 짧게 쓰기 위한 도우미. */
final class ToolSchemas {

    private ToolSchemas() {}

    static Map<String, Object> integer(String description) {
        return Map.of("type", "integer", "description", description);
    }

    static Map<String, Object> bool(String description) {
        return Map.of("type", "boolean", "description", description);
    }

    static Map<String, Object> string(String description, int maxLength) {
        return Map.of("type", "string", "maxLength", maxLength, "description", description);
    }

    static Map<String, Object> oneOf(String description, List<String> values) {
        return Map.of("type", "string", "enum", values, "description", description);
    }

    static Map<String, Object> array(String description, Map<String, Object> items) {
        return Map.of("type", "array", "items", items, "description", description);
    }

    /** kv 는 이름, 스키마, 이름, 스키마 … 순서. */
    static Map<String, Object> object(List<String> required, Object... kv) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            props.put((String) kv[i], kv[i + 1]);
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        schema.put("required", required);
        return schema;
    }
}
