package com.qamanager.testing;

import com.qamanager.auth.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 테스트 런(실행) API. */
@RestController
public class TestRunController {

    private final TestingService service;
    private final TestAssignmentService assignments;

    public TestRunController(TestingService service, TestAssignmentService assignments) {
        this.service = service;
        this.assignments = assignments;
    }

    @GetMapping("/api/updates/{updateId}/test-runs")
    public List<TestingDto.RunResponse> listByUpdate(@PathVariable Long updateId) {
        return service.listRunsByUpdate(updateId);
    }

    /** 프로젝트 상세 아코디언 요약용 — 프로젝트 내 전체 런. */
    @GetMapping("/api/projects/{projectId}/test-runs")
    public List<TestingDto.RunResponse> listByProject(@PathVariable Long projectId) {
        return service.listRunsByProject(projectId);
    }

    @PostMapping("/api/updates/{updateId}/test-runs")
    public TestingDto.RunDetailResponse create(@PathVariable Long updateId,
                                               @RequestBody @Valid TestingDto.RunCreateRequest req) {
        return service.createRun(updateId, req, CurrentUser.getIdOrThrow());
    }

    @GetMapping("/api/test-runs/{id}")
    public TestingDto.RunDetailResponse detail(@PathVariable Long id) {
        return service.getRunDetail(id);
    }

    @PatchMapping("/api/test-runs/{id}")
    public TestingDto.RunResponse update(@PathVariable Long id,
                                         @RequestBody @Valid TestingDto.RunUpdateRequest req) {
        return service.updateRun(id, req);
    }

    @PostMapping("/api/test-runs/{id}/duplicate")
    public TestingDto.RunDetailResponse duplicate(@PathVariable Long id,
                                                  @RequestBody(required = false) @Valid TestingDto.RunDuplicateRequest req) {
        return service.duplicateRun(id, req == null ? null : req.name(), req == null || !Boolean.FALSE.equals(req.keepResults()));
    }

    @DeleteMapping("/api/test-runs/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.deleteRun(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/api/test-run-cases/{id}")
    public TestingDto.RunCaseResponse updateRunCase(@PathVariable Long id,
                                                    @RequestBody @Valid TestingDto.RunCaseUpdateRequest req) {
        return service.updateRunCase(id, req, CurrentUser.getIdOrThrow());
    }

    /** 회차별 시나리오 수행 정보(담당자·확인자·상태·결과·날짜) 전체 교체. */
    @PutMapping("/api/test-run-suites/{id}")
    public TestingDto.RunSuiteResponse updateRunSuite(@PathVariable Long id,
                                                      @RequestBody @Valid TestingDto.RunSuiteUpdateRequest req) {
        return service.updateRunSuite(id, req, CurrentUser.getIdOrThrow());
    }

    /** 여러 시나리오의 담당자(정·부)·확인자를 한 번에 지정 — 보내지 않은 역할과 상태·비고는 그대로. */
    @PatchMapping("/api/test-runs/{id}/assignees")
    public List<TestingDto.RunSuiteResponse> assign(@PathVariable Long id,
                                                    @RequestBody @Valid TestingDto.AssigneesUpdateRequest req) {
        return assignments.assign(id, req, CurrentUser.getIdOrThrow());
    }

    /** 로그인한 사람이 지금 할 테스트 (대시보드). */
    @GetMapping("/api/me/test-todos")
    public List<TestingDto.TodoResponse> myTodos() {
        return assignments.myTodos(CurrentUser.getIdOrThrow());
    }
}
