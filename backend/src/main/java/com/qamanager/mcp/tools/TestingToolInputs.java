package com.qamanager.mcp.tools;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 테스트 도구의 입력(스텝·플로우 그래프)을 검증해 화면이 쓰는 JSON 형식으로 만든다.
 *
 * 스텝·그래프 스키마는 프론트가 소유하고 백엔드는 통째로 저장하므로, AI 가 보낸 값이 화면을 깨뜨리지 않게 여기서 형식을 고정한다.
 * 이미지(image)는 받지 않는다 — 화면에서 올린 파일 주소만 쓰는 값이라 임의 주소가 들어가면 안 된다.
 */
final class TestingToolInputs {

    static final int MAX_STEPS = 50;
    static final int STEP_TEXT_MAX = 1000;
    static final int MAX_NODES = 200;
    static final int MAX_EDGES = 400;
    static final int NODE_ID_MAX = 64;
    static final int NODE_LABEL_MAX = 200;
    static final int EDGE_LABEL_MAX = 100;
    static final List<String> NODE_TYPES = List.of("start", "end", "screen", "action", "decision");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final int LAYOUT_X0 = 80;
    private static final int LAYOUT_Y0 = 80;
    private static final int LAYOUT_DX = 220;
    private static final int LAYOUT_DY = 120;

    private TestingToolInputs() {}

    static Map<String, Object> stepsSchema(String description) {
        return ToolSchemas.array(description, ToolSchemas.object(List.of("action"),
                "action", ToolSchemas.string("수행할 동작", STEP_TEXT_MAX),
                "expected", ToolSchemas.string("기대 결과", STEP_TEXT_MAX)));
    }

    static Map<String, Object> graphSchema() {
        Map<String, Object> node = ToolSchemas.object(List.of("id", "type"),
                "id", ToolSchemas.string("노드 id (그래프 안에서 유일)", NODE_ID_MAX),
                "type", ToolSchemas.oneOf("노드 종류", NODE_TYPES),
                "label", ToolSchemas.string("노드 이름(화면·동작·분기 질문)", NODE_LABEL_MAX),
                "expected", ToolSchemas.string("확인 포인트(기대 결과)", STEP_TEXT_MAX),
                "position", ToolSchemas.object(List.of("x", "y"),
                        "x", Map.of("type", "number"), "y", Map.of("type", "number")));
        Map<String, Object> edge = ToolSchemas.object(List.of("source", "target"),
                "source", ToolSchemas.string("출발 노드 id", NODE_ID_MAX),
                "target", ToolSchemas.string("도착 노드 id", NODE_ID_MAX),
                "label", ToolSchemas.string("분기 조건(예/아니오 등)", EDGE_LABEL_MAX));
        Map<String, Object> schema = new LinkedHashMap<>(ToolSchemas.object(List.of("nodes", "edges"),
                "nodes", ToolSchemas.array("노드 목록", node),
                "edges", ToolSchemas.array("연결선 목록", edge)));
        schema.put("description", "플로우 그래프 전체. 보낸 내용으로 통째로 바뀐다. start 와 end 노드가 하나 이상 있어야 하고, "
                + "position 을 빼면 왼쪽에서 오른쪽으로 자동 배치한다.");
        return schema;
    }

