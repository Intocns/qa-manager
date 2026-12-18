package com.qamanager.testing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * testing 도메인 DTO.
 * steps/graph 는 프론트가 스키마를 소유하는 JSON — 백엔드는 JsonNode 로 통과시키고 문자열로 보관한다.
 */
public class TestingDto {

    /* ─────────────── Suite ─────────────── */

    public record SuiteResponse(
        Long id, Long projectId, String name, int sortOrder,
        String code, String category, String categoryMid, String screenId, String requirementId,
        String priority, String precondition, String expectedResult, List<String> platforms
    ) {
        public static SuiteResponse from(TestSuite s) {
            List<String> platforms = s.getPlatforms() == null ? List.of() : List.of(s.getPlatforms().split(","));
            return new SuiteResponse(s.getId(), s.getProjectId(), s.getName(), s.getSortOrder(),
                s.getCode(), s.getCategory(), s.getCategoryMid(), s.getScreenId(), s.getRequirementId(),
                s.getPriority(), s.getPrecondition(), s.getExpectedResult(), platforms);
        }
    }

    /** 시나리오 양식 필드는 모두 선택. 문자열은 null 이면 유지, 빈 문자열이면 지운다. platforms 는 null 이면 유지. */
    public record SuiteCreateRequest(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 50) String code, @Size(max = 100) String category, @Size(max = 100) String categoryMid,
        @Size(max = 100) String screenId, @Size(max = 100) String requirementId,
        String priority, String precondition, String expectedResult, List<String> platforms
    ) {}

    public record SuiteUpdateRequest(
        @Size(max = 100) String name, Integer sortOrder,
        @Size(max = 50) String code, @Size(max = 100) String category, @Size(max = 100) String categoryMid,
        @Size(max = 100) String screenId, @Size(max = 100) String requirementId,
        String priority, String precondition, String expectedResult, List<String> platforms
    ) {}

    /** 스위트 안 케이스 순서 — 스위트에 속한 케이스 id 전부, 새 순서대로 */
    public record CaseOrderRequest(@NotNull List<Long> caseIds) {}

    /* ─────────────── Case ─────────────── */

    /** 담당자(부) 칸에 남긴 결과. 정의 칸은 실행 항목의 mainResult·note·executedAt·executedBy */
    public record SubResult(String result, String note, LocalDateTime executedAt, Long executedBy) {
        static SubResult from(TestRunCase c) {
            return new SubResult(c.getSubResult(), c.getSubNote(), c.getSubExecutedAt(), c.getSubExecutedBy());
        }
    }

    /** 케이스 수행 이력 — 런 하나의 플랫폼별 실행 항목. result 는 정·부를 합친 결과, branchLabel 은 흐름에서 나뉜 케이스 이름 */
    public record CaseRunItem(
        Long runCaseId, String platform, String result, Long executedBy, LocalDateTime executedAt,
        String note, Long qaItemId, String mainResult, SubResult sub, String branchLabel
    ) {
        static CaseRunItem from(TestRunCase c, String branchLabel) {
            return new CaseRunItem(c.getId(), c.getPlatform(), c.getResult(), c.getExecutedBy(), c.getExecutedAt(),
                c.getNote(), c.getQaItemId(), c.getMainResult(), SubResult.from(c), branchLabel);
        }
    }

    /** 케이스 수행 이력 — 런 단위. snapshotChanged: 런에 복사된 제목·스텝이 지금 케이스와 다름 */
    public record CaseRunHistory(
        Long runId, String runName, Long updateId, String updateVersion, String updateTitle,
        LocalDateTime runCreatedAt, LocalDateTime closedAt, boolean snapshotChanged, List<CaseRunItem> items
    ) {}

    /** 케이스별 가장 최근 런의 플랫폼별 결과와, 모든 런을 통틀어 마지막으로 수행한 시각 (목록 「최근 결과」·「최근 테스트」 열) */
    public record CaseLastResult(Long caseId, Long runId, String runName, List<String> results, LocalDateTime lastExecutedAt,
                                 boolean changedSinceRun) {}

    public record CaseResponse(
        Long id, Long projectId, Long suiteId,
        String title, String precondition, JsonNode steps,
        String priority, String origin, Long flowId, boolean flowStale,
        String code, String categoryMid, String categorySub, String screenId, String requirementId, String testData,
        LocalDateTime createdAt, LocalDateTime updatedAt,
        /** 수정 응답에서만 채운다 — 이 수정으로 결과를 초기화한 진행 중 런 수와 실행 항목 수 */
        Integer resetRuns, Integer resetItems
    ) {
        public CaseResponse withResets(int runs, int items) {
            return new CaseResponse(id, projectId, suiteId, title, precondition, steps, priority, origin, flowId, flowStale,
                code, categoryMid, categorySub, screenId, requirementId, testData, createdAt, updatedAt, runs, items);
        }
    }

    /**
     * 케이스 수정 한 번. changes: [{ field, before, after }] 바뀐 항목만 (steps 는 스텝 배열, 나머지는 문자열).
     * resets: [{ runId, runName, platform, branchLabel, mainResult, subResult }] 이 수정으로 결과를 초기화한 진행 중 런의 실행 항목, 없으면 null.
     */
    public record CaseHistoryResponse(Long id, Long memberId, LocalDateTime createdAt, JsonNode changes, JsonNode resets) {}

    /** priority: P0/P1/P2 (예전 low~critical 도 받아서 변환). 양식 필드는 모두 선택. */
    public record CaseCreateRequest(
        Long suiteId,
        @NotBlank @Size(max = 200) String title,
        String precondition,
        @NotNull JsonNode steps,
        String priority,
        @Size(max = 50) String code, @Size(max = 100) String categoryMid, @Size(max = 100) String categorySub,
        @Size(max = 100) String screenId, @Size(max = 100) String requirementId, String testData
    ) {
        CaseCreateRequest withSuiteId(Long suiteId) {
            return new CaseCreateRequest(suiteId, title, precondition, steps, priority,
                code, categoryMid, categorySub, screenId, requirementId, testData);
        }
    }

    public record CaseUpdateRequest(
        Long suiteId,
        @Size(max = 200) String title,
        String precondition,
        JsonNode steps,
        String priority,
        @Size(max = 50) String code, @Size(max = 100) String categoryMid, @Size(max = 100) String categorySub,
        @Size(max = 100) String screenId, @Size(max = 100) String requirementId, String testData
    ) {}

    /** 플로우 경로에서 생성한 케이스 일괄 등록. */
    public record CaseBulkCreateRequest(
        Long suiteId,
        Long flowId,
        @NotEmpty List<CaseCreateRequest> cases
    ) {}

    /* ─────────────── Flow ─────────────── */

    public record FlowSummaryResponse(Long id, Long projectId, Long updateId, String name, LocalDateTime updatedAt) {
        public static FlowSummaryResponse from(TestFlow f) {
            return new FlowSummaryResponse(f.getId(), f.getProjectId(), f.getUpdateId(), f.getName(), f.getUpdatedAt());
        }
    }

    public record FlowResponse(Long id, Long projectId, Long updateId, String name, JsonNode graph, LocalDateTime updatedAt) {}

    public record FlowCreateRequest(@NotBlank @Size(max = 150) String name, Long updateId) {}

    public record FlowUpdateRequest(@Size(max = 150) String name, Long updateId, JsonNode graph) {}

    /* ─────────────── Run ─────────────── */

    public record RunStats(long total, long pass, long fail, long blocked, long skip, long nt, long na, long pending) {}

    /** OS별 결과 집계 — platform null 은 OS 구분 없는 공통 항목 */
    public record PlatformStats(String platform, RunStats stats) {}

    /**
     * ownerMainIds: 담당자(정) — 시나리오·OS 순서, 중복 없음. unassignedSuites: 담당자(정)가 없는 OS가 있는 시나리오 수.
     * platformStats: OS별 집계. OS 구분이 없는 런은 비어 있다.
     */
    public record RunResponse(Long id, Long updateId, String name, LocalDateTime closedAt,
                              LocalDateTime createdAt, RunStats stats,
                              List<Long> ownerMainIds, long unassignedSuites, List<PlatformStats> platformStats) {}

    /**
     * 런 생성 — 실행할 케이스는 items(케이스마다 플랫폼)나 caseIds + platforms(모든 케이스에 같은 플랫폼) 중 하나로만 보낸다.
     * 플랫폼이 비어 있으면 구분 없는 공통 1회. 배열 순서가 런 안 순서가 된다.
     */
    public record RunCreateRequest(
        @NotBlank @Size(max = 150) String name,
        List<Long> caseIds,
        /** 실행 플랫폼(PC/ANDROID/IOS) 다중 선택 — caseIds 와 함께만 */
        List<String> platforms,
        List<@NotNull @Valid RunItemRequest> items,
        /** 이 런에서 같은 시나리오의 담당자·확인자를 이어받는다 (상태·결과·날짜·비고는 비움) */
        Long ownersFromRunId,
        /** 시나리오 × OS 담당자(정). 보낸 조합은 ownersFromRunId 보다 우선하고 memberId 0 은 미지정 */
        List<@NotNull @Valid RunOwnerRequest> owners,
        /** 런 안 시나리오 순서(원본 스위트 id). 생략하거나 빠진 시나리오는 프로젝트 순서로 뒤에 붙는다 */
        List<@NotNull Long> suiteOrder,
        /** 분기가 있는 시나리오 흐름. 순서도 흐름이 정하므로 suiteOrder 와 함께 보낼 수 없다 */
        @Valid RunFlowRequest flow
    ) {
        public RunCreateRequest(String name, List<Long> caseIds, List<String> platforms) {
            this(name, caseIds, platforms, null, null, null, null);
        }

        public RunCreateRequest(String name, List<Long> caseIds, List<String> platforms, List<RunItemRequest> items,
                                Long ownersFromRunId, List<RunOwnerRequest> owners, List<Long> suiteOrder) {
            this(name, caseIds, platforms, items, ownersFromRunId, owners, suiteOrder, null);
        }
    }

    /** branchKey: 흐름에서 나뉜 케이스 하나에만 지정. 생략하면 그 시나리오의 모든 케이스에 지정한다 */
    public record RunOwnerRequest(@NotNull Long suiteId, String platform, @NotNull Long memberId, String branchKey) {
        public RunOwnerRequest(Long suiteId, String platform, Long memberId) {
            this(suiteId, platform, memberId, null);
        }
    }

    /** graph: 화면이 그리는 그림 그대로. scenarios: 런에 넣을 시나리오를 수행 순서대로 (케이스별이면 케이스마다 하나) */
    public record RunFlowRequest(@NotNull JsonNode graph, @NotEmpty List<@NotNull @Valid RunFlowScenario> scenarios) {}

    /** branchKey: 나뉜 항목의 갈래 조합, 한 번만 하면 빈 문자열. branchLabel: 화면에 붙이는 케이스 이름 */
    public record RunFlowScenario(@NotNull Long suiteId, @NotBlank @Size(max = 40) String node,
                                  @NotNull @Size(max = 255) String branchKey, @Size(max = 255) String branchLabel) {}

    public record RunItemRequest(@NotNull Long caseId, List<String> platforms) {}

    public record RunUpdateRequest(@NotNull Boolean closed) {}

    /**
     * 런 복제 — 이름을 비우면 「원본 이름 (복제)」.
     * keepResults: 결과·메모·테스터·연결 QA 를 유지할지. false 면 모두 대기 상태로 시작하고, 생략하면 유지한다.
     */
    public record RunDuplicateRequest(@Size(max = 150) String name, Boolean keepResults) {}

    /** result: 정·부를 합친 OS 결과. mainResult·note·executedAt·executedBy 는 담당자(정) 칸, sub 는 담당자(부) 칸 */
    public record RunCaseResponse(
        Long id, Long runId, Long runSuiteId, Long caseId, String platform, int sortOrder,
        String title, String precondition, JsonNode steps, String priority,
        String code, String categoryMid, String categorySub, String screenId, String requirementId, String testData,
        String result, String note, Long qaItemId, LocalDateTime executedAt, Long executedBy,
        String mainResult, SubResult sub,
        /** 런 복제 때 원본 TC 가 수정돼 최신 내용으로 바꾸고 결과를 대기로 되돌린 항목의 TC 수정 시각. 아니면 null */
        LocalDateTime caseUpdatedAt
    ) {}

    /** OS 하나의 담당자(정). platform null = 공통. 응답의 memberId null 은 미지정, 요청에서는 null·0 이 해제. */
    public record SuiteOwner(String platform, Long memberId) {}

    /**
     * 회차(런)별 시나리오 수행 정보. 멤버는 id 만 — 이름은 프론트의 멤버 목록으로 그린다.
     * flowNode·branchKey·branchLabel: 분기가 있는 런에서 흐름의 카드, 나뉜 갈래 조합, 케이스 이름.
     * owners: 실행 항목이 있는 OS마다 담당자(정). ownerMainId: 모든 OS의 담당자(정)가 같은 사람일 때만 값이 있다.
     */
    public record RunSuiteResponse(
        Long id, Long runId, Long suiteId, int sortOrder, String code, String name, String category,
        String priority, String precondition, String expectedResult,
        Long ownerMainId, Long ownerSubId, Long reviewerId, String status, String result, String note,
        LocalDate startedAt, LocalDate completedAt, LocalDate reviewedAt, List<SuiteOwner> owners,
        String flowNode, String branchKey, String branchLabel
    ) {
        /** platformKeys: 이 시나리오에 실행 항목이 있는 OS */
        static RunSuiteResponse from(TestRunSuite s, List<String> platformKeys) {
            return new RunSuiteResponse(s.getId(), s.getRunId(), s.getSuiteId(), s.getSortOrder(), s.getCode(),
                s.getName(), s.getCategory(), s.getPriority(), s.getPrecondition(), s.getExpectedResult(),
                s.commonOwner(platformKeys), s.getOwnerSubId(), s.getReviewerId(),
                s.getStatus(), s.getResult(), s.getNote(), s.getStartedAt(), s.getCompletedAt(), s.getReviewedAt(),
                platformKeys.stream().map(k -> new SuiteOwner(RunPlatforms.platform(k), s.getOwners().get(k))).toList(),
                s.getFlowNode(), s.getBranchKey(), s.getBranchLabel());
        }
    }

    /**
     * 전체 교체 — 보낸 값 그대로 저장(null 은 비움). status·result 는 필수.
     * 담당자(정)만 예외: owners 를 보내면 OS별로 교체(빠진 OS는 해제), ownerMainId 만 보내면 모든 OS에 지정, 둘 다 없으면 그대로.
     */
    public record RunSuiteUpdateRequest(
        Long ownerMainId, Long ownerSubId, Long reviewerId,
        @NotBlank String status, @NotBlank String result, String note,
        LocalDate startedAt, LocalDate completedAt, LocalDate reviewedAt, List<@NotNull SuiteOwner> owners
    ) {}

    /**
     * 여러 시나리오의 담당자 일괄 지정 — 보내지 않은 역할은 유지, 0 은 해제.
     * ownerMainId 는 모든 OS에, owners 는 적은 OS에만 지정한다(그 OS가 없는 시나리오는 건너뛴다).
     */
    public record AssigneesUpdateRequest(
        @NotEmpty List<@NotNull Long> runSuiteIds, Long ownerMainId, Long ownerSubId, Long reviewerId,
        List<@NotNull SuiteOwner> owners
    ) {}

    public record PlatformCount(String platform, long count) {}

    /**
     * 로그인한 사람이 지금 할 테스트 — 런 시나리오 하나.
     * role: OWNER_MAIN / OWNER_SUB / REVIEWER. 정·부는 자기 칸, 확인자는 합친 결과 기준. nextRunCaseId: 남은 첫 실행 항목 (없으면 null)
     */
    public record TodoResponse(
        Long runSuiteId, Long runId, String runName, String updateVersion, Long projectId, String projectName,
        String suiteCode, String suiteName, String role, String status,
        long total, long executed, long fail, List<PlatformCount> remaining, Long nextRunCaseId,
        String branchLabel
    ) {}

    /** flow: 시나리오 흐름 그림. 분기가 없는 런은 null */
    public record RunDetailResponse(RunResponse run, List<RunSuiteResponse> suites, List<RunCaseResponse> cases, JsonNode flow) {}

    /** role: 결과·메모를 남길 칸(MAIN/SUB). 생략하면 기록하는 사람이 그 OS의 정이 아닌 부담당자일 때만 SUB */
    public record RunCaseUpdateRequest(String result, String note, Long qaItemId, String role) {
        public RunCaseUpdateRequest(String result, String note, Long qaItemId) {
            this(result, note, qaItemId, null);
        }
    }
}
