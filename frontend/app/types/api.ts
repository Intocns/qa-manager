/**
 * 백엔드 DTO와 1:1 매핑되는 타입 정의.
 * springdoc-openapi 가 Spring Boot 4와 호환되면 openapi-typescript로 자동 생성 전환 예정.
 */

/* ─────────────── 공통 ─────────────── */
export interface ApiErrorBody {
  timestamp: string
  status: number
  code: string
  message: string
  details?: unknown
}

export interface AssigneeSummary {
  id: number
  name: string
  avatarUrl: string | null
}

/* ─────────────── Auth ─────────────── */
export interface LoginRequest {
  username: string
  password: string
}

/** 토큰은 HttpOnly 쿠키로 발행. body에는 user와 access TTL만 담김. */
export interface LoginResponse {
  expiresInSeconds: number
  user: Me
}

/**
 * 로그인/OTP 검증 통합 응답. (null 필드는 직렬화에서 제외됨)
 * - 인증 완료: authenticated=true, expiresInSeconds, user
 * - OTP 필요: authenticated=false, otpRequired=true, challengeId, maskedEmail, otpExpiresInSeconds
 */
export interface AuthResponse {
  authenticated: boolean
  otpRequired?: boolean
  expiresInSeconds?: number
  user?: Me
  challengeId?: string
  maskedEmail?: string
  otpExpiresInSeconds?: number
}

export interface OtpVerifyRequest {
  challengeId: string
  code: string
}

export interface OtpResendRequest {
  challengeId: string
}

/** 계정 권한. 직무 표기용 role(자유 텍스트)과 별개의 접근 제어 개념. */
export type AccountRole = 'ADMIN' | 'MEMBER'

export interface Me {
  id: number
  username: string
  name: string
  role: string | null
  accountRole: AccountRole
  avatarUrl: string | null
  /** true 면 임시 비밀번호 상태 — 비밀번호를 바꾸기 전까지 서버가 다른 API 를 403(PASSWORD_CHANGE_REQUIRED) 으로 막는다. */
  passwordResetRequired?: boolean
}

export interface UpdateMeRequest {
  name?: string
  avatarUrl?: string
}

export interface ChangeMyPasswordRequest {
  currentPassword: string
  newPassword: string
}

/* ─────────────── Member ─────────────── */
export interface Member {
  id: number
  username: string
  name: string
  email?: string | null
  role: string | null
  accountRole?: AccountRole
  avatarUrl: string | null
  teamsLinked?: boolean
  teamsNotifyEnabled?: boolean
}

/** POST /api/members/{id}/reset-password — 임시 비밀번호는 이 응답에 한 번만 실린다. */
export interface ResetPasswordResponse {
  temporaryPassword: string
}

export interface TeamsTestResult {
  success: boolean
  errorMessage?: string | null
  memberName?: string | null
  email?: string | null
  configOk: boolean
  notifyEnabled: boolean
  aadMapped: boolean
  teamsUserId?: string | null
  chatOk: boolean
  chatId?: string | null
  sent: boolean
}

/** 본인 알림 개인화 설정 (Teams 발송에만 적용). GET/PUT /api/me/notification-settings */
export interface NotificationSettings {
  teamsNotifyEnabled: boolean
  notifyQaEnabled: boolean
  notifyCommentEnabled: boolean
  notifyReplyEnabled: boolean
  quietHoursStart: string | null
  quietHoursEnd: string | null
}

export interface MemberCreateRequest {
  username: string
  password: string
  name: string
  role?: string
  avatarUrl?: string
}

export interface MemberUpdateRequest {
  name?: string
  role?: string
  avatarUrl?: string
}

/* ─────────────── Project ─────────────── */
export type ProjectStatus = 'active' | 'completed' | 'paused'

/** 프로젝트에 연결된 GitHub repo. */
export interface ProjectGithubRepoLink {
  installationId: number
  repoOwner: string
  repoName: string
}

export interface Project {
  id: number
  name: string
  description: string | null
  status: ProjectStatus
  pinned: boolean
  createdAt: string | null
  updatedAt: string | null
  /** 연결된 GitHub repo 목록 (미연결이면 빈 배열). */
  githubRepos?: ProjectGithubRepoLink[]
}

export interface ProjectCreateRequest {
  name: string
  description?: string
  status: 'ACTIVE' | 'COMPLETED' | 'PAUSED'
}

