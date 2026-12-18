package com.qamanager.testing;

import com.qamanager.common.BaseEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.BatchSize;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 회차(런)별 시나리오 수행 정보. 담당자·상태·결과는 회차마다 다르므로 스위트가 아니라 런 × 스위트 단위로 둔다.
 * code/name/category/priority/precondition/expectedResult 는 런 생성 시점의 스위트 스냅샷 — 원본 스위트가 바뀌거나 지워져도 남는다.
 */
@Getter
@Entity
@Table(name = "test_run_suite")
public class TestRunSuite extends BaseEntity {

    public enum Status { NOT_STARTED, IN_PROGRESS, RETEST, DONE }
    public enum Result { PENDING, PASS, FAIL, BLOCKED, NT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "suite_id")
    private Long suiteId;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** 흐름 그림의 카드 id. 흐름이 없는 런은 null */
    @Column(name = "flow_node", length = 40)
    private String flowNode;

    /** 케이스별로 나뉜 항목의 갈래 조합. 한 번만 하는 시나리오는 빈 문자열 */
    @Column(name = "branch_key", nullable = false)
    private String branchKey = "";

    /** 케이스 이름 (예: 기업 회원). 여러 갈래가 함께 쓰는 시나리오는 null */
    @Column(name = "branch_label")
    private String branchLabel;

    @Column(name = "code", length = 50)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "category", length = 100)
    private String category;

    @Column(name = "priority", length = 20)
    private String priority;

    @Column(name = "precondition", columnDefinition = "TEXT")
    private String precondition;

    @Column(name = "expected_result", columnDefinition = "TEXT")
    private String expectedResult;

    /** 담당자(정) — OS 키({@link RunPlatforms}) → 멤버 id. 없는 키는 미지정. */
    @ElementCollection
    @CollectionTable(name = "test_run_suite_owner", joinColumns = @JoinColumn(name = "run_suite_id"))
    @MapKeyColumn(name = "platform", length = 20)
    @Column(name = "member_id", nullable = false)
    @BatchSize(size = 200)
    private Map<String, Long> owners = new HashMap<>();

    @Column(name = "owner_sub_id")
    private Long ownerSubId;

    @Column(name = "reviewer_id")
    private Long reviewerId;

    @Column(name = "status", nullable = false, length = 20)
    private String status = Status.NOT_STARTED.name();

    @Column(name = "result", nullable = false, length = 20)
    private String result = Result.PENDING.name();

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    @Column(name = "started_at")
    private LocalDate startedAt;

    @Column(name = "completed_at")
    private LocalDate completedAt;

    @Column(name = "reviewed_at")
    private LocalDate reviewedAt;

    protected TestRunSuite() {}

    public TestRunSuite(Long runId, TestSuite source, int sortOrder) {
        this.runId = runId;
        this.suiteId = source.getId();
        this.sortOrder = sortOrder;
        this.code = source.getCode();
        this.name = source.getName();
        this.category = source.getCategory();
        this.priority = source.getPriority();
        this.precondition = source.getPrecondition();
        this.expectedResult = source.getExpectedResult();
    }

    public void placeInFlow(String node, String branchKey, String branchLabel) {
        this.flowNode = node;
        this.branchKey = branchKey;
        this.branchLabel = Texts.blankToNull(branchLabel);
    }

    /** 케이스 이름까지 붙인 이름 */
    public String displayName() {
        return branchLabel == null ? name : name + " · " + branchLabel;
    }

    /** 다른 런으로 복제. keepResult 가 아니면 담당자만 가져가고 상태·결과·날짜는 처음으로. */
    public static TestRunSuite copyOf(TestRunSuite src, Long runId, boolean keepResult) {
        TestRunSuite copy = new TestRunSuite();
        copy.runId = runId;
        copy.suiteId = src.suiteId;
        copy.sortOrder = src.sortOrder;
        copy.flowNode = src.flowNode;
        copy.branchKey = src.branchKey;
        copy.branchLabel = src.branchLabel;
        copy.code = src.code;
        copy.name = src.name;
        copy.category = src.category;
        copy.priority = src.priority;
        copy.precondition = src.precondition;
        copy.expectedResult = src.expectedResult;
        copy.owners.putAll(src.owners);
        copy.ownerSubId = src.ownerSubId;
        copy.reviewerId = src.reviewerId;
        if (keepResult) {
            copy.status = src.status;
            copy.result = src.result;
            copy.note = src.note;
            copy.startedAt = src.startedAt;
            copy.completedAt = src.completedAt;
            copy.reviewedAt = src.reviewedAt;
        }
        return copy;
    }

    /** OS 하나의 담당자(정). memberId 가 null 이면 비운다. */
    public void assignOwner(String platformKey, Long memberId) {
        if (memberId == null) owners.remove(platformKey);
        else owners.put(platformKey, memberId);
    }

    /** 이 OS들의 담당자(정)가 모두 같은 사람이면 그 사람, 아니면(한 곳이라도 비면) null */
    public Long commonOwner(Collection<String> platformKeys) {
        if (platformKeys.isEmpty()) return null;
        Long first = owners.get(platformKeys.iterator().next());
        return platformKeys.stream().allMatch(k -> Objects.equals(owners.get(k), first)) ? first : null;
    }

    /** 부담당자·확인자만 바꾼다 (null 은 비움). 담당자(정)·상태·결과·날짜·비고는 그대로. */
    public void assign(Long ownerSubId, Long reviewerId) {
        this.ownerSubId = ownerSubId;
        this.reviewerId = reviewerId;
    }

    /** 담당자(정)를 뺀 전체 교체 (null 은 비움). status/result 는 호출 측에서 검증한 값. */
    public void replace(Long ownerSubId, Long reviewerId, String status, String result,
                        String note, LocalDate startedAt, LocalDate completedAt, LocalDate reviewedAt) {
        this.ownerSubId = ownerSubId;
        this.reviewerId = reviewerId;
        this.status = status;
        this.result = result;
        this.note = Texts.blankToNull(note);
        this.startedAt = startedAt;
        this.completedAt = completedAt;
        this.reviewedAt = reviewedAt;
    }
}
