package com.qamanager.testing;

import jakarta.persistence.EntityListeners;
import com.qamanager.search.SearchIndexListener;
import com.qamanager.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

/**
 * 프로젝트급 재사용 테스트 케이스.
 * - steps_json: [{action, expected}] 배열 (프론트가 스키마 소유 — 백엔드는 통짜 JSON 보관)
 * - origin=FLOW: test_flow 의 경로에서 생성됨. 원본 그래프가 바뀌면 flow_stale=true 로 표시만 하고
 *   자동 재생성은 하지 않는다(사용자 수정 보호).
 */
@Getter
@Entity
@Table(name = "test_case")
@EntityListeners(SearchIndexListener.class) // 검색 인덱스 갱신 (커밋 후)
public class TestCase extends BaseEntity {

    public enum Origin { MANUAL, FLOW }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "suite_id")
    private Long suiteId;

    /** 스위트 안 순서 (오름차순) */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** TC ID (사람이 읽는 번호) */
    @Column(name = "code", length = 50)
    private String code;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "category_mid", length = 100)
    private String categoryMid;

    @Column(name = "category_sub", length = 100)
    private String categorySub;

    @Column(name = "screen_id", length = 100)
    private String screenId;

    /** 요구사항 ID (정책 원장 번호 등) */
    @Column(name = "requirement_id", length = 100)
    private String requirementId;

    @Column(name = "precondition", columnDefinition = "TEXT")
    private String precondition;

    @Column(name = "test_data", columnDefinition = "TEXT")
    private String testData;

    @Column(name = "steps_json", nullable = false, columnDefinition = "LONGTEXT")
    private String stepsJson;

    /** 중요도 P0/P1/P2 ({@link TestPriority}). */
    @Column(name = "priority", nullable = false, length = 20)
    private String priority;

    @Column(name = "origin", nullable = false, length = 20)
    private String origin = Origin.MANUAL.name();

    @Column(name = "flow_id")
    private Long flowId;

    @Column(name = "flow_stale", nullable = false)
    private boolean flowStale;

    protected TestCase() {}

    public TestCase(Long projectId, Long suiteId, String title, String precondition,
                    String stepsJson, String priority, Origin origin, Long flowId) {
        this.projectId = projectId;
        this.suiteId = suiteId;
        this.title = title;
        this.precondition = precondition;
        this.stepsJson = stepsJson;
        this.priority = priority;
        this.origin = origin.name();
        this.flowId = flowId;
    }

    public void update(Long suiteId, String title, String precondition, String stepsJson, String priority) {
        if (suiteId != null) this.suiteId = suiteId == 0 ? null : suiteId;
        if (title != null) this.title = title;
        if (precondition != null) this.precondition = precondition.isBlank() ? null : precondition;
        if (stepsJson != null) this.stepsJson = stepsJson;
        if (priority != null) this.priority = priority;
    }

    /** 통합테스트 양식 정보. null 은 유지, 빈 문자열은 지운다. */
    public void updateDetails(String code, String categoryMid, String categorySub,
                              String screenId, String requirementId, String testData) {
        if (code != null) this.code = Texts.blankToNull(code);
        if (categoryMid != null) this.categoryMid = Texts.blankToNull(categoryMid);
        if (categorySub != null) this.categorySub = Texts.blankToNull(categorySub);
        if (screenId != null) this.screenId = Texts.blankToNull(screenId);
        if (requirementId != null) this.requirementId = Texts.blankToNull(requirementId);
        if (testData != null) this.testData = Texts.blankToNull(testData);
    }

    public void changeSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public void markFlowStale(boolean stale) {
        this.flowStale = stale;
    }
}