export interface ProjectUpdateRequest {
  name?: string
  description?: string
  status?: 'ACTIVE' | 'COMPLETED' | 'PAUSED'
  /** GitHub repo 연결 목록 전체 교체. 생략하면 변경 없음, 빈 배열이면 전부 해제. */
  githubRepos?: ProjectGithubRepoLink[]
}

/* ─────────────── ProjectUpdate (버전) ─────────────── */
export type UpdateStatus = 'in_progress' | 'testing' | 'released'

/** 업데이트 내용(Markdown) 최대 글자 수 — 백엔드 UpdateDto 의 description 제한과 같다 */
export const UPDATE_CONTENT_MAX = 4000
/** QA 설명(Markdown) 최대 글자 수 — 백엔드 QaDto 의 description 제한과 같다 */
export const QA_DESCRIPTION_MAX = 4000

export interface ProjectUpdate {
  id: number
  projectId: number
  version: string
  title: string
  /** 화면 이름은 '내용'. Markdown 으로 저장한다. */
  description: string | null
  status: UpdateStatus
  createdAt: string | null
  updatedAt: string | null
}

export interface UpdateCreateRequest {
  version: string
  title: string
  description?: string
  status: 'IN_PROGRESS' | 'TESTING' | 'RELEASED'
}

export type UpdatePatchRequest = Partial<UpdateCreateRequest>

/** POST /api/updates/{id}/duplicate — 테스트 런은 항상 복제된다. */
export interface UpdateDuplicateRequest {
  version: string
  title: string
  /** 생략하면 원본 내용을 쓴다. */
  description?: string
  /** QA 항목도 새 QA 로 복제 (코멘트·변경 이력·GitHub 이슈 연결 제외). */
  copyQaItems: boolean
  /** 실행 결과·메모·종료 여부까지 복제. false 면 모두 대기 상태. */
  copyTestResults: boolean
  /** QA 를 복제할 때 확인완료 상태는 빼고 가져온다 (copyQaItems 가 false 면 무시). */
  excludeConfirmedQa?: boolean
}

/* ─────────────── QA Item ─────────────── */
export type QaStatus =
  | 'needs_fix'      // 수정필요
  | 'in_progress'    // 진행중
  | 'fix_done'       // 수정완료
  | 'confirmed'      // 확인완료
  | 'on_hold'        // 보류
  | 'needs_recheck'  // 추가확인필요

export type QaStatusUpper =
  | 'NEEDS_FIX'
  | 'IN_PROGRESS'
  | 'FIX_DONE'
  | 'CONFIRMED'
  | 'ON_HOLD'
  | 'NEEDS_RECHECK'
export type QaPriority = 'low' | 'medium' | 'high' | 'critical'

export interface QaItem {
  id: number
  updateId: number
  title: string
  description: string | null
  category: string | null
  status: QaStatus
  tester: AssigneeSummary | null
  assignee1: AssigneeSummary | null
  assignee2: AssigneeSummary | null
  priority: QaPriority
  images: string[]
  createdAt: string | null
  updatedAt: string | null
  /** 연결된 GitHub 이슈. non_null 직렬화라 미연결 시 필드 자체가 생략됨. */
  githubIssue?: GithubIssueInfo | null
  /** 런에서 FAIL 로 만든 QA 의 원본 TC id. 그냥 등록한 QA 는 생략. */
  testCaseId?: number | null
  /** 원본 TC 요약 — 단건 조회(GET /api/qa/{id})에서만 채워진다. */
  testCase?: { id: number; code: string | null; title: string } | null
}

