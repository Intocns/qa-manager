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
import java.util.List;
import java.util.Objects;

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

    /** 결과를 남기는 칸 — 담당자(정) / 담당자(부) */
    public enum Slot { MAIN, SUB }

    /** 정·부가 모두 기록했을 때 앞선 결과를 쓴다. 한 사람이 확인(Pass)했으면 다른 사람이 건너뛰었어도 확인된 것으로 본다. */
    private static final List<Result> SLOT_ORDER =
        List.of(Result.FAIL, Result.BLOCKED, Result.PASS, Result.NT, Result.SKIP, Result.NA);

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

    /** 런 복제 때 이전 회차 이후 원본 TC 가 수정돼 최신 내용으로 바꾸고 결과를 대기로 되돌린 항목의 TC 수정 시각. 아니면 null */
    @Column(name = "case_updated_at")
    private LocalDateTime caseUpdatedAt;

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

    /** 정·부 칸을 합친 OS 결과 ({@link #combine}). 목록·통계는 이 값을 읽는다. */
    @Column(name = "result", nullable = false, length = 20)
    private String result = Result.PENDING.name();

    /** 담당자(정) 칸의 결과. 메모·시각·기록한 사람은 note·executedAt·executedBy. */
    @Column(name = "main_result", nullable = false, length = 20)
    private String mainResult = Result.PENDING.name();

    /** 담당자(부) 칸의 결과 */
    @Column(name = "sub_result", nullable = false, length = 20)
    private String subResult = Result.PENDING.name();

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    @Column(name = "sub_note", columnDefinition = "TEXT")
    private String subNote;

    /** FAIL 에서 생성한 QA 항목 링크. */
    @Column(name = "qa_item_id")
    private Long qaItemId;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    /** 테스터 — 담당자(정) 칸의 결과를 마지막으로 기록한 멤버 */
    @Column(name = "executed_by")
    private Long executedBy;

    @Column(name = "sub_executed_at")
    private LocalDateTime subExecutedAt;

    @Column(name = "sub_executed_by")
    private Long subExecutedBy;

    protected TestRunCase() {}

    public TestRunCase(Long runId, TestCase source, int sortOrder, String platform) {
        this(runId, null, source, sortOrder, platform);
    }

    public TestRunCase(Long runId, Long runSuiteId, TestCase source, int sortOrder, String platform) {
        this.runId = runId;
        this.runSuiteId = runSuiteId;
        this.caseId = source.getId();
        this.sortOrder = sortOrder;
        this.platform = platform;
        refreshSnapshot(source);
    }

    /** 스냅샷이 지금 케이스 내용과 같은지 */
    public boolean sameSnapshot(TestCase source) {
        return Objects.equals(code, source.getCode())
            && Objects.equals(categoryMid, source.getCategoryMid())
            && Objects.equals(categorySub, source.getCategorySub())
            && Objects.equals(screenId, source.getScreenId())
            && Objects.equals(requirementId, source.getRequirementId())
            && Objects.equals(testData, source.getTestData())
            && Objects.equals(title, source.getTitle())
            && Objects.equals(precondition, source.getPrecondition())
            && Objects.equals(stepsJson, source.getStepsJson())
            && Objects.equals(priority, source.getPriority());
    }

    /** 수정된 케이스 내용으로 바꾸고 '수정됨' 표시를 남긴다 (런 복제용 — 결과는 복제할 때 이미 대기로 시작) */
    public void markCaseUpdated(TestCase source) {
        refreshSnapshot(source);
        this.caseUpdatedAt = Objects.requireNonNullElseGet(source.getUpdatedAt(), LocalDateTime::now);
    }

    private void refreshSnapshot(TestCase source) {
        this.code = source.getCode();
        this.categoryMid = source.getCategoryMid();
        this.categorySub = source.getCategorySub();
        this.screenId = source.getScreenId();
        this.requirementId = source.getRequirementId();
        this.testData = source.getTestData();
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
            copy.mainResult = src.mainResult;
            copy.note = src.note;
            copy.executedAt = src.executedAt;
            copy.executedBy = src.executedBy;
            copy.subResult = src.subResult;
            copy.subNote = src.subNote;
            copy.subExecutedAt = src.subExecutedAt;
            copy.subExecutedBy = src.subExecutedBy;
            copy.qaItemId = qaItemId;
        }
        return copy;
    }

    /** 한 칸에 결과·메모를 남기고 OS 결과를 다시 계산한다. QA 링크는 칸과 상관없이 항목에 하나다. */
    public void recordResult(Slot slot, String result, String note, Long qaItemId, Long memberId) {
        if (result != null) {
            boolean pending = Result.PENDING.name().equals(result);
            LocalDateTime at = pending ? null : LocalDateTime.now();
            Long by = pending ? null : memberId;
            if (slot == Slot.SUB) {
                this.subResult = result;
                this.subExecutedAt = at;
                this.subExecutedBy = by;
            } else {
                this.mainResult = result;
                this.executedAt = at;
                this.executedBy = by;
            }
            this.result = combine(mainResult, subResult);
        }
        if (note != null) {
            if (slot == Slot.SUB) this.subNote = note.isBlank() ? null : note;
            else this.note = note.isBlank() ? null : note;
        }
        if (qaItemId != null) this.qaItemId = qaItemId == 0 ? null : qaItemId;
    }

    /**
     * 정·부 결과를 OS 결과 하나로. 부가 미수행이면 정의 결과를 쓰고,
     * 정이 미수행이면 부가 Fail 일 때만 Fail 이고 나머지는 미수행이다. (프론트 combineSlots 와 같은 규칙)
     */
    static String combine(String main, String sub) {
        String pending = Result.PENDING.name();
        String fail = Result.FAIL.name();
        if (pending.equals(sub)) return main;
        if (pending.equals(main)) return fail.equals(sub) ? fail : pending;
        return SLOT_ORDER.stream().map(Result::name).filter(r -> r.equals(main) || r.equals(sub)).findFirst().orElse(main);
    }

    /** 담당자(부) 칸에 남은 기록이 있는지 — 부담당자를 해제해도 남는다 */
    public boolean hasSubRecord() {
        return !Result.PENDING.name().equals(subResult) || subNote != null;
    }

    /** 정·부 중 늦은 수행 시각 */
    public LocalDateTime lastExecutedAt() {
        if (executedAt == null || subExecutedAt == null) return executedAt == null ? subExecutedAt : executedAt;
        return executedAt.isAfter(subExecutedAt) ? executedAt : subExecutedAt;
    }
}
