package com.qamanager.testing;

import com.qamanager.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

/** 통합테스트 시나리오 — 소속 TC 를 순서대로 묶는다. */
@Getter
@Entity
@Table(name = "test_suite")
public class TestSuite extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** 시나리오 ID (예: 스캔-진입-001) */
    @Column(name = "code", length = 50)
    private String code;

    /** 대분류 — 스위트를 묶는 상위 분류 */
    @Column(name = "category", length = 100)
    private String category;

    @Column(name = "category_mid", length = 100)
    private String categoryMid;

    @Column(name = "screen_id", length = 100)
    private String screenId;

    @Column(name = "requirement_id", length = 100)
    private String requirementId;

    /** 시나리오 중요도 P0/P1/P2 ({@link TestPriority}, TC 와 같은 어휘). 미지정이면 null */
    @Column(name = "priority", length = 20)
    private String priority;

    /** 시나리오 공통 사전조건 — 소속 TC 의 사전조건보다 먼저 적용 */
    @Column(name = "precondition", columnDefinition = "TEXT")
    private String precondition;

    @Column(name = "expected_result", columnDefinition = "TEXT")
    private String expectedResult;

    /** 기본 수행 OS — 쉼표 구분 TestRunCase.Platform (예: ANDROID,IOS). 런 생성 시 기본 체크용. */
    @Column(name = "platforms", length = 50)
    private String platforms;

    protected TestSuite() {}

    public TestSuite(Long projectId, String name, int sortOrder) {
        this.projectId = projectId;
        this.name = name;
        this.sortOrder = sortOrder;
    }

    public void update(String name, Integer sortOrder) {
        if (name != null) this.name = name;
        if (sortOrder != null) this.sortOrder = sortOrder;
    }

    /** 시나리오 양식 정보. null 은 유지, 빈 문자열은 지운다. platforms 는 검증된 쉼표 구분 값. */
    public void updateDetails(String code, String category, String categoryMid, String screenId,
                              String requirementId, String priority, String precondition,
                              String expectedResult, String platforms) {
        if (code != null) this.code = Texts.blankToNull(code);
        if (category != null) this.category = Texts.blankToNull(category);
        if (categoryMid != null) this.categoryMid = Texts.blankToNull(categoryMid);
        if (screenId != null) this.screenId = Texts.blankToNull(screenId);
        if (requirementId != null) this.requirementId = Texts.blankToNull(requirementId);
        if (priority != null) this.priority = Texts.blankToNull(priority);
        if (precondition != null) this.precondition = Texts.blankToNull(precondition);
        if (expectedResult != null) this.expectedResult = Texts.blankToNull(expectedResult);
        if (platforms != null) this.platforms = Texts.blankToNull(platforms);
    }
}
