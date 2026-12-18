import type {
  FlowGraph,
  TestAssigneesRequest,
  TestCase,
  TestCaseCreateRequest,
  TestCaseLastResult,
  TestCaseHistoryEntry,
  TestCaseRunHistory,
  TestCaseUpdateRequest,
  TestFlow,
  TestFlowSummary,
  TestRun,
  TestRunCase,
  TestResultSlot,
  TestRunCaseResult,
  TestRunCreateRequest,
  TestRunDetail,
  TestRunSuite,
  TestSuite,
  TestTodo,
} from '~/types/api'

/** 테스트 케이스 관리(스위트/케이스/플로우/런) API 클라이언트. */
export function useTesting() {
  const api = useApi()
  return {
    /* ── Suites ── */
    listSuites: (projectId: number) => api<TestSuite[]>(`/api/projects/${projectId}/test-suites`),
    createSuite: (projectId: number, body: Partial<Omit<TestSuite, 'id' | 'projectId' | 'sortOrder'>> & { name: string }) =>
      api<TestSuite>(`/api/projects/${projectId}/test-suites`, { method: 'POST', body }),
    /** 양식 문자열 필드는 빈 문자열이면 지운다 */
    updateSuite: (id: number, body: Partial<Pick<TestSuite, 'name' | 'sortOrder' | 'code' | 'category' | 'categoryMid'
      | 'screenId' | 'requirementId' | 'expectedResult' | 'platforms'>>
      & { priority?: TestSuite['priority'] | ''; precondition?: string }) =>
      api<TestSuite>(`/api/test-suites/${id}`, { method: 'PATCH', body }),
    /** 스위트 안 케이스 순서 — 소속 케이스 id 전부를 새 순서대로 */
    reorderSuiteCases: (id: number, caseIds: number[]) =>
      api<TestCase[]>(`/api/test-suites/${id}/case-order`, { method: 'PUT', body: { caseIds } }),
    removeSuite: (id: number) => api(`/api/test-suites/${id}`, { method: 'DELETE' }),

    /* ── Cases ── */
    listCases: (projectId: number) => api<TestCase[]>(`/api/projects/${projectId}/test-cases`),
    /** 케이스가 들어간 런별 결과 (최신 런부터) */
    caseRuns: (caseId: number) => api<TestCaseRunHistory[]>(`/api/test-cases/${caseId}/runs`),
    /** 케이스 수정 이력 (최신부터) — 바뀐 항목과 초기화한 런 결과 */
    caseHistory: (caseId: number) => api<TestCaseHistoryEntry[]>(`/api/test-cases/${caseId}/history`),
    /** 케이스별 최근 결과·최근 테스트 일자 */
    caseLastResults: (projectId: number) => api<TestCaseLastResult[]>(`/api/projects/${projectId}/test-cases/last-results`),
    createCase: (projectId: number, body: TestCaseCreateRequest) =>
      api<TestCase>(`/api/projects/${projectId}/test-cases`, { method: 'POST', body }),
    bulkCreateCases: (projectId: number, body: { suiteId?: number | null; flowId?: number | null; cases: TestCaseCreateRequest[] }) =>
      api<TestCase[]>(`/api/projects/${projectId}/test-cases/bulk`, { method: 'POST', body }),
    updateCase: (id: number, body: TestCaseUpdateRequest) =>
      api<TestCase>(`/api/test-cases/${id}`, { method: 'PATCH', body }),
    removeCase: (id: number) => api(`/api/test-cases/${id}`, { method: 'DELETE' }),

    /* ── Flows ── */
    listFlows: (projectId: number) => api<TestFlowSummary[]>(`/api/projects/${projectId}/test-flows`),
    getFlow: (id: number) => api<TestFlow>(`/api/test-flows/${id}`),
    createFlow: (projectId: number, body: { name: string; updateId?: number | null }) =>
      api<TestFlow>(`/api/projects/${projectId}/test-flows`, { method: 'POST', body }),
    updateFlow: (id: number, body: { name?: string; updateId?: number; graph?: FlowGraph }) =>
      api<TestFlow>(`/api/test-flows/${id}`, { method: 'PATCH', body }),
    removeFlow: (id: number) => api(`/api/test-flows/${id}`, { method: 'DELETE' }),

    /* ── Runs ── */
    listRunsByUpdate: (updateId: number) => api<TestRun[]>(`/api/updates/${updateId}/test-runs`),
    listRunsByProject: (projectId: number) => api<TestRun[]>(`/api/projects/${projectId}/test-runs`),
    createRun: (updateId: number, body: TestRunCreateRequest) =>
      api<TestRunDetail>(`/api/updates/${updateId}/test-runs`, { method: 'POST', body }),
    getRun: (id: number) => api<TestRunDetail>(`/api/test-runs/${id}`),
    /** 복제한 새 런 (같은 업데이트, 열린 상태). keepResults 가 false 면 결과·메모를 비우고 대기로 시작한다 */
    duplicateRun: (id: number, body: { name: string; keepResults: boolean }) =>
      api<TestRunDetail>(`/api/test-runs/${id}/duplicate`, { method: 'POST', body }),
    deleteRun: (id: number) => api(`/api/test-runs/${id}`, { method: 'DELETE' }),
    updateRun: (id: number, body: { closed: boolean }) =>
      api<TestRun>(`/api/test-runs/${id}`, { method: 'PATCH', body }),
    removeRun: (id: number) => api(`/api/test-runs/${id}`, { method: 'DELETE' }),
    updateRunCase: (id: number, body: { result?: TestRunCaseResult; note?: string; qaItemId?: number; role?: TestResultSlot }) =>
      api<TestRunCase>(`/api/test-run-cases/${id}`, { method: 'PATCH', body }),
    /** 회차별 시나리오 정보 전체 교체 (null 은 비움) */
    updateRunSuite: (id: number, body: Pick<TestRunSuite, 'owners' | 'ownerSubId' | 'reviewerId' | 'status' | 'result'
      | 'note' | 'startedAt' | 'completedAt' | 'reviewedAt'>) =>
      api<TestRunSuite>(`/api/test-run-suites/${id}`, { method: 'PUT', body }),
    /** 여러 시나리오의 담당자만 바꾼다 — 상태·결과·비고는 그대로 */
    assignRunSuites: (runId: number, body: TestAssigneesRequest) =>
      api<TestRunSuite[]>(`/api/test-runs/${runId}/assignees`, { method: 'PATCH', body }),
    /** 로그인한 사람이 지금 할 테스트 */
    myTodos: () => api<TestTodo[]>('/api/me/test-todos'),
  }
}
