package com.qamanager.testing;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 테스트 케이스 수정 전후 비교.
 * 수행 내용(제목·사전 조건·테스트 데이터·스텝)이 바뀌면 진행 중인 런의 결과를 초기화하고,
 * 그 밖의 항목(중요도·TC ID·분류·화면 ID·요구사항 ID)만 바뀌면 이력만 남긴다.
 * 빈 문자열과 null 은 같게 보고, 스텝은 JSON 값으로 비교한다(키 순서 무관).
 */
final class TestCaseChanges {

    private TestCaseChanges() {}

    /** 수정 전 값의 사본 */
    record Snapshot(String title, String precondition, String testData, String stepsJson, String priority,
                    String code, String categoryMid, String categorySub, String screenId, String requirementId) {
        static Snapshot of(TestCase c) {
            return new Snapshot(c.getTitle(), c.getPrecondition(), c.getTestData(), c.getStepsJson(), c.getPriority(),
                c.getCode(), c.getCategoryMid(), c.getCategorySub(), c.getScreenId(), c.getRequirementId());
        }
    }

    /** changes: [{ field, before, after }] 바뀐 항목만. contentChanged: 수행 내용이 바뀌었는지 */
    record Diff(List<Map<String, Object>> changes, boolean contentChanged) {}

    static Diff diff(Snapshot before, TestCase after, JsonMapper mapper) {
        List<Map<String, Object>> changes = new ArrayList<>();
        text(changes, "title", before.title(), after.getTitle());
        text(changes, "precondition", before.precondition(), after.getPrecondition());
        text(changes, "testData", before.testData(), after.getTestData());
        JsonNode stepsBefore = mapper.readTree(before.stepsJson());
        JsonNode stepsAfter = mapper.readTree(after.getStepsJson());
        if (!stepsBefore.equals(stepsAfter)) changes.add(change("steps", stepsBefore, stepsAfter));
        boolean contentChanged = !changes.isEmpty();
        text(changes, "priority", before.priority(), after.getPriority());
        text(changes, "code", before.code(), after.getCode());
        text(changes, "categoryMid", before.categoryMid(), after.getCategoryMid());
        text(changes, "categorySub", before.categorySub(), after.getCategorySub());
        text(changes, "screenId", before.screenId(), after.getScreenId());
        text(changes, "requirementId", before.requirementId(), after.getRequirementId());
        return new Diff(changes, contentChanged);
    }

    private static void text(List<Map<String, Object>> changes, String field, String before, String after) {
        String b = Texts.blankToNull(before);
        String a = Texts.blankToNull(after);
        if (!Objects.equals(b, a)) changes.add(change(field, b, a));
    }

    private static Map<String, Object> change(String field, Object before, Object after) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("field", field);
        m.put("before", before);
        m.put("after", after);
        return m;
    }
}