    /** steps 인자를 [{action, expected}] 로. 없으면 null. */
    static JsonNode steps(McpToolArgs args, String key) {
        List<McpToolArgs> raw = args.optObjectList(key, MAX_STEPS);
        if (raw == null) {
            return null;
        }
        List<Map<String, Object>> steps = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            McpToolArgs step = raw.get(i);
            String at = key + "[" + i + "].";
            String action = prefixed(at, () -> step.requireString("action", STEP_TEXT_MAX));
            String expected = prefixed(at, () -> step.optString("expected", STEP_TEXT_MAX));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("action", action);
            out.put("expected", expected == null ? "" : expected);
            steps.add(out);
        }
        return MAPPER.valueToTree(steps);
    }

    static JsonNode requireSteps(McpToolArgs args, String key) {
        JsonNode steps = steps(args, key);
        if (steps == null || steps.isEmpty()) {
            throw new McpToolException(key + " 은(는) 필수이고 스텝이 하나 이상 있어야 합니다.");
        }
        return steps;
    }

    /**
     * graph 인자를 화면 형식의 그래프로. 없으면 null.
     *
     * @param existing 지금 저장된 그래프(없으면 null). id 가 같은 노드의 이미지를 이어받는다.
     */
    static JsonNode graph(McpToolArgs args, String key, JsonNode existing) {
        McpToolArgs graph = args.optObject(key);
        if (graph == null) {
            return null;
        }
        List<McpToolArgs> rawNodes = graph.optObjectList("nodes", MAX_NODES);
        List<McpToolArgs> rawEdges = graph.optObjectList("edges", MAX_EDGES);
        if (rawNodes == null || rawEdges == null) {
            throw new McpToolException(key + " 에는 nodes 와 edges 배열이 모두 있어야 합니다.");
        }

        Map<String, String> existingImages = imagesById(existing);
        Map<String, Map<String, Object>> nodes = new LinkedHashMap<>();
        List<String> unplaced = new ArrayList<>();
        boolean hasStart = false;
        boolean hasEnd = false;
        for (int i = 0; i < rawNodes.size(); i++) {
            McpToolArgs n = rawNodes.get(i);
            String at = key + ".nodes[" + i + "].";
            String id = prefixed(at, () -> n.requireString("id", NODE_ID_MAX));
            String type = prefixed(at, () -> n.optOneOf("type", NODE_TYPES));
            if (type == null) {
                throw new McpToolException(at + "type 은(는) 필수입니다. 허용 값: " + String.join(", ", NODE_TYPES));
            }
            if (nodes.containsKey(id)) {
                throw new McpToolException(key + " 에 같은 노드 id 가 두 번 있습니다: " + id);
            }
            String label = prefixed(at, () -> n.optString("label", NODE_LABEL_MAX));
            if (label == null) {
                label = switch (type) {
                    case "start" -> "시작";
                    case "end" -> "종료";
                    default -> throw new McpToolException(at + "label 은(는) 필수입니다.");
                };
            }
            String expected = prefixed(at, () -> n.optString("expected", STEP_TEXT_MAX));
            hasStart |= type.equals("start");
            hasEnd |= type.equals("end");

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", id);
            out.put("type", type);
            out.put("label", label);
            if (expected != null) {
                out.put("expected", expected);
            }
            if (existingImages.containsKey(id)) {
                out.put("image", existingImages.get(id));
            }
            McpToolArgs position = prefixed(at, () -> n.optObject("position"));
            Double x = position == null ? null : prefixed(at + "position.", () -> position.optDouble("x"));
            Double y = position == null ? null : prefixed(at + "position.", () -> position.optDouble("y"));
            if (x != null && y != null) {
                out.put("position", Map.of("x", Math.round(x), "y", Math.round(y)));
            } else {
                unplaced.add(id);
            }
            nodes.put(id, out);
        }
        if (!nodes.isEmpty() && !(hasStart && hasEnd)) {
            throw new McpToolException(key + " 에는 start 노드와 end 노드가 하나 이상 있어야 합니다.");
        }

        List<Map<String, Object>> edges = new ArrayList<>(rawEdges.size());
        for (int i = 0; i < rawEdges.size(); i++) {
            McpToolArgs e = rawEdges.get(i);
            String at = key + ".edges[" + i + "].";
            String source = prefixed(at, () -> e.requireString("source", NODE_ID_MAX));
            String target = prefixed(at, () -> e.requireString("target", NODE_ID_MAX));
            if (!nodes.containsKey(source) || !nodes.containsKey(target)) {
                throw new McpToolException(at + "source/target 이 nodes 에 없는 id 입니다: " + source + " → " + target);
            }
            String label = prefixed(at, () -> e.optString("label", EDGE_LABEL_MAX));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", "e" + (i + 1));
            out.put("source", source);
            out.put("target", target);
            if (label != null) {
                out.put("label", label);
            }
            edges.add(out);
        }

        if (!unplaced.isEmpty()) {
            layout(nodes, edges);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodes", new ArrayList<>(nodes.values()));
        result.put("edges", edges);
        return MAPPER.valueToTree(result);
    }

    /** 좌표가 빠진 노드가 하나라도 있으면 전체를 다시 놓는다: 시작에서의 거리(열) × 같은 열 안 순서(행). */
    private static void layout(Map<String, Map<String, Object>> nodes, List<Map<String, Object>> edges) {
        Map<String, List<String>> next = new HashMap<>();
        Map<String, Integer> incoming = new HashMap<>();
        for (Map<String, Object> e : edges) {
            next.computeIfAbsent((String) e.get("source"), k -> new ArrayList<>()).add((String) e.get("target"));
            incoming.merge((String) e.get("target"), 1, Integer::sum);
        }
        Map<String, Integer> depth = new LinkedHashMap<>();
        Deque<String> queue = new ArrayDeque<>();
        for (Map<String, Object> n : nodes.values()) {
            String id = (String) n.get("id");
            if ("start".equals(n.get("type")) || !incoming.containsKey(id)) {
                depth.put(id, 0);
                queue.add(id);
            }
        }
        while (!queue.isEmpty()) { // 너비 우선 — 처음 닿은 거리만 쓰므로 순환이 있어도 끝난다
            String id = queue.poll();
            for (String target : next.getOrDefault(id, List.of())) {
                if (!depth.containsKey(target)) {
                    depth.put(target, depth.get(id) + 1);
                    queue.add(target);
                }
            }
        }
        Map<Integer, Integer> rows = new HashMap<>();
        for (Map<String, Object> n : nodes.values()) {
            int column = depth.getOrDefault((String) n.get("id"), 0);
            int row = rows.merge(column, 1, Integer::sum) - 1;
            n.put("position", Map.of("x", LAYOUT_X0 + column * LAYOUT_DX, "y", LAYOUT_Y0 + row * LAYOUT_DY));
        }
    }

    private static Map<String, String> imagesById(JsonNode graph) {
        Map<String, String> images = new HashMap<>();
        if (graph == null || !graph.path("nodes").isArray()) {
            return images;
        }
        for (JsonNode n : graph.path("nodes")) {
            JsonNode id = n.path("id");
            JsonNode image = n.path("image");
            if (id.isString() && image.isString() && !image.asString().isBlank()) {
                images.put(id.asString(), image.asString());
            }
        }
        return images;
    }

    private static <T> T prefixed(String prefix, java.util.function.Supplier<T> read) {
        try {
            return read.get();
        } catch (McpToolException e) {
            throw new McpToolException(prefix + e.getMessage());
        }
    }
}
