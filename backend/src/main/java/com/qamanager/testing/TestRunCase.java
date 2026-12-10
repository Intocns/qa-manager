package com.qamanager.testing;

import com.qamanager.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * 런 × 케이스 실행 항목. 생성 시점의 케이스 스냅샷(title/steps/priority)을 보관해
 * 원본 케이스가 이후 수정/삭제돼도 실행 기록이 보존된다.
 */
@Getter
@Entity
@Table(name = "test_run_case")
public class TestRunCase extends BaseEntity {

    /** NT: 테스트 불가(환경 미비·Spec Out) / NA: 미구현·플랫폼 미지원 */
    public enum Result { PENDING, PASS, FAIL, BLOCKED, SKIP, NT, NA }

    public enum Platform { PC, ANDROID, IOS }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    /** 소속 런 시나리오 (test_run_suite). 스위트 없는 케이스는 null. */
    @Column(name = "run_suite_id")
    private Long runSuiteId;

    @Column(name = "case_id")
    private Long caseId;

    /** 실행 플랫폼 (PC/ANDROID/IOS). null 이면 플랫폼 구분 없는 공통 실행. */
    @Column(name = "platform", length = 20)
    private String platform;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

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

    @Column(name = "requirement_id", length = 100)
    private String requirementId;

    @Column(name = "precondition", columnDefinition = "TEXT")
    private String precondition;

    @Column(name = "test_data", columnDefinition = "TEXT")
    private String testData;

    @Column(name = "steps_json", nullable = false, columnDefinition = "LONGTEXT")
    private String stepsJson;

    @Column(name = "priority", nullable = false, length = 20)
    private String priority;

    @Column(name = "result", nullable = false, length = 20)
    private String result = Result.PENDING.name();

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    /** FAIL 에서 생성한 QA 항목 링크. */
    @Column(name = "qa_item_id")
    private Long qaItemId;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    /** 테스터 — 결과를 마지막으로 기록한 멤버 */
    @Column(name = "executed_by")
    private Long executedBy;

    protected TestRunCase() {}

    public TestRunCase(Long runId, TestCase source, int sortOrder, String platform) {
        this(runId, null, source, sortOrder, platform);
    }

    public TestRunCase(Long runId, Long runSuiteId, TestCase source, int sortOrder, String platform) {
        this.runId = runId;
        this.runSuiteId = runSuiteId;
        this.code = source.getCode();
        this.categoryMid = source.getCategoryMid();
        this.categorySub = source.getCategorySub();
        this.screenId = source.getScreenId();
        this.requirementId = source.getRequirementId();
        this.testData = source.getTestData();
        this.caseId = source.getId();
        this.sortOrder = sortOrder;
        this.platform = platform;
        this.title = source.getTitle();
        this.precondition = source.getPrecondition();
        this.stepsJson = source.getStepsJson();
        this.priority = source.getPriority();
    }

    /**
     * 다른 런으로 복제 (케이스 스냅샷은 그대로).
     * keepResult 면 결과·메모·실행 시각을 가져가고 QA 링크는 qaItemId 로 잇는다. 아니면 대기 상태로 시작한다.
     */
    public static TestRunCase copyOf(TestRunCase src, Long runId, Long runSuiteId, boolean keepResult, Long qaItemId) {
        TestRunCase copy = new TestRunCase();
        copy.runId = runId;
        copy.runSuiteId = runSuiteId;
        copy.code = src.code;
        copy.categoryMid = src.categoryMid;
        copy.categorySub = src.categorySub;
        copy.screenId = src.screenId;
        copy.requirementId = src.requirementId;
        copy.testData = src.testData;
        copy.caseId = src.caseId;
        copy.sortOrder = src.sortOrder;
        copy.platform = src.platform;
        copy.title = src.title;
        copy.precondition = src.precondition;
        copy.stepsJson = src.stepsJson;
        copy.priority = src.priority;
        if (keepResult) {
            copy.result = src.result;
            copy.note = src.note;
            copy.executedAt = src.executedAt;
            copy.executedBy = src.executedBy;
            copy.qaItemId = qaItemId;
        }
        return copy;
    }

    public void recordResult(String result, String note, Long qaItemId, Long memberId) {
        if (result != null) {
            this.result = result;
            boolean pending = Result.PENDING.name().equals(result);
            this.executedAt = pending ? null : LocalDateTime.now();
            this.executedBy = pending ? null : memberId;
        }
        if (note != null) this.note = note.isBlank() ? null : note;
        if (qaItemId != null) this.qaItemId = qaItemId == 0 ? null : qaItemId;
    }
}