/** GET /api/qa/page 응답 */
export interface QaPage {
  content: QaItem[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** 프로젝트별 QA 개수/해결(수정완료+확인완료) 개수 */
export interface QaProjectSummary {
  projectId: number
  count: number
  resolved: number
  /** 수정필요 상태 건수 (사이드바 배지) */
  needsFix: number
}

/** GET /api/qa/dashboard-stats 응답. mine=true 조회 시 모든 수치가 '내 작업' 기준 */
export interface QaDashboardStats {
  total: number
  needsFix: number
  inProgress: number
  fixDone: number
  confirmed: number
  onHold: number
  needsRecheck: number
  critical: number
  byProject: QaProjectSummary[]
}

export interface QaCreateRequest {
  updateId: number
  title: string
  description?: string
  category?: string
  status: QaStatusUpper
  /** null/생략하면 현재 로그인 사용자가 tester 로 자동 지정됨. */
  testerId?: number
  assignee1Id?: number
  assignee2Id?: number
  priority: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'
  images?: string[]
  /** true 면 프로젝트에 연결된 repo 에 GitHub 이슈를 함께 생성. */
  createGithubIssue?: boolean
  /** 이슈를 생성할 repo (프로젝트에 여러 repo 연결 시). 생략 시 첫 번째 연결 repo. */
  githubRepoOwner?: string
  githubRepoName?: string
  /** 런에서 FAIL 로 만들 때 그 실행 항목의 원본 TC id. */
  testCaseId?: number
}

export interface QaPatchRequest {
  updateId?: number
  title?: string
  description?: string
  category?: string
  status?: QaCreateRequest['status']
  testerId?: number
  assignee1Id?: number
  assignee2Id?: number
  priority?: QaCreateRequest['priority']
  images?: string[]
  clearTester?: boolean
  clearAssignee1?: boolean
  clearAssignee2?: boolean
}

export interface QaHistoryEntry {
  id: number
  field: string
  oldValue: string | null
  newValue: string | null
  changedBy: AssigneeSummary | null
  changedAt: string | null
  /** 되돌린 시각. null 이면 되돌리지 않은 이력. */
  revertedAt: string | null
  /** 로그인 사용자가 이 이력을 되돌릴 수 있는지 (서버 판단). */
  canRevert: boolean
}

/* ─────────────── QA Comment ─────────────── */
export interface QaComment {
  id: number
  qaItemId: number
  parentId?: number | null
  author: AssigneeSummary
  content: string
  images: string[]
  reactions: Record<string, number[]>
  createdAt: string | null
  updatedAt: string | null
}

export interface CommentCreateRequest {
  parentId?: number
  content: string
  images?: string[]
  /** @멘션된 멤버 id (자동완성에서 pick 한 항목만 누적). 알림 발송 대상. */
  mentionedMemberIds?: number[]
}

export interface CommentUpdateRequest {
  content: string
  images?: string[]
}

export interface ReactionRequest {
  emoji: string
}

/* ─────────────── Notification ─────────────── */
export type NotificationType = 'qa' | 'update' | 'project' | 'mention' | 'comment' | 'reply' | 'test_run'

export interface Notification {
  id: number
  type: NotificationType
  /** QA 제목 스냅샷. 알림센터 첫 줄·데스크톱 알림 제목. 구버전 알림은 null → message 만 표시 */
  title: string | null
  /** 본문. 코멘트류는 "<문구>: <댓글 발췌>" */
  message: string
  projectId: number | null
  projectName: string | null
  qaItemId: number | null
  /** 테스트 담당자·확인자 지정 알림이 가리키는 런 */
  testRunId: number | null
  actorId: number | null
  actorName: string | null
  read: boolean
  createdAt: string | null
}

/* ─────────────── GitHub ─────────────── */
/** GET /api/github/app — GitHub App 연동 상태. */
export interface GithubAppStatus {
  configured: boolean
  appSlug: string | null
  appName: string | null
  /** 앱 설치/repo 추가 페이지. configured=false 면 null. */
  installUrl: string | null
}

/** POST /api/github/app/manifest — hidden form POST 로 GitHub 에 제출해야 함. */
export interface GithubManifestResponse {
  targetUrl: string
  manifest: string
}

export interface GithubRepo {
  installationId: number
  owner: string
  name: string
  fullName: string
  private: boolean
  htmlUrl: string
}

export interface GithubIssueInfo {
  issueNumber: number
  issueUrl: string
  state: 'open' | 'closed'
  repoOwner: string
  repoName: string
}

export interface GithubCommit {
  sha: string
  shortSha: string
  message: string
  authorName: string | null
  authorLogin: string | null
  avatarUrl: string | null
  htmlUrl: string
  committedAt: string | null
}

/* ─────────────── MCP ─────────────── */
/** GET /api/mcp/info — 비활성이면 serverUrl 은 null. */
export interface McpInfo { enabled: boolean; serverUrl: string | null }

/** GET /api/mcp/connections 한 줄. clientName 은 앱이 스스로 밝힌 이름(신뢰 불가) — 텍스트로만 렌더링한다. */
export interface McpConnection {
  id: number
  clientName: string
  scopes: string[]
  createdAt: string
  lastUsedAt: string | null
  expiresAt: string
}

/** GET /api/oauth/authorize/pending/{id} — 동의 화면 표시 정보. */
export interface OAuthPendingView {
  clientName: string
  scopes: string[]
  redirectHost: string
  /** redirect_uri 에서 쿼리·fragment 를 뺀 주소 (scheme://host[:port]/path) */
  redirectUri: string
}

/** POST /api/oauth/authorize/decision — 프론트가 이동할 주소. */
export interface OAuthDecisionResponse { redirectUrl: string }

/* ─────────────── File / S3 ─────────────── */
export interface PresignRequest {
  fileName: string
  contentType: string
  purpose: 'qa_image' | 'comment_image' | 'avatar'
  fileSize: number
}

export interface PresignResponse {
  key: string
  uploadUrl: string
  publicUrl: string
  expiresInSeconds: number
}

/* ─────────────── 테스트 케이스 관리 (스위트/케이스/플로우/런) ─────────────── */

export type TestCaseOrigin = 'MANUAL' | 'FLOW'
/** NT: 테스트 불가(환경 미비·Spec Out) · NA: 미구현·플랫폼 미지원 */
export type TestRunCaseResult = 'PENDING' | 'PASS' | 'FAIL' | 'BLOCKED' | 'SKIP' | 'NT' | 'NA'
/** 테스트 케이스 중요도 — P0 오픈 필수 · P1 일반 · P2 UI·드문 기능 (QA 우선순위와 별개) */
export type TestCasePriority = 'P0' | 'P1' | 'P2'
/** 실행 플랫폼. 런 생성 시 다중 선택하면 케이스 × 플랫폼으로 실행 항목이 확장된다. */
export type TestPlatform = 'PC' | 'ANDROID' | 'IOS'

export interface TestStep {
  action: string
  expected: string
  /** 스텝 참고 이미지(화면 시안 등). 플로우 노드 이미지가 케이스 생성 시 전달된다. */
  image?: string | null
}

/** 통합테스트 양식 필드 (시나리오 · TC 공통). 없으면 null. */
interface TestDetailFields {
  code?: string | null
  categoryMid?: string | null
  screenId?: string | null
  requirementId?: string | null
}

export interface TestSuite extends TestDetailFields {
  id: number
  projectId: number
  name: string
  sortOrder: number
  /** 대분류 */
  category?: string | null
  /** 시나리오 중요도 — TC 와 같은 P0/P1/P2 */
  priority?: TestCasePriority | null
  /** 시나리오 공통 사전조건 — 소속 TC 의 사전조건보다 먼저 적용 */
  precondition?: string | null
  expectedResult?: string | null
  /** 기본 수행 OS — 런 생성 시 기본 체크 */
  platforms?: TestPlatform[]
}

interface TestCaseDetailFields extends TestDetailFields {
  categorySub?: string | null
  testData?: string | null
}

export interface TestCase extends TestCaseDetailFields {
  id: number
  projectId: number
  suiteId: number | null
  title: string
  precondition: string | null
  steps: TestStep[]
  priority: TestCasePriority
  origin: TestCaseOrigin
  flowId: number | null
  flowStale: boolean
  createdAt: string
  updatedAt: string
  /** 수정 응답에만 — 이 수정으로 결과를 초기화한 진행 중 런 수와 실행 항목 수 */
  resetRuns?: number
  resetItems?: number
}

/** 케이스 수정 이력에서 바뀐 항목 */
export type TestCaseChangeField =
  | 'title' | 'precondition' | 'testData' | 'steps'
  | 'priority' | 'code' | 'categoryMid' | 'categorySub' | 'screenId' | 'requirementId'

/** steps 는 스텝 배열, 나머지는 문자열. 비어 있으면 null */
export interface TestCaseChange {
  field: TestCaseChangeField
  before: string | TestStep[] | null
  after: string | TestStep[] | null
}

/** 케이스 수정으로 결과를 초기화한 진행 중 런의 실행 항목 — 초기화 전 결과 */
export interface TestCaseResetItem {
  runId: number
  /** 그때의 런 이름 (런이 지워져도 남는다) */
  runName: string | null
  platform: string | null
  /** 케이스별 분기로 나뉜 런에서 그 항목이 속한 분기 이름 */
  branchLabel?: string | null
  mainResult: TestRunCaseResult
  subResult: TestRunCaseResult
}

/** 케이스 수정 한 번 */
export interface TestCaseHistoryEntry {
  id: number
  memberId: number | null
  createdAt: string
  changes: TestCaseChange[]
  resets?: TestCaseResetItem[] | null
}

export interface TestCaseCreateRequest extends TestCaseDetailFields {
  suiteId?: number | null
  title: string
  precondition?: string | null
  steps: TestStep[]
  priority?: TestCasePriority
}

export interface TestCaseUpdateRequest extends TestCaseDetailFields {
  /** 0 이면 미분류(스위트 해제)로 처리 */
  suiteId?: number
  title?: string
  precondition?: string
  steps?: TestStep[]
  priority?: TestCasePriority
}

/* 플로우 그래프 — 스키마는 프론트 소유, 백엔드는 JSON 통짜 저장 */
export type FlowNodeType = 'start' | 'end' | 'screen' | 'action' | 'decision'

export interface FlowNode {
  id: string
  type: FlowNodeType
  label: string
  /** 확인 포인트(기대 결과) — 경로→케이스 생성 시 스텝의 expected 가 된다 */
  expected?: string
  /** 노드 참고 이미지 URL (화면 시안/스크린샷) */
  image?: string
  position: { x: number; y: number }
}

export interface FlowEdge {
  id: string
  source: string
  target: string
  /** 분기 조건 라벨 (예/아니오 등) */
  label?: string
}

export interface FlowGraph {
  nodes: FlowNode[]
  edges: FlowEdge[]
}

/* 테스트 런의 시나리오 흐름 — 스키마는 프론트 소유, 백엔드는 JSON 통짜 저장. 계산은 utils/runFlow.ts */
export interface XY { x: number; y: number }
export interface RunFlowStart { id: string; type: 'start'; position: XY }
export interface RunFlowScenario {
  id: string
  type: 'scenario'
  suiteId: number
  /** 케이스별로 나눌 기준 분기 id. 비면 한 번만 수행 */
  basis: string[]
  /** 나뉜 케이스 중 이번 런에서 뺀 branchKey */
  skip: string[]
  position: XY
}
export interface RunFlowBranch { id: string; label: string }
export interface RunFlowFork { id: string; type: 'fork'; name: string; branches: RunFlowBranch[]; position: XY }
export type RunFlowNode = RunFlowStart | RunFlowScenario | RunFlowFork
export interface RunFlowEdge {
  id: string
  source: string
  target: string
  /** 분기에서 나가는 화살표가 어느 갈래인지 */
  branchId?: string
}
export interface RunFlow { nodes: RunFlowNode[]; edges: RunFlowEdge[] }

export interface TestFlowSummary {
  id: number
  projectId: number
  updateId: number | null
  name: string
  updatedAt: string
}

export interface TestFlow extends TestFlowSummary {
  graph: FlowGraph
}

export interface TestRunStats {
  total: number
  pass: number
  fail: number
  blocked: number
  skip: number
  nt: number
  na: number
  pending: number
}

/** OS 하나의 집계. platform 이 없으면 OS 구분 없는 공통 항목 */
export interface TestPlatformStats {
  platform?: TestPlatform | null
  stats: TestRunStats
}

export interface TestRun {
  id: number
  updateId: number
  name: string
  closedAt: string | null
  createdAt: string
  stats: TestRunStats
  /** OS별 집계(실행 항목 수). OS 구분이 없는 런은 빈 배열 */
  platformStats: TestPlatformStats[]
  /** 시나리오 담당자(정) — 시나리오 순서, 중복 없음 */
  ownerMainIds: number[]
  /** 담당자(정)가 빠진 OS가 하나라도 있는 시나리오 수 */
  unassignedSuites: number
}

/** 새 런에 넣을 케이스 하나와 실행할 OS. 비우면 OS 구분 없이 1회 */
export interface TestRunItemRequest {
  caseId: number
  platforms: TestPlatform[]
}

/** branchKey 를 빼면 그 시나리오의 모든 케이스에 지정한다 */
export interface TestRunOwnerRequest { suiteId: number; platform: TestPlatform | null; memberId: number; branchKey?: string }

export interface TestRunCreateRequest {
  name: string
  /** 배열 순서가 런 안 순서 */
  items: TestRunItemRequest[]
  /** 이 런에서 같은 시나리오의 담당자·확인자를 이어받는다 */
  ownersFromRunId?: number
  /** 시나리오 × OS 담당자(정). ownersFromRunId 보다 우선하고 memberId 0 은 미지정 */
  owners?: TestRunOwnerRequest[]
  /** 이 런의 시나리오 순서 */
  suiteOrder?: number[]
  /** 분기가 있는 흐름. 순서도 흐름이 정하므로 suiteOrder 와 함께 보내지 않는다. scenarios 는 수행 순서 */
  flow?: { graph: RunFlow; scenarios: { suiteId: number; node: string; branchKey: string; branchLabel: string | null }[] }
}

/** GET /api/me/test-todos — 로그인한 사람이 지금 할 테스트 (런 시나리오 하나) */
export interface TestTodo {
  runSuiteId: number
  runId: number
  runName: string
  updateVersion: string
  projectId: number
  projectName: string
  suiteCode: string | null
  suiteName: string
  /** 흐름에서 나뉜 케이스 이름 */
  branchLabel?: string | null
  role: 'OWNER_MAIN' | 'OWNER_SUB' | 'REVIEWER'
  status: TestRunSuiteStatus
  total: number
  executed: number
  fail: number
  remaining: { platform: TestPlatform | null; count: number }[]
  /** 남은 첫 실행 항목. 없으면 null */
  nextRunCaseId: number | null
}

/** PATCH /api/test-runs/{id}/assignees — 보내지 않은 역할은 유지, 0 은 해제 */
export interface TestAssigneesRequest {
  runSuiteIds: number[]
  /** 모든 OS의 담당자(정) */
  ownerMainId?: number
  ownerSubId?: number
  reviewerId?: number
  /** OS별 담당자(정). 시나리오에 없는 OS는 건너뛴다 */
  owners?: TestSuiteOwner[]
}

/** 시나리오의 OS별 담당자(정). platform 이 없으면 공통, memberId 가 없으면 미지정 */
export interface TestSuiteOwner {
  platform?: TestPlatform | null
  memberId?: number | null
}

/** 결과를 남기는 칸 — 담당자(정) / 담당자(부) */
export type TestResultSlot = 'MAIN' | 'SUB'

/** 담당자(부) 칸에 남긴 결과. 서버는 빈 값을 빼고 보낸다 */
export interface TestSubResult {
  result: TestRunCaseResult
  note?: string | null
  executedAt?: string | null
  executedBy?: number | null
}

export interface TestRunCase extends TestCaseDetailFields {
  id: number
  runId: number
  /** 소속 런 시나리오 (TestRunSuite.id). 스위트 없는 케이스는 null. */
  runSuiteId?: number | null
  caseId: number | null
  /** 실행 플랫폼. null 이면 플랫폼 구분 없는 공통 실행. */
  platform: TestPlatform | null
  sortOrder: number
  title: string
  precondition: string | null
  steps: TestStep[]
  priority: TestCasePriority
  /** 정·부 결과를 합친 OS 결과 */
  result: TestRunCaseResult
  /** 담당자(정) 칸의 결과. note·executedAt·executedBy 도 이 칸의 값이다 */
  mainResult: TestRunCaseResult
  note: string | null
  qaItemId: number | null
  executedAt: string | null
  /** 테스터 (멤버 id) */
  executedBy?: number | null
  sub: TestSubResult
  /** 런 복제 때 원본 TC 가 수정돼 최신 내용으로 바꾸고 결과를 대기로 되돌린 항목의 TC 수정 시각. 아니면 null */
  caseUpdatedAt?: string | null
}

export type TestRunSuiteStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'RETEST' | 'DONE'
export type TestRunSuiteResult = 'PENDING' | 'PASS' | 'FAIL' | 'BLOCKED' | 'NT'

/** 회차(런)별 시나리오 수행 정보. code/name/category 는 런 생성 시점 스냅샷. */
/** 케이스 수행 이력 — 런 하나의 플랫폼별 실행 항목 */
export interface TestCaseRunItem {
  runCaseId: number
  platform: TestPlatform | null
  /** 정·부 결과를 합친 값 */
  result: TestRunCaseResult
  mainResult: TestRunCaseResult
  executedBy: number | null
  executedAt: string | null
  note: string | null
  qaItemId: number | null
  sub: TestSubResult
  /** 흐름에서 나뉜 케이스 이름 */
  branchLabel?: string | null
}

/** 케이스 수행 이력 — 런 단위 (최신 런부터). snapshotChanged: 지금과 다른(수정 전) 내용으로 수행 */
export interface TestCaseRunHistory {
  runId: number
  runName: string
  updateId: number
  updateVersion: string | null
  updateTitle: string | null
  runCreatedAt: string
  closedAt: string | null
  snapshotChanged: boolean
  items: TestCaseRunItem[]
}

/** 케이스별 가장 최근 런의 결과와 마지막 수행 시각 */
export interface TestCaseLastResult {
  caseId: number
  runId: number
  runName: string
  results: TestRunCaseResult[]
  lastExecutedAt: string | null
  /** 그 런 이후 제목·사전 조건·테스트 데이터·스텝이 바뀜 */
  changedSinceRun: boolean
}

export interface TestRunSuite {
  id: number
  runId: number
  suiteId: number | null
  sortOrder: number
  code: string | null
  name: string
  category: string | null
  /** 시나리오 중요도·사전조건·예상결과 — 런 생성 시점 스냅샷 */
  priority: TestCasePriority | null
  precondition: string | null
  expectedResult: string | null
  /** 모든 OS의 담당자(정)가 같은 사람일 때만 값이 있다 */
  ownerMainId: number | null
  /** 실행 항목이 있는 OS마다 하나 (PC · Android · iOS · 공통 순) */
  owners: TestSuiteOwner[]
  ownerSubId: number | null
  reviewerId: number | null
  status: TestRunSuiteStatus
  result: TestRunSuiteResult
  note: string | null
  /** YYYY-MM-DD */
  startedAt: string | null
  completedAt: string | null
  reviewedAt: string | null
  /** 흐름의 카드 id. 분기가 없는 런은 비어 있다 */
  flowNode?: string | null
  /** 케이스별로 나뉜 항목의 갈래 조합. 한 번만 하면 빈 문자열 */
  branchKey?: string
  /** 케이스 이름 (기업 회원) */
  branchLabel?: string | null
}

export interface TestRunDetail {
  run: TestRun
  suites?: TestRunSuite[]
  cases: TestRunCase[]
  /** 분기가 있는 시나리오 흐름. 없으면 시나리오 순서대로 한 줄이다 */
  flow?: RunFlow | null
}

/* ─────────────── 통합 검색 ─────────────── */

export type SearchType = 'qa' | 'comment' | 'project' | 'update' | 'test_case'

export interface SearchItem {
  type: SearchType
  id: number
  title: string
  /** 본문 발췌 (질의어 주변) */
  snippet: string
  projectId: number | null
  projectName: string | null
  updateId: number | null
  qaItemId: number | null
  status: string | null
  updatedAt: string | null
}

/** GET /api/search 응답 */
export interface SearchResponse {
  query: string
  total: number
  /** 종류별 건수 (종류 필터와 무관) */
  counts: Partial<Record<SearchType, number>>
  items: SearchItem[]
  page: number
  size: number
}

/** 검색 인덱스 현황 (관리자) — 원본/색인 건수, 마지막 재생성 */
export interface SearchStatus {
  indexed: Record<SearchType, number>
  source: Record<SearchType, number>
  total: number
  lastReindexAt: string | null
  lastReindexMs: number | null
  /** startup | schedule | manual | repair */
  lastTrigger: string | null
  running: boolean
}

/** 색인 상태 검사 결과 (관리자) */
export interface SearchCheck {
  checkedAt: string
  ok: boolean
  issues: number
  byType: Record<SearchType, SearchTypeReport>
}

export interface SearchTypeReport {
  source: number
  indexed: number
  /** 원본에는 있는데 문서가 없음 */
  missing: number
  /** 문서는 있는데 원본이 없음 */
  orphan: number
  /** 내용이 바뀌었는데 문서가 갱신되지 않음 */
  stale: number
  sampleMissing: number[]
  sampleOrphan: number[]
  sampleStale: number[]
}

/** 지금 응답한 백엔드의 빌드 (GET /api/build). 기록이 없으면(로컬 개발) 응답 없음. */
export interface BuildInfo {
  number: number
  commit: string
  deployedAt: string
}

export interface PatchNote {
  id: number
  title: string
  content: string | null
  buildNumber: number | null
  createdAt: string
  updatedAt: string
}

export interface PatchNoteRequest {
  title: string
  content?: string
  buildNumber?: number | null
}
