import { markdownToPlain } from '~/utils/markdownText'
import type {
  CommentCreateRequest,
  CommentUpdateRequest,
  FlowGraph,
  ProjectCreateRequest,
  ProjectUpdateRequest,
  QaCreateRequest,
  QaPatchRequest,
  QaPriority,
  QaStatus,
  TestCaseChange,
  TestCaseChangeField,
  TestCaseCreateRequest,
  TestCasePriority,
  TestCaseResetItem,
  TestCaseRunHistory,
  TestCaseUpdateRequest,
  TestPlatform,
  TestResultSlot,
  TestRunCaseResult,
  TestRunCreateRequest,
  TestRunItemRequest,
  TestRunOwnerRequest,
  TestStep,
  TestSuiteOwner,
  TestTodo,
  UpdateCreateRequest,
  UpdateDuplicateRequest,
  UpdatePatchRequest,
} from '~/types/api'
import { useNuxtApp } from '#app'
import type { DemoComment, DemoProject, DemoQa, DemoTestCase, DemoTestFlow, DemoTestRun, DemoTestRunCase, DemoTestRunSuite, DemoTestSuite, DemoUpdate } from './types'
import { DemoDb, getDemoDb } from './db'
import { suiteTitle } from '~/utils/caseRows'
import { isClosedQaStatus } from '~/composables/useSelectOptions'
import { combineSlots, hasSubRecord, PLATFORM_KEYS, PLATFORM_LABELS, platformKey, platformKeysOf, platformOf, slotResult } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'
import { activePlatforms, ownersFromRun } from '~/utils/testRunSetup'

/** ofetch 와 유사한 에러 객체. composable 들이 e.data(ApiErrorBody) / e.status 를 읽는다. */
function apiError(status: number, code: string, message: string, details?: unknown) {
  const data = { timestamp: new Date().toISOString(), status, code, message, details }
  const err = new Error(message) as Error & Record<string, unknown>
  err.status = status
  err.statusCode = status
  err.data = data
  err.response = { status, _data: data }
  return err
}

/** 호출 시점에 i18n 에 lazy 접근. nuxt 컨텍스트 밖(테스트 등)에서는 한국어 폴백. */
function tr(key: string, fallback: string, params?: Record<string, unknown>): string {
  try {
    const { $i18n } = useNuxtApp() as any
    if ($i18n?.t) return params ? $i18n.t(key, params) : $i18n.t(key)
  } catch { /* nuxt 컨텍스트 밖 */ }
  return fallback
}

const FORBIDDEN = () =>
  apiError(403, 'DEMO_READONLY', tr('demo.api.readonly', '데모 모드에서는 사용할 수 없는 기능입니다.'))

// 테스트 엔티티(스위트/케이스/플로우/런) 404 — 신규 i18n 키 없이 근사 키(qaNotFound)를 재사용.
const TESTING_NOT_FOUND = () =>
  apiError(404, 'NOT_FOUND', tr('demo.api.qaNotFound', 'QA 항목을 찾을 수 없습니다.'))

/** 종료된 런은 다시 열기 전까지 고칠 수 없다 (서버와 같은 409) */
const requireOpenRun = (db: DemoDb, runId: number) => {
  if (db.state.testRuns.find((r) => r.id === runId)?.closedAt) {
    throw apiError(409, 'CONFLICT', tr('demo.api.runClosed', '종료된 런입니다. 수정하려면 다시 열어주세요.'))
  }
}

const lower = (v: string | undefined): string => (v ?? '').toLowerCase()

/* ─────────────── 로그인 OTP (데모: 코드 123456 고정) ───────────────
 * 챌린지는 인메모리 보관 — 새로고침하면 만료되어 처음부터 다시 로그인 (백엔드 만료와 동일 UX). */
const OTP_DEMO_CODE = '123456'

/** 데모 통합 검색 — 서버의 search_document 와 같은 종류·정렬(제목 일치 → 본문 일치)을 부분 일치로 흉내 낸다 */
function demoSearch(db: DemoDb, q: string, types: string[], projectId: number | null, page: number, size: number) {
  const query = q.trim().toLowerCase()
  const words = query.split(/[^\p{L}\p{N}]+/u).filter((w) => w.length > 0)
  type Doc = { type: string; id: number; title: string; body: string; projectId: number | null; updateId: number | null; qaItemId: number | null; status: string | null; updatedAt: string | null }
  const docs: Doc[] = []
  const projectOfUpdate = (updateId: number) => db.state.updates.find((u) => u.id === updateId)?.projectId ?? null
  for (const p of db.state.projects) docs.push({ type: 'project', id: p.id, title: p.name, body: p.description ?? '', projectId: p.id, updateId: null, qaItemId: null, status: p.status, updatedAt: p.updatedAt })
  for (const u of db.state.updates) docs.push({ type: 'update', id: u.id, title: `${u.version} ${u.title}`, body: markdownToPlain(u.description), projectId: u.projectId, updateId: u.id, qaItemId: null, status: u.status, updatedAt: u.updatedAt })
  for (const x of db.state.qa) docs.push({ type: 'qa', id: x.id, title: x.title, body: (x.category ? `[${x.category}] ` : '') + markdownToPlain(x.description), projectId: projectOfUpdate(x.updateId), updateId: x.updateId, qaItemId: x.id, status: x.status, updatedAt: x.updatedAt })
  for (const c of db.state.comments) {
    const x = db.state.qa.find((y) => y.id === c.qaItemId)
    if (!x) continue
    docs.push({ type: 'comment', id: c.id, title: `#${x.id} ${x.title}`, body: c.content, projectId: projectOfUpdate(x.updateId), updateId: x.updateId, qaItemId: x.id, status: x.status, updatedAt: c.updatedAt })
  }
  for (const tc of db.state.testCases) docs.push({ type: 'test_case', id: tc.id, title: tc.title, body: [tc.precondition ?? '', ...tc.steps.map((st) => `${st.action} → ${st.expected}`)].join('\n'), projectId: tc.projectId, updateId: null, qaItemId: null, status: tc.priority, updatedAt: tc.updatedAt })
  const matches = (d: Doc) => {
    if (words.length === 0) return false
    const text = `${d.title}\n${d.body}`.toLowerCase()
    return words.every((w) => text.includes(w))
  }
  let hits = docs.filter((d) => matches(d) && (projectId == null || d.projectId === projectId))
  const digits = query.startsWith('#') ? query.slice(1) : query
  if (/^\d{1,9}$/.test(digits)) {
    const direct = docs.find((d) => d.type === 'qa' && d.id === Number(digits) && (projectId == null || d.projectId === projectId))
    if (direct) hits = [direct, ...hits.filter((d) => !(d.type === 'qa' && d.id === direct.id))]
  }
  const counts: Record<string, number> = { qa: 0, comment: 0, project: 0, update: 0, test_case: 0 }
  for (const d of hits) counts[d.type] = (counts[d.type] ?? 0) + 1
  const filtered = types.length > 0 ? hits.filter((d) => types.includes(d.type)) : hits
  const titleHit = (d: Doc) => (d.title.toLowerCase().includes(query) ? 1 : 0)
  filtered.sort((a, b) => titleHit(b) - titleHit(a) || String(b.updatedAt ?? '').localeCompare(String(a.updatedAt ?? '')))
  const snippet = (body: string) => {
    const flat = body.replace(/\s+/g, ' ').trim()
    const at = words.map((w) => flat.toLowerCase().indexOf(w)).find((i) => i >= 0) ?? -1
    if (at < 0) return flat.length > 120 ? flat.slice(0, 120) + '…' : flat
    const start = Math.max(0, at - 60)
    return (start > 0 ? '…' : '') + flat.slice(start, at + 120) + (at + 120 < flat.length ? '…' : '')
  }
  const items = filtered.slice(page * size, page * size + size).map((d) => ({
    type: d.type, id: d.id, title: d.title, snippet: snippet(d.body), projectId: d.projectId,
    projectName: db.state.projects.find((p) => p.id === d.projectId)?.name ?? null,
    updateId: d.updateId, qaItemId: d.qaItemId, status: d.status, updatedAt: d.updatedAt,
  }))
  return { query: q, total: filtered.length, counts, items, page, size }
}

/** 데모 인덱스 현황/검사 — 데모는 원본에서 바로 검색하므로 항상 일치 */
let demoReindexAt: string | null = null
function demoSearchCounts(db: DemoDb) {
  return { qa: db.state.qa.length, comment: db.state.comments.length, project: db.state.projects.length, update: db.state.updates.length, test_case: db.state.testCases.length }
}
function demoSearchStatus(db: DemoDb) {
  const counts = demoSearchCounts(db)
  return { indexed: counts, source: counts, total: Object.values(counts).reduce((a, b) => a + b, 0), lastReindexAt: demoReindexAt, lastReindexMs: demoReindexAt ? 12 : null, lastTrigger: demoReindexAt ? 'manual' : null, running: false }
}
function demoSearchCheck(db: DemoDb) {
  const counts = demoSearchCounts(db)
  const byType = Object.fromEntries(Object.entries(counts).map(([k, n]) => [k, { source: n, indexed: n, missing: 0, orphan: 0, stale: 0, sampleMissing: [], sampleOrphan: [], sampleStale: [] }]))
  return { checkedAt: new Date().toISOString().slice(0, 19), ok: true, issues: 0, byType }
}

/** 프로젝트 정렬: 핀 우선 → 사용자별 저장 순서 → 배열 순서(신규가 앞). 서버 ProjectService.list 와 같은 규칙 */
function sortedProjects(db: DemoDb) {
  const uid = db.state.currentUserId
  const order = (uid != null && db.state.projectOrder?.[String(uid)]) || []
  const rank = new Map(order.map((id, i) => [id, i]))
  return [...db.state.projects].sort((a, b) => {
    const ap = uid != null && a.pinnedBy.includes(uid) ? 1 : 0
    const bp = uid != null && b.pinnedBy.includes(uid) ? 1 : 0
    if (ap !== bp) return bp - ap
    return (rank.get(a.id) ?? Infinity) - (rank.get(b.id) ?? Infinity)
  })
}
const OTP_MAX_ATTEMPTS = 5
const otpChallenges = new Map<string, { memberId: number; attempts: number }>()
let otpSeq = 0

function issueOtpChallenge(memberId: number): string {
  const id = `demo-otp-${++otpSeq}-${Math.random().toString(36).slice(2, 8)}`
  otpChallenges.set(id, { memberId, attempts: OTP_MAX_ATTEMPTS })
  return id
}

/** 백엔드 EmailMasker 유사 — 앞 1자만 남기고 마스킹. */
function maskEmail(email: string | null): string {
  if (!email || !email.includes('@')) return '***'
  const [local, domain] = email.split('@')
  return `${(local ?? '').slice(0, 1)}***@${domain}`
}

function requireUser(db: DemoDb) {
  const me = db.currentMember()
  if (!me) throw apiError(401, 'UNAUTHORIZED', tr('demo.api.loginRequired', '로그인이 필요합니다.'))
  return me
}

function requireAdmin(db: DemoDb) {
  const me = requireUser(db)
  if (me.accountRole !== 'ADMIN') {
    throw apiError(403, 'FORBIDDEN', tr('demo.api.adminOnly', '관리자만 사용할 수 있는 기능입니다.'))
  }
  return me
}

/* ─────────────── 테스트 담당자 (백엔드 TestAssignmentService 와 같은 규칙) ─────────────── */
/** 요청의 OS별 담당자(정)를 시나리오에 넣는다. 0·없음은 해제, 시나리오에 없는 OS는 건너뛴다 */
function setOwners(db: DemoDb, suite: DemoTestRunSuite, owners: TestSuiteOwner[]) {
  const keys = db.suitePlatforms(suite.id)
  const next = { ...suite.owners }
  for (const o of owners) {
    const key = platformKey(o.platform)
    if (!keys.includes(key)) continue
    if (o.memberId) next[key] = o.memberId
    else delete next[key]
  }
  suite.owners = next
}

function notifyAssigned(db: DemoDb, runId: number, changes: { before: DemoTestRunSuite; after: DemoTestRunSuite }[]) {
  const run = db.state.testRuns.find((r) => r.id === runId)
  for (const m of db.state.members) {
    if (!run || m.id === db.state.currentUserId) continue
    let owner = false
    let reviewer = false
    const names: string[] = []
    for (const { before, after } of changes) {
      const owned = PLATFORM_KEYS.filter((k) => after.owners[k] === m.id && before.owners[k] !== m.id && before.ownerSubId !== m.id)
      const sub = after.ownerSubId === m.id && before.ownerSubId !== m.id && !Object.values(before.owners).includes(m.id)
      const review = after.reviewerId === m.id && before.reviewerId !== m.id
      if (owned.length === 0 && !sub && !review) continue
      owner ||= owned.length > 0 || sub
      reviewer ||= review
      const os = owned.flatMap((k) => (k === 'COMMON' ? [] : [PLATFORM_LABELS[k]]))
      names.push(os.length > 0 ? `${suiteTitle(after)} (${os.join('·')})` : suiteTitle(after))
    }
    if (names.length === 0) continue
    const role = owner && reviewer ? '담당자·확인자' : owner ? '담당자' : '확인자'
    db.state.notifications.push({
      id: db.nextId(), recipientId: m.id, type: 'test_run', title: run.name,
      message: names.length === 1
        ? `시나리오의 ${role}로 지정되었습니다: ${names[0]}`
        : `시나리오 ${names.length}개의 ${role}로 지정되었습니다: ${names[0]} 외 ${names.length - 1}개`,
      projectId: db.state.updates.find((u) => u.id === run.updateId)?.projectId ?? null,
      qaItemId: null, testRunId: runId, actorId: db.state.currentUserId, read: false, createdAt: db.nowIso(),
    })
  }
}

const blankToNull = (v: string | null | undefined) => (v == null || v.trim() === '' ? null : v.trim())
const CASE_TEXT_FIELDS = ['title', 'precondition', 'testData', 'priority', 'code', 'categoryMid', 'categorySub', 'screenId', 'requirementId'] as const
/** 수행 내용 — 바뀌면 진행 중인 런의 결과를 초기화한다 */
const CASE_CONTENT_FIELDS: TestCaseChangeField[] = ['title', 'precondition', 'testData', 'steps']

type CaseContent = Pick<DemoTestCase, typeof CASE_TEXT_FIELDS[number] | 'steps'>

/** 케이스 수정 전후에서 바뀐 항목 (빈 값과 null 은 같게, 스텝은 값으로 비교) */
function diffCase(before: CaseContent, after: CaseContent): TestCaseChange[] {
  const changes: TestCaseChange[] = []
  const text = (field: typeof CASE_TEXT_FIELDS[number]) => {
    const b = blankToNull(before[field])
    const a = blankToNull(after[field])
    if (b !== a) changes.push({ field, before: b, after: a })
  }
  const stepsKey = (steps: TestStep[]) => JSON.stringify(steps.map((x) => [x.action, x.expected, x.image ?? null]))
  for (const f of ['title', 'precondition', 'testData'] as const) text(f)
  if (stepsKey(before.steps) !== stepsKey(after.steps)) changes.push({ field: 'steps', before: before.steps, after: after.steps })
  for (const f of ['priority', 'code', 'categoryMid', 'categorySub', 'screenId', 'requirementId'] as const) text(f)
  return changes
}

const caseContentChanged = (item: CaseContent, tc: CaseContent) =>
  diffCase(item, tc).some((c) => CASE_CONTENT_FIELDS.includes(c.field))

/** 실행 항목에 복사해 둔 케이스 내용을 지금 케이스로 바꾼다 (결과는 그대로) */
function applyCaseSnapshot(item: DemoTestRunCase, tc: DemoTestCase) {
  Object.assign(item, Object.fromEntries(CASE_TEXT_FIELDS.map((f) => [f, tc[f] ?? null])))
  item.steps = JSON.parse(JSON.stringify(tc.steps))
}

/** 런과 실행 항목을 복사한다 — 결과를 유지하지 않으면 모두 대기로. qaIds 는 원본 QA id → 복제된 QA id */
function copyRun(
  db: DemoDb,
  src: DemoTestRun,
  opts: { updateId: number; name: string; keepResults: boolean; qaIds?: Map<number, number> },
): DemoTestRun {
  const run: DemoTestRun = {
    ...src,
    id: db.nextId(),
    updateId: opts.updateId,
    name: opts.name,
    closedAt: opts.keepResults ? src.closedAt : null,
    createdAt: db.nowIso(),
  }
  const runSuiteOf = new Map<number, number>()
  for (const s of db.runSuites(src.id)) {
    const copy: DemoTestRunSuite = { ...s, id: db.nextId(), runId: run.id, owners: { ...s.owners } }
    if (!opts.keepResults) Object.assign(copy, { status: 'NOT_STARTED', result: 'PENDING', note: null, startedAt: null, completedAt: null, reviewedAt: null })
    runSuiteOf.set(s.id, copy.id)
    db.state.testRunSuites.push(copy)
  }
  for (const c of db.state.testRunCases.filter((x) => x.runId === src.id)) {
    const copy: DemoTestRunCase = {
      ...c,
      id: db.nextId(),
      runId: run.id,
      runSuiteId: c.runSuiteId != null ? runSuiteOf.get(c.runSuiteId) ?? null : null,
      steps: JSON.parse(JSON.stringify(c.steps)),
      sub: { ...c.sub },
      qaItemId: c.qaItemId != null ? opts.qaIds?.get(c.qaItemId) ?? c.qaItemId : null,
    }
    // 케이스 내용은 지금 TC 로 채우고, 수행 내용이 바뀐 항목은 결과를 유지해도 대기로 시작한다 (삭제된 TC 는 옛 내용 그대로)
    const current = c.caseId != null ? db.state.testCases.find((t) => t.id === c.caseId) : undefined
    const contentChanged = !!current && caseContentChanged(c, current)
    if (current) applyCaseSnapshot(copy, current)
    if (!opts.keepResults || contentChanged) Object.assign(copy, { result: 'PENDING', mainResult: 'PENDING', note: null, qaItemId: null, executedAt: null, executedBy: null, sub: { result: 'PENDING' } })
    db.state.testRunCases.push(copy)
  }
  db.state.testRuns.unshift(run)
  return run
}

function demoTestTodos(db: DemoDb, me: number): TestTodo[] {
  const rank = (t: TestTodo) => (t.role === 'REVIEWER' ? 2 : t.role === 'OWNER_SUB' ? 3 : t.executed > 0 || t.status !== 'NOT_STARTED' ? 0 : 1)
  return db.state.testRuns
    .filter((r) => !r.closedAt)
    .sort((a, b) => b.id - a.id)
    .flatMap((run) => db.runSuites(run.id).flatMap((s): TestTodo[] => {
      const update = db.state.updates.find((u) => u.id === run.updateId)
      const project = db.state.projects.find((p) => p.id === update?.projectId)
      const all = db.state.testRunCases.filter((c) => c.runSuiteId === s.id).sort((a, b) => a.sortOrder - b.sortOrder)
      const mine = all.filter((c) => s.owners[platformKey(c.platform)] === me)
      const subCases = all.filter((c) => !mine.includes(c)) // 정과 부를 겸한 OS는 정의 칸만 쓴다
      const hasPending = (cs: DemoTestRunCase[], slot: TestResultSlot) => cs.some((c) => slotResult(c, slot) === 'PENDING')
      const undecided = s.result === 'PENDING'
      const retest = s.status === 'RETEST'
      const role = mine.length > 0 && (retest || hasPending(mine, 'MAIN')) ? 'OWNER_MAIN'
        : all.length > 0 && !hasPending(all, 'MAIN') && undecided && s.reviewerId === me ? 'REVIEWER'
          : (retest || (undecided && s.status !== 'DONE' && hasPending(subCases, 'SUB'))) && s.ownerSubId === me ? 'OWNER_SUB' : null
      if (!role || !update || !project) return []
      // 정·부는 자기 칸, 확인자는 합친 결과
      const cases = role === 'OWNER_MAIN' ? mine : role === 'OWNER_SUB' ? subCases : all
      const resultOf = (c: DemoTestRunCase) => (role === 'REVIEWER' ? c.result : slotResult(c, role === 'OWNER_SUB' ? 'SUB' : 'MAIN'))
      const pending = cases.filter((c) => resultOf(c) === 'PENDING')
      return [{
        runSuiteId: s.id, runId: run.id, runName: run.name, updateVersion: update.version, projectId: project.id, projectName: project.name,
        suiteCode: s.code, suiteName: s.name, branchLabel: s.branchLabel, role, status: s.status, total: cases.length, executed: cases.length - pending.length,
        fail: cases.filter((c) => resultOf(c) === 'FAIL').length,
        remaining: platformKeysOf(pending)
          .map((k) => ({ platform: platformOf(k), count: pending.filter((c) => platformKey(c.platform) === k).length })),
        nextRunCaseId: role === 'REVIEWER' ? null : pending[0]?.id ?? null,
      }]
    }))
    .sort((a, b) => rank(a) - rank(b))
}

/* ─────────────── 연쇄 삭제 ─────────────── */
/** QA 목록 공통 필터 (/api/qa · /api/qa/page) */
function filterDemoQa(query: Record<string, unknown>, db: DemoDb) {
  let list = db.state.qa
  if (query.projectId != null && query.projectId !== '') {
    const pid = Number(query.projectId)
    const updateIds = new Set(db.state.updates.filter((u) => u.projectId === pid).map((u) => u.id))
    list = list.filter((q) => updateIds.has(q.updateId))
  }
  if (query.updateId != null && query.updateId !== '') list = list.filter((q) => q.updateId === Number(query.updateId))
  if (query.status) list = list.filter((q) => q.status === lower(String(query.status)))
  if (query.priority) list = list.filter((q) => q.priority === lower(String(query.priority)))
  if (query.assigneeId != null && query.assigneeId !== '') {
    const aid = Number(query.assigneeId)
    list = list.filter((q) => q.assignee1Id === aid || q.assignee2Id === aid)
  }
  if (query.testerId != null && query.testerId !== '') list = list.filter((q) => q.testerId === Number(query.testerId))
  return list
}

function cascadeDeleteUpdates(db: DemoDb, updateIds: number[]) {
  const s = db.state
  const qaIds = s.qa.filter((q) => updateIds.includes(q.updateId)).map((q) => q.id)
  s.comments = s.comments.filter((c) => !qaIds.includes(c.qaItemId))
  s.qa = s.qa.filter((q) => !updateIds.includes(q.updateId))
  s.updates = s.updates.filter((u) => !updateIds.includes(u.id))
  // 테스트 런은 업데이트 소속 — 함께 제거하고, 플로우는 연결만 해제.
  const runIds = s.testRuns.filter((r) => updateIds.includes(r.updateId)).map((r) => r.id)
  s.testRunCases = s.testRunCases.filter((c) => !runIds.includes(c.runId))
  s.testRunSuites = s.testRunSuites.filter((x) => !runIds.includes(x.runId))
  s.testRuns = s.testRuns.filter((r) => !updateIds.includes(r.updateId))
  for (const f of s.testFlows) {
    if (f.updateId != null && updateIds.includes(f.updateId)) f.updateId = null
  }
}

interface Ctx {
  params: string[]
  query: Record<string, unknown>
  body: any
  db: DemoDb
}
type Handler = (ctx: Ctx) => unknown

interface Route {
  method: string
  pattern: RegExp
  handler: Handler
}

/** 더 구체적인 경로를 먼저 둔다(정규식 선행 매칭). */
const ROUTES: Route[] = [
  /* ── Auth / Me ── */
  {
    method: 'POST',
    pattern: /^\/api\/auth\/login$/,
    handler: ({ body, db }) => {
      const username = String(body?.username ?? '')
      const member = db.state.members.find((m) => m.username === username)
      // 데모는 안내된 시드 계정만 허용(비밀번호는 검증하지 않음 — 실제 인증이 아님).
      if (!member) throw apiError(401, 'INVALID_CREDENTIALS', tr('demo.api.invalidAccount', '데모 계정이 아닙니다. 안내된 계정으로 로그인하세요.'))
      // OTP 체험 계정: 2단계(이메일 OTP) 화면으로 진입시킨다.
      if (member.otpEnabled) {
        return {
          authenticated: false,
          otpRequired: true,
          challengeId: issueOtpChallenge(member.id),
          maskedEmail: maskEmail(member.email),
          otpExpiresInSeconds: 300,
        }
      }
      db.state.currentUserId = member.id
      db.save()
      return { authenticated: true, expiresInSeconds: 3600, user: db.meDto(member) }
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/auth\/login\/otp\/verify$/,
    handler: ({ body, db }) => {
      const challengeId = String(body?.challengeId ?? '')
      const ch = otpChallenges.get(challengeId)
      if (!ch) throw apiError(401, 'UNAUTHORIZED', tr('demo.api.otpSessionExpired', '인증 세션이 만료되었습니다. 다시 로그인해 주세요.'))
      if (String(body?.code ?? '') !== OTP_DEMO_CODE) {
        ch.attempts -= 1
        if (ch.attempts <= 0) {
          otpChallenges.delete(challengeId)
          throw apiError(401, 'UNAUTHORIZED', tr('demo.api.otpTooManyAttempts', '시도 횟수를 초과했습니다. 다시 로그인해 주세요.'))
        }
        throw apiError(400, 'OTP_INVALID', tr('demo.api.otpInvalidCode', '인증 코드가 올바르지 않습니다.'), { remainingAttempts: ch.attempts })
      }
      otpChallenges.delete(challengeId)
      const member = db.member(ch.memberId)
      if (!member) throw apiError(401, 'UNAUTHORIZED', tr('demo.api.otpSessionExpired', '인증 세션이 만료되었습니다. 다시 로그인해 주세요.'))
      db.state.currentUserId = member.id
      db.save()
      return { authenticated: true, expiresInSeconds: 3600, user: db.meDto(member) }
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/auth\/login\/otp\/resend$/,
    handler: ({ body }) => {
      const challengeId = String(body?.challengeId ?? '')
      const ch = otpChallenges.get(challengeId)
      if (!ch) throw apiError(401, 'UNAUTHORIZED', tr('demo.api.otpSessionExpired', '인증 세션이 만료되었습니다. 다시 로그인해 주세요.'))
      otpChallenges.delete(challengeId)
      return {
        authenticated: false,
        otpRequired: true,
        challengeId: issueOtpChallenge(ch.memberId),
        otpExpiresInSeconds: 300,
      }
    },
  },
  { method: 'POST', pattern: /^\/api\/auth\/logout$/, handler: ({ db }) => { db.state.currentUserId = null; db.save(); return {} } },
  { method: 'POST', pattern: /^\/api\/auth\/refresh$/, handler: () => ({}) },
  { method: 'GET', pattern: /^\/api\/me$/, handler: ({ db }) => db.meDto(requireUser(db)) },
  {
    method: 'PATCH',
    pattern: /^\/api\/me$/,
    handler: ({ body, db }) => {
      const me = requireUser(db)
      if (typeof body?.name === 'string') me.name = body.name
      if (typeof body?.avatarUrl === 'string') me.avatarUrl = body.avatarUrl
      db.save()
      return db.meDto(me)
    },
  },
  { method: 'POST', pattern: /^\/api\/me\/password$/, handler: ({ db }) => { requireUser(db); return {} } },

  /* ── Members (데모: 읽기 전용) ── */
  { method: 'GET', pattern: /^\/api\/members$/, handler: ({ db }) => db.state.members.map((m) => db.memberDto(m)) },
  {
    method: 'GET',
    pattern: /^\/api\/members\/(\d+)$/,
    handler: ({ params, db }) => {
      const m = db.member(Number(params[0]))
      if (!m) throw apiError(404, 'NOT_FOUND', tr('demo.api.memberNotFound', '멤버를 찾을 수 없습니다.'))
      return db.memberDto(m)
    },
  },
  { method: 'POST', pattern: /^\/api\/members$/, handler: () => { throw FORBIDDEN() } },
  { method: 'PATCH', pattern: /^\/api\/members\/(\d+)$/, handler: () => { throw FORBIDDEN() } },
  { method: 'DELETE', pattern: /^\/api\/members\/(\d+)$/, handler: () => { throw FORBIDDEN() } },
  { method: 'PUT', pattern: /^\/api\/members\/(\d+)\/email$/, handler: () => { throw FORBIDDEN() } },
  { method: 'PUT', pattern: /^\/api\/members\/(\d+)\/teams-notify$/, handler: () => { throw FORBIDDEN() } },
  { method: 'POST', pattern: /^\/api\/members\/(\d+)\/teams-test$/, handler: () => { throw FORBIDDEN() } },
  { method: 'POST', pattern: /^\/api\/members\/(\d+)\/reset-password$/, handler: () => { throw FORBIDDEN() } },
  // 계정 권한 변경 — 데모에서도 실제로 동작 (이 브라우저의 localStorage 에만 반영).
  {
    method: 'PUT',
    pattern: /^\/api\/members\/(\d+)\/account-role$/,
    handler: ({ db, params, body }) => {
      const me = requireAdmin(db)
      const id = Number(params[0])
      if (me.id === id) {
        throw apiError(400, 'BAD_REQUEST', tr('demo.api.cannotChangeOwnRole', '자신의 권한은 변경할 수 없습니다.'))
      }
      const m = db.state.members.find((x) => x.id === id)
      if (!m) throw apiError(404, 'NOT_FOUND', tr('demo.api.memberNotFound', '멤버를 찾을 수 없습니다.'))
      const next = body?.accountRole
      if (next !== 'ADMIN' && next !== 'MEMBER') {
        throw apiError(400, 'BAD_REQUEST', tr('demo.api.invalidAccountRole', '올바르지 않은 권한 값입니다.'))
      }
      m.accountRole = next
      db.save()
      return db.memberDto(m)
    },
  },

  /* ── Projects ── */
  /* ── Search ── */
  {
    method: 'GET',
    pattern: /^\/api\/search$/,
    handler: ({ query, db }) => {
      requireUser(db)
      const types = typeof query.types === 'string' && query.types ? String(query.types).split(',') : []
      const projectId = query.projectId != null && query.projectId !== '' ? Number(query.projectId) : null
      const size = Math.min(Math.max(Number(query.size) || 20, 1), 50)
      return demoSearch(db, String(query.q ?? ''), types, projectId, Math.max(0, Number(query.page) || 0), size)
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/search\/status$/,
    handler: ({ db }) => { requireUser(db); return demoSearchStatus(db) },
  },
  {
    method: 'POST',
    pattern: /^\/api\/search\/check$/,
    handler: ({ db }) => { requireUser(db); return demoSearchCheck(db) },
  },
  {
    method: 'POST',
    pattern: /^\/api\/search\/repair$/,
    handler: ({ db }) => { requireUser(db); return demoSearchCheck(db) },
  },
  {
    method: 'POST',
    pattern: /^\/api\/search\/reindex$/,
    handler: ({ db }) => { requireUser(db); demoReindexAt = new Date().toISOString().slice(0, 19); return demoSearchStatus(db) },
  },
  /* ── Projects ── */
  /* ── Search ── */
  {
    method: 'GET',
    pattern: /^\/api\/search$/,
    handler: ({ query, db }) => {
      requireUser(db)
      const types = typeof query.types === 'string' && query.types ? String(query.types).split(',') : []
      const projectId = query.projectId != null && query.projectId !== '' ? Number(query.projectId) : null
      const size = Math.min(Math.max(Number(query.size) || 20, 1), 50)
      return demoSearch(db, String(query.q ?? ''), types, projectId, Math.max(0, Number(query.page) || 0), size)
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/search\/stats$/,
    handler: ({ db }) => {
      requireUser(db)
      const counts = { qa: db.state.qa.length, comment: db.state.comments.length, project: db.state.projects.length, update: db.state.updates.length, test_case: db.state.testCases.length }
      return { counts, total: Object.values(counts).reduce((a, b) => a + b, 0) }
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/search\/reindex$/,
    handler: ({ db }) => {
      requireUser(db)
      const counts = { qa: db.state.qa.length, comment: db.state.comments.length, project: db.state.projects.length, update: db.state.updates.length, test_case: db.state.testCases.length }
      return { counts, total: Object.values(counts).reduce((a, b) => a + b, 0) }
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/projects$/,
    handler: ({ db }) => {
      return sortedProjects(db).map((p) => db.projectDto(p))
    },
  },
  {
    method: 'PUT',
    pattern: /^\/api\/projects\/order$/,
    handler: ({ body, db }) => {
      const me = requireUser(db)
      const ids = ((body?.projectIds ?? []) as number[]).filter((id) => db.state.projects.some((p) => p.id === id))
      db.state.projectOrder = { ...(db.state.projectOrder ?? {}), [String(me.id)]: ids }
      db.save()
      return sortedProjects(db).map((p) => db.projectDto(p))
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/projects\/(\d+)$/,
    handler: ({ params, db }) => {
      const p = db.state.projects.find((x) => x.id === Number(params[0]))
      if (!p) throw apiError(404, 'NOT_FOUND', tr('demo.api.projectNotFound', '프로젝트를 찾을 수 없습니다.'))
      return db.projectDto(p)
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/projects$/,
    handler: ({ body, db }) => {
      requireUser(db)
      const req = body as ProjectCreateRequest
      const now = db.nowIso()
      const p: DemoProject = {
        id: db.nextId(),
        name: req.name,
        description: req.description ?? null,
        status: (lower(req.status) || 'active') as DemoProject['status'],
        pinnedBy: [],
        githubRepos: [],
        createdAt: now,
        updatedAt: now,
      }
      db.state.projects.unshift(p)
      db.save()
      return db.projectDto(p)
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/projects\/(\d+)$/,
    handler: ({ params, body, db }) => {
      const p = db.state.projects.find((x) => x.id === Number(params[0]))
      if (!p) throw apiError(404, 'NOT_FOUND', tr('demo.api.projectNotFound', '프로젝트를 찾을 수 없습니다.'))
      const req = body as ProjectUpdateRequest
      if (req.name !== undefined) p.name = req.name
      if (req.description !== undefined) p.description = req.description ?? null
      if (req.status !== undefined) p.status = lower(req.status) as DemoProject['status']
      if (req.githubRepos !== undefined) {
        p.githubRepos = (req.githubRepos ?? []).map((r) => ({
          installationId: r.installationId, repoOwner: r.repoOwner, repoName: r.repoName,
        }))
      }
      p.updatedAt = db.nowIso()
      db.save()
      return db.projectDto(p)
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/projects\/(\d+)$/,
    handler: ({ params, db }) => {
      const id = Number(params[0])
      const updIds = db.state.updates.filter((u) => u.projectId === id).map((u) => u.id)
      cascadeDeleteUpdates(db, updIds)
      // 프로젝트 소속 테스트 자산(스위트/케이스/플로우)도 함께 제거.
      db.state.testSuites = db.state.testSuites.filter((s) => s.projectId !== id)
      db.state.testCases = db.state.testCases.filter((t) => t.projectId !== id)
      db.state.testFlows = db.state.testFlows.filter((f) => f.projectId !== id)
      db.state.projects = db.state.projects.filter((p) => p.id !== id)
      db.save()
      return null
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/projects\/(\d+)\/pin$/,
    handler: ({ params, db }) => {
      const me = requireUser(db)
      const p = db.state.projects.find((x) => x.id === Number(params[0]))
      if (!p) throw apiError(404, 'NOT_FOUND', tr('demo.api.projectNotFound', '프로젝트를 찾을 수 없습니다.'))
      const i = p.pinnedBy.indexOf(me.id)
      if (i >= 0) p.pinnedBy.splice(i, 1)
      else p.pinnedBy.push(me.id)
      db.save()
      return { pinned: p.pinnedBy.includes(me.id) }
    },
  },

  /* ── Updates ── */
  { method: 'GET', pattern: /^\/api\/updates$/, handler: ({ db }) => [...db.state.updates].sort((a, b) => a.sortOrder - b.sortOrder).map((u) => db.updateDto(u)) },
  {
    method: 'GET',
    pattern: /^\/api\/projects\/(\d+)\/updates$/,
    handler: ({ params, db }) =>
      db.state.updates
        .filter((u) => u.projectId === Number(params[0]))
        .sort((a, b) => a.sortOrder - b.sortOrder)
        .map((u) => db.updateDto(u)),
  },
  {
    method: 'GET',
    pattern: /^\/api\/projects\/(\d+)\/updates\/pins$/,
    handler: ({ params, db }) => {
      const me = requireUser(db)
      return db.state.updates.filter((u) => u.projectId === Number(params[0]) && u.pinnedBy?.includes(me.id)).map((u) => u.id)
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/updates\/(\d+)\/pin$/,
    handler: ({ params, db }) => {
      const me = requireUser(db)
      const u = db.state.updates.find((x) => x.id === Number(params[0]))
      if (!u) throw apiError(404, 'NOT_FOUND', tr('demo.api.updateNotFound', '업데이트를 찾을 수 없습니다.'))
      const others = (u.pinnedBy ?? []).filter((id) => id !== me.id)
      const pinned = !u.pinnedBy?.includes(me.id)
      u.pinnedBy = pinned ? [...others, me.id] : others
      db.save()
      return { pinned }
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/projects\/(\d+)\/updates$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const projectId = Number(params[0])
      const req = body as UpdateCreateRequest
      const maxOrder = db.state.updates
        .filter((u) => u.projectId === projectId)
        .reduce((mx, u) => Math.max(mx, u.sortOrder), -1)
      const now = db.nowIso()
      const u: DemoUpdate = {
        id: db.nextId(),
        projectId,
        version: req.version,
        title: req.title,
        description: req.description ?? null,
        status: (lower(req.status) || 'in_progress') as DemoUpdate['status'],
        sortOrder: maxOrder + 1,
        createdAt: now,
        updatedAt: now,
      }
      db.state.updates.push(u)
      db.save()
      return db.updateDto(u)
    },
  },
  {
    method: 'PUT',
    pattern: /^\/api\/projects\/(\d+)\/updates\/order$/,
    handler: ({ params, body, db }) => {
      const projectId = Number(params[0])
      const ids: number[] = Array.isArray(body?.updateIds) ? body.updateIds : []
      ids.forEach((id, idx) => {
        const u = db.state.updates.find((x) => x.id === id && x.projectId === projectId)
        if (u) u.sortOrder = idx
      })
      db.save()
      return db.state.updates
        .filter((u) => u.projectId === projectId)
        .sort((a, b) => a.sortOrder - b.sortOrder)
        .map((u) => db.updateDto(u))
    },
  },
  { method: 'GET', pattern: /^\/api\/updates\/(\d+)$/, handler: ({ params, db }) => {
    const u = db.state.updates.find((x) => x.id === Number(params[0]))
    if (!u) throw apiError(404, 'NOT_FOUND', tr('demo.api.updateNotFound', '업데이트를 찾을 수 없습니다.'))
    return db.updateDto(u)
  } },
  {
    method: 'PATCH',
    pattern: /^\/api\/updates\/(\d+)$/,
    handler: ({ params, body, db }) => {
      const u = db.state.updates.find((x) => x.id === Number(params[0]))
      if (!u) throw apiError(404, 'NOT_FOUND', tr('demo.api.updateNotFound', '업데이트를 찾을 수 없습니다.'))
      const req = body as UpdatePatchRequest
      if (req.version !== undefined) u.version = req.version
      if (req.title !== undefined) u.title = req.title
      if (req.description !== undefined) u.description = req.description ?? null
      if (req.status !== undefined) u.status = lower(req.status) as DemoUpdate['status']
      u.updatedAt = db.nowIso()
      db.save()
      return db.updateDto(u)
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/updates\/(\d+)\/duplicate$/,
    handler: ({ params, body, db }) => {
      const src = db.state.updates.find((x) => x.id === Number(params[0]))
      if (!src) throw apiError(404, 'NOT_FOUND', tr('demo.api.updateNotFound', '업데이트를 찾을 수 없습니다.'))
      const req = body as UpdateDuplicateRequest
      const now = db.nowIso()
      const copy: DemoUpdate = {
        ...src,
        id: db.nextId(),
        version: req.version,
        title: req.title,
        description: req.description ?? src.description,
        status: 'in_progress',
        sortOrder: Math.min(...db.state.updates.filter((u) => u.projectId === src.projectId).map((u) => u.sortOrder)) - 1,
        createdAt: now,
        updatedAt: now,
      }
      db.state.updates.push(copy)
      // 서버와 같이 확인완료가 아닌 QA 는 복제하지 않고 새 업데이트로 옮긴다 (QA 번호가 같아 런의 QA 링크도 그대로)
      if (req.moveQaItems) {
        for (const q of db.state.qa) {
          if (q.updateId === src.id && !isClosedQaStatus(q.status)) q.updateId = copy.id
        }
      }
      for (const run of db.state.testRuns.filter((r) => r.updateId === src.id)) {
        copyRun(db, run, { updateId: copy.id, name: run.name, keepResults: req.copyTestResults, qaIds: new Map() })
      }
      db.save()
      return db.updateDto(copy)
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/updates\/(\d+)$/,
    handler: ({ params, db }) => {
      const id = Number(params[0])
      const open = db.state.qa.filter((q) => q.updateId === id && !isClosedQaStatus(q.status)).length
      if (open > 0) throw apiError(409, 'CONFLICT', tr('demo.api.updateHasOpenQa', `미해결 QA ${open}건이 있어 삭제할 수 없습니다. QA 를 다른 업데이트로 옮긴 뒤 삭제하세요.`, { n: open }))
      cascadeDeleteUpdates(db, [id])
      db.save()
      return null
    },
  },

  /* ── QA ── */
  {
    method: 'GET',
    pattern: /^\/api\/qa$/,
    handler: ({ query, db }) => filterDemoQa(query, db).map((q) => db.qaDto(q)),
  },
  {
    method: 'GET',
    pattern: /^\/api\/qa\/page$/,
    handler: ({ query, db }) => {
      const size = [10, 50, 100].includes(Number(query.size)) ? Number(query.size) : 10
      const page = Math.max(0, Number(query.page) || 0)
      let list = filterDemoQa(query, db)
      const text = String(query.q ?? '').trim().toLowerCase()
      if (text) {
        list = list.filter((q) => {
          const d = db.qaDto(q)
          return [d.title, d.description, d.tester?.name, d.assignee1?.name, d.assignee2?.name]
            .some((v) => (v ?? '').toLowerCase().includes(text))
        })
      }
      if (String(query.mine) === 'true') {
        const uid = db.state.currentUserId
        list = list.filter((q) => q.testerId === uid || q.assignee1Id === uid || q.assignee2Id === uid)
      }
      if (String(query.hideReleased) === 'true') {
        const released = new Set(db.state.updates.filter((u) => u.status === 'released').map((u) => u.id))
        list = list.filter((q) => !released.has(q.updateId))
      }
      return {
        content: list.slice(page * size, page * size + size).map((q) => db.qaDto(q)),
        page,
        size,
        totalElements: list.length,
        totalPages: Math.ceil(list.length / size),
      }
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/qa\/dashboard-stats$/,
    handler: ({ query, db }) => {
      const uid = String(query.mine) === 'true' ? requireUser(db).id : null
      const list = uid == null
        ? db.state.qa
        : db.state.qa.filter((q) => q.testerId === uid || q.assignee1Id === uid || q.assignee2Id === uid)
      const count = (s: QaStatus) => list.filter((q) => q.status === s).length
      const byProject = new Map<number, { count: number; resolved: number; needsFix: number }>()
      for (const q of list) {
        const upd = db.state.updates.find((u) => u.id === q.updateId)
        if (!upd) continue
        const s = byProject.get(upd.projectId) ?? { count: 0, resolved: 0, needsFix: 0 }
        s.count += 1
        if (q.status === 'fix_done' || isClosedQaStatus(q.status)) s.resolved += 1
        if (q.status === 'needs_fix') s.needsFix += 1
        byProject.set(upd.projectId, s)
      }
      return {
        total: list.length,
        needsFix: count('needs_fix'),
        inProgress: count('in_progress'),
        fixDone: count('fix_done'),
        confirmed: count('confirmed'),
        onHold: count('on_hold'),
        needsRecheck: count('needs_recheck'),
        notApplicable: count('not_applicable'),
        critical: list.filter((q) => q.priority === 'critical').length,
        byProject: [...byProject].map(([projectId, v]) => ({ projectId, ...v })),
      }
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/qa$/,
    handler: ({ body, db }) => {
      const me = requireUser(db)
      const req = body as QaCreateRequest
      const now = db.nowIso()
      const q: DemoQa = {
        id: db.nextId(),
        updateId: req.updateId,
        title: req.title,
        description: req.description ?? null,
        category: req.category ?? null,
        status: (lower(req.status) || 'needs_fix') as QaStatus,
        // tester 미지정 시 현재 사용자 자동 지정(백엔드 규칙).
        testerId: req.testerId ?? me.id,
        assignee1Id: req.assignee1Id ?? null,
        assignee2Id: req.assignee2Id ?? null,
        priority: (lower(req.priority) || 'medium') as QaPriority,
        images: req.images ?? [],
        githubIssue: null,
        createdAt: now,
        updatedAt: now,
      }
      // createGithubIssue: 프로젝트에 repo 가 연결돼 있으면 가짜 이슈를 만들어 연결한다.
      // 지정 repo 가 연결 목록에 있으면 그 repo, 아니면 첫 번째 연결 repo (백엔드 규칙과 동일).
      if (req.createGithubIssue) {
        const upd = db.state.updates.find((u) => u.id === req.updateId)
        const proj = upd ? db.state.projects.find((p) => p.id === upd.projectId) : undefined
        const repos = proj?.githubRepos ?? []
        const repo = repos.find((r) => r.repoOwner === req.githubRepoOwner && r.repoName === req.githubRepoName) ?? repos[0]
        if (repo) {
          const issueNumber = db.nextId()
          q.githubIssue = {
            issueNumber,
            issueUrl: `https://github.com/${repo.repoOwner}/${repo.repoName}/issues/${issueNumber}`,
            state: 'open',
            repoOwner: repo.repoOwner,
            repoName: repo.repoName,
          }
        }
      }
      db.state.qa.unshift(q)
      db.save()
      return db.qaDto(q)
    },
  },
  { method: 'GET', pattern: /^\/api\/qa\/(\d+)$/, handler: ({ params, db }) => {
    const q = db.state.qa.find((x) => x.id === Number(params[0]))
    if (!q) throw apiError(404, 'NOT_FOUND', tr('demo.api.qaNotFound', 'QA 항목을 찾을 수 없습니다.'))
    return db.qaDto(q)
  } },
  {
    method: 'PATCH',
    pattern: /^\/api\/qa\/(\d+)$/,
    handler: ({ params, body, db }) => {
      const q = db.state.qa.find((x) => x.id === Number(params[0]))
      if (!q) throw apiError(404, 'NOT_FOUND', tr('demo.api.qaNotFound', 'QA 항목을 찾을 수 없습니다.'))
      const req = body as QaPatchRequest
      if (req.updateId !== undefined) q.updateId = req.updateId
      if (req.title !== undefined) q.title = req.title
      if (req.description !== undefined) q.description = req.description ?? null
      if (req.category !== undefined) q.category = req.category ?? null
      if (req.status !== undefined) q.status = lower(req.status) as QaStatus
      if (req.priority !== undefined) q.priority = lower(req.priority) as QaPriority
      if (req.images !== undefined) q.images = req.images ?? []
      if (req.clearTester) q.testerId = null
      else if (req.testerId !== undefined) q.testerId = req.testerId
      if (req.clearAssignee1) q.assignee1Id = null
      else if (req.assignee1Id !== undefined) q.assignee1Id = req.assignee1Id
      if (req.clearAssignee2) q.assignee2Id = null
      else if (req.assignee2Id !== undefined) q.assignee2Id = req.assignee2Id
      q.updatedAt = db.nowIso()
      db.save()
      return db.qaDto(q)
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/qa\/(\d+)$/,
    handler: ({ params, db }) => {
      const id = Number(params[0])
      db.state.comments = db.state.comments.filter((c) => c.qaItemId !== id)
      db.state.qa = db.state.qa.filter((q) => q.id !== id)
      db.save()
      return null
    },
  },
  { method: 'GET', pattern: /^\/api\/qa\/(\d+)\/history$/, handler: () => [] },

  /* ── Comments ── */
  {
    method: 'GET',
    pattern: /^\/api\/qa\/(\d+)\/comments$/,
    handler: ({ params, db }) =>
      db.state.comments
        .filter((c) => c.qaItemId === Number(params[0]))
        .sort((a, b) => a.createdAt.localeCompare(b.createdAt))
        .map((c) => db.commentDto(c)),
  },
  {
    method: 'POST',
    pattern: /^\/api\/qa\/(\d+)\/comments$/,
    handler: ({ params, body, db }) => {
      const me = requireUser(db)
      const req = body as CommentCreateRequest
      const now = db.nowIso()
      const c: DemoComment = {
        id: db.nextId(),
        qaItemId: Number(params[0]),
        parentId: req.parentId ?? null,
        authorId: me.id,
        content: req.content,
        images: req.images ?? [],
        reactions: {},
        createdAt: now,
        updatedAt: now,
      }
      db.state.comments.push(c)
      db.save()
      return db.commentDto(c)
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/comments\/(\d+)$/,
    handler: ({ params, body, db }) => {
      const c = db.state.comments.find((x) => x.id === Number(params[0]))
      if (!c) throw apiError(404, 'NOT_FOUND', tr('demo.api.commentNotFound', '댓글을 찾을 수 없습니다.'))
      const req = body as CommentUpdateRequest
      if (req.content !== undefined) c.content = req.content
      if (req.images !== undefined) c.images = req.images ?? []
      c.updatedAt = db.nowIso()
      db.save()
      return db.commentDto(c)
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/comments\/(\d+)$/,
    handler: ({ params, db }) => {
      const id = Number(params[0])
      // 대댓글까지 함께 제거.
      db.state.comments = db.state.comments.filter((c) => c.id !== id && c.parentId !== id)
      db.save()
      return null
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/comments\/(\d+)\/reactions$/,
    handler: ({ params, body, db }) => {
      const me = requireUser(db)
      const c = db.state.comments.find((x) => x.id === Number(params[0]))
      if (!c) throw apiError(404, 'NOT_FOUND', tr('demo.api.commentNotFound', '댓글을 찾을 수 없습니다.'))
      const emoji = String(body?.emoji ?? '')
      if (emoji) {
        const arr = c.reactions[emoji] ?? []
        const i = arr.indexOf(me.id)
        if (i >= 0) arr.splice(i, 1)
        else arr.push(me.id)
        if (arr.length) c.reactions[emoji] = arr
        else delete c.reactions[emoji]
      }
      db.save()
      return db.commentDto(c)
    },
  },

  /* ── 테스트 케이스 관리: 스위트 ── */
  {
    method: 'GET',
    pattern: /^\/api\/projects\/(\d+)\/test-suites$/,
    handler: ({ params, db }) => {
      requireUser(db)
      return db.state.testSuites
        .filter((s) => s.projectId === Number(params[0]))
        .sort((a, b) => a.sortOrder - b.sortOrder)
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/projects\/(\d+)\/test-suites$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const projectId = Number(params[0])
      const maxOrder = db.state.testSuites
        .filter((s) => s.projectId === projectId)
        .reduce((mx, s) => Math.max(mx, s.sortOrder), -1)
      const suite: DemoTestSuite = { ...body, id: db.nextId(), projectId, name: String(body?.name ?? ''), sortOrder: maxOrder + 1 }
      db.state.testSuites.push(suite)
      db.save()
      return suite
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/test-suites\/(\d+)$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const suite = db.state.testSuites.find((s) => s.id === Number(params[0]))
      if (!suite) throw TESTING_NOT_FOUND()
      if (typeof body?.name === 'string') suite.name = body.name
      if (typeof body?.sortOrder === 'number') suite.sortOrder = body.sortOrder
      for (const k of ['code', 'category', 'categoryMid', 'screenId', 'requirementId', 'priority', 'precondition', 'expectedResult'] as const) {
        if (typeof body?.[k] === 'string') (suite as unknown as Record<string, unknown>)[k] = body[k] === '' ? null : body[k]
      }
      if (Array.isArray(body?.platforms)) suite.platforms = body.platforms
      db.save()
      return suite
    },
  },
  {
    method: 'PUT',
    pattern: /^\/api\/test-suites\/(\d+)\/case-order$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      // 데모: 고른 순서대로 해당 스위트 케이스를 배열 안 같은 자리들에 다시 놓는다
      const ids: number[] = body?.caseIds ?? []
      const slots = db.state.testCases.flatMap((c, i) => (c.suiteId === Number(params[0]) ? [i] : []))
      const byId = new Map(db.state.testCases.map((c) => [c.id, c]))
      const moved = ids.map((id) => byId.get(id)!).filter(Boolean)
      slots.forEach((slot, i) => { if (moved[i]) db.state.testCases[slot] = moved[i] })
      db.save()
      return moved
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/test-suites\/(\d+)$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const id = Number(params[0])
      // 소속 케이스는 미분류로 이동.
      for (const t of db.state.testCases) {
        if (t.suiteId === id) t.suiteId = null
      }
      db.state.testSuites = db.state.testSuites.filter((s) => s.id !== id)
      db.save()
      return null
    },
  },

  /* ── 테스트 케이스 관리: 케이스 (bulk 가 더 구체적이므로 먼저) ── */
  {
    method: 'POST',
    pattern: /^\/api\/projects\/(\d+)\/test-cases\/bulk$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const projectId = Number(params[0])
      const suiteId: number | null = body?.suiteId ?? null
      const flowId: number | null = body?.flowId ?? null
      const reqs = (Array.isArray(body?.cases) ? body.cases : []) as TestCaseCreateRequest[]
      const now = db.nowIso()
      const created = reqs.map((req) => {
        const t: DemoTestCase = {
          id: db.nextId(),
          projectId,
          suiteId: req.suiteId ?? suiteId,
          title: req.title,
          precondition: req.precondition ?? null,
          steps: req.steps ?? [],
          priority: ((req.priority ?? 'P1') as string).toUpperCase() as TestCasePriority,
          // 플로우에서 뽑아낸 케이스는 FLOW 오리진으로 연결.
          origin: flowId != null ? 'FLOW' : 'MANUAL',
          flowId,
          flowStale: false,
          createdAt: now,
          updatedAt: now,
        }
        db.state.testCases.push(t)
        return t
      })
      db.save()
      return created
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/projects\/(\d+)\/test-cases$/,
    handler: ({ params, db }) => {
      requireUser(db)
      return db.state.testCases.filter((t) => t.projectId === Number(params[0]))
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/projects\/(\d+)\/test-cases$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const req = body as TestCaseCreateRequest
      const now = db.nowIso()
      const t: DemoTestCase = {
        id: db.nextId(),
        projectId: Number(params[0]),
        suiteId: req.suiteId ?? null,
        title: req.title,
        precondition: req.precondition ?? null,
        steps: req.steps ?? [],
        priority: ((req.priority ?? 'P1') as string).toUpperCase() as TestCasePriority,
        origin: 'MANUAL',
        flowId: null,
        flowStale: false,
        createdAt: now,
        updatedAt: now,
      }
      db.state.testCases.push(t)
      db.save()
      return t
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/test-cases\/(\d+)$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const t = db.state.testCases.find((x) => x.id === Number(params[0]))
      if (!t) throw TESTING_NOT_FOUND()
      const req = body as TestCaseUpdateRequest
      const before: CaseContent = { ...t, steps: JSON.parse(JSON.stringify(t.steps)) }
      // suiteId 0 은 미분류(스위트 해제).
      if (req.suiteId !== undefined) t.suiteId = req.suiteId === 0 ? null : req.suiteId
      if (req.title !== undefined) t.title = req.title
      if (req.precondition !== undefined) t.precondition = req.precondition || null
      if (req.steps !== undefined) t.steps = req.steps
      if (req.priority !== undefined) t.priority = String(req.priority).toUpperCase() as TestCasePriority
      for (const k of ['code', 'categoryMid', 'categorySub', 'screenId', 'requirementId', 'testData'] as const) {
        if (req[k] != null) t[k] = blankToNull(req[k])
      }
      // 제목/스텝을 직접 수정하면 플로우 변경분을 반영한 것으로 보고 stale 해제.
      if (req.title !== undefined || req.steps !== undefined) t.flowStale = false
      // 바뀐 항목이 있으면 이력을 남기고, 진행 중인 런의 항목을 새 내용으로 맞춘다.
      // 수행 내용이 바뀌었으면 결과·메모가 있던 항목은 대기로 되돌린다 (QA 링크는 유지, 종료된 런은 그대로).
      const changes = diffCase(before, t)
      const resets: TestCaseResetItem[] = []
      if (changes.length) {
        const openRuns = new Map(db.state.testRuns.filter((r) => !r.closedAt).map((r) => [r.id, r]))
        for (const item of db.state.testRunCases) {
          const run = openRuns.get(item.runId)
          if (item.caseId !== t.id || !run) continue
          // 항목이 담고 있던 수행 내용이 새 내용과 다를 때만 결과를 지운다
          const stale = caseContentChanged(item, t)
          applyCaseSnapshot(item, t)
          if (!stale || (item.mainResult === 'PENDING' && !item.note && !hasSubRecord(item))) continue
          resets.push({
            runId: run.id, runName: run.name, platform: item.platform ?? null,
            branchLabel: db.state.testRunSuites.find((s) => s.id === item.runSuiteId)?.branchLabel ?? null,
            mainResult: item.mainResult, subResult: item.sub.result,
          })
          Object.assign(item, { result: 'PENDING', mainResult: 'PENDING', note: null, executedAt: null, executedBy: null, sub: { result: 'PENDING' } })
        }
        ;(db.state.testCaseHistory ??= []).push({
          id: db.nextId(), caseId: t.id, memberId: db.state.currentUserId, createdAt: db.nowIso(),
          changes: JSON.parse(JSON.stringify(changes)), resets: resets.length ? resets : null,
        })
      }
      t.updatedAt = db.nowIso()
      db.save()
      return { ...t, resetRuns: new Set(resets.map((r) => r.runId)).size, resetItems: resets.length }
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/test-cases\/(\d+)\/history$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const id = Number(params[0])
      if (!db.state.testCases.some((x) => x.id === id)) throw TESTING_NOT_FOUND()
      return (db.state.testCaseHistory ?? []).filter((h) => h.caseId === id).sort((a, b) => b.id - a.id)
        .map(({ caseId: _caseId, ...h }) => h)
    },
  },
  {
    // 케이스가 들어간 런별 결과, 최신 런부터
    method: 'GET',
    pattern: /^\/api\/test-cases\/(\d+)\/runs$/,
    handler: ({ params, db }): TestCaseRunHistory[] => {
      requireUser(db)
      const tc = db.state.testCases.find((x) => x.id === Number(params[0]))
      if (!tc) throw TESTING_NOT_FOUND()
      const items = db.state.testRunCases.filter((rc) => rc.caseId === tc.id)
      return db.state.testRuns
        .filter((r) => items.some((rc) => rc.runId === r.id))
        .sort((a, b) => b.id - a.id)
        .map((r) => {
          const own = items.filter((rc) => rc.runId === r.id).sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id)
          const u = db.state.updates.find((x) => x.id === r.updateId)
          return {
            runId: r.id, runName: r.name, updateId: r.updateId, updateVersion: u?.version ?? null, updateTitle: u?.title ?? null,
            runCreatedAt: r.createdAt, closedAt: r.closedAt ?? null,
            snapshotChanged: own.some((rc) => caseContentChanged(rc, tc)),
            items: own.map((rc) => ({
              runCaseId: rc.id, platform: rc.platform ?? null, result: rc.result, mainResult: rc.mainResult,
              executedBy: rc.executedBy ?? null, executedAt: rc.executedAt ?? null, note: rc.note ?? null, qaItemId: rc.qaItemId ?? null, sub: rc.sub,
            })),
          }
        })
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/test-cases\/(\d+)$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const id = Number(params[0])
      db.state.testCases = db.state.testCases.filter((t) => t.id !== id)
      db.state.testCaseHistory = (db.state.testCaseHistory ?? []).filter((h) => h.caseId !== id)
      // 런 스냅샷은 유지하고 원본 참조만 끊는다.
      for (const rc of db.state.testRunCases) {
        if (rc.caseId === id) rc.caseId = null
      }
      db.save()
      return null
    },
  },

  /* ── 테스트 케이스 관리: 플로우 ── */
  {
    method: 'GET',
    pattern: /^\/api\/projects\/(\d+)\/test-flows$/,
    handler: ({ params, db }) => {
      requireUser(db)
      return db.state.testFlows
        .filter((f) => f.projectId === Number(params[0]))
        .map((f) => db.flowSummaryDto(f))
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/projects\/(\d+)\/test-flows$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const f: DemoTestFlow = {
        id: db.nextId(),
        projectId: Number(params[0]),
        updateId: body?.updateId ?? null,
        name: String(body?.name ?? ''),
        graph: { nodes: [], edges: [] },
        updatedAt: db.nowIso(),
      }
      db.state.testFlows.push(f)
      db.save()
      return f
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/test-flows\/(\d+)$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const f = db.state.testFlows.find((x) => x.id === Number(params[0]))
      if (!f) throw TESTING_NOT_FOUND()
      return f
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/test-flows\/(\d+)$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const f = db.state.testFlows.find((x) => x.id === Number(params[0]))
      if (!f) throw TESTING_NOT_FOUND()
      if (typeof body?.name === 'string') f.name = body.name
      // updateId 0 은 업데이트 연결 해제.
      if (body?.updateId !== undefined) f.updateId = body.updateId === 0 ? null : body.updateId
      if (body?.graph !== undefined) {
        const next = body.graph as FlowGraph
        // 그래프가 실제로 바뀐 경우에만 이 플로우에서 만든 케이스를 stale 처리.
        if (JSON.stringify(f.graph) !== JSON.stringify(next)) {
          for (const t of db.state.testCases) {
            if (t.flowId === f.id) t.flowStale = true
          }
        }
        f.graph = next
      }
      f.updatedAt = db.nowIso()
      db.save()
      return f
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/test-flows\/(\d+)$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const id = Number(params[0])
      db.state.testFlows = db.state.testFlows.filter((f) => f.id !== id)
      // 케이스는 남기고 플로우 연결만 해제.
      for (const t of db.state.testCases) {
        if (t.flowId === id) {
          t.flowId = null
          t.flowStale = false
        }
      }
      db.save()
      return null
    },
  },

  /* ── 테스트 케이스 관리: 런 ── */
  {
    method: 'GET',
    pattern: /^\/api\/updates\/(\d+)\/test-runs$/,
    handler: ({ params, db }) => {
      requireUser(db)
      return db.state.testRuns
        .filter((r) => r.updateId === Number(params[0]))
        .map((r) => db.runDto(r))
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/updates\/(\d+)\/test-runs$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const updateId = Number(params[0])
      const upd = db.state.updates.find((u) => u.id === updateId)
      if (!upd) throw apiError(404, 'NOT_FOUND', tr('demo.api.updateNotFound', '업데이트를 찾을 수 없습니다.'))
      const items: TestRunItemRequest[] = Array.isArray(body?.items) ? body.items : []
      const caseIds = items.map((i) => i.caseId)
      // 같은 시나리오의 담당자·확인자를 이전 런에서 이어받는다
      const sources = body?.ownersFromRunId ? db.runSuites(Number(body.ownersFromRunId)) : []
      const picked: TestRunOwnerRequest[] = body?.owners ?? []
      const flow: TestRunCreateRequest['flow'] = body?.flow
      const suiteOrder: number[] = body?.suiteOrder ?? []
      const rank = (id: number) => (suiteOrder.includes(id) ? suiteOrder.indexOf(id) : suiteOrder.length)
      const plan = new Map(items.map((i) => [i.caseId, i.platforms]))
      const changes: { before: DemoTestRunSuite; after: DemoTestRunSuite }[] = []
      const run: DemoTestRun = {
        id: db.nextId(),
        updateId,
        name: String(body?.name ?? ''),
        closedAt: null,
        createdAt: db.nowIso(),
        flow: flow?.graph ?? null,
      }
      db.state.testRuns.unshift(run)
      // 케이스가 속한 스위트마다 런 시나리오를 만든다. 흐름에서 케이스별로 나뉘면 케이스마다 하나
      const runSuitesOf = new Map<number, number[]>()
      const suites = db.state.testSuites
        .filter((s) => db.state.testCases.some((c) => c.suiteId === s.id && caseIds.includes(c.id)))
        .sort((a, b) => rank(a.id) - rank(b.id) || a.sortOrder - b.sortOrder)
      const placements = flow
        ? flow.scenarios.flatMap((x) => suites.filter((s) => s.id === x.suiteId).map((s) => ({ s, at: { flowNode: x.node, branchKey: x.branchKey, branchLabel: x.branchLabel } })))
        : suites.map((s) => ({ s, at: {} as { branchKey?: string } }))
      placements
        .forEach(({ s, at }, i) => {
          // 같은 케이스가 있으면 그 케이스에서, 없으면 모든 케이스에서 같은 사람일 때만 이어받는다
          const all = sources.filter((x) => x.suiteId === s.id)
          const same = all.filter((x) => (x.branchKey ?? '') === (at.branchKey ?? ''))
          const from = same.length > 0 ? same : all
          const shared = <T>(values: T[]) => (new Set(values).size === 1 ? values[0]! : null)
          const plans = from.map((x) => ownersFromRun([db.runSuiteDto(x)]).get(s.id) ?? {})
          const keys = activePlatforms(db.state.testCases.filter((c) => c.suiteId === s.id && plan.has(c.id)).map((c) => c.id), plan)
          const base = Object.fromEntries(keys.map((k) => [k, shared(plans.map((p) => p[k] ?? 0))])) as Partial<Record<PlatformKey, number | null>>
          const rs: DemoTestRunSuite = {
            id: db.nextId(), runId: run.id, suiteId: s.id, sortOrder: i, code: s.code ?? null, name: s.name, category: s.category ?? null,
            priority: s.priority ?? null, precondition: s.precondition ?? null, expectedResult: s.expectedResult ?? null,
            owners: Object.fromEntries(keys.filter((k) => base[k]).map((k) => [k, base[k]!])),
            ownerSubId: shared(from.map((x) => x.ownerSubId)), reviewerId: shared(from.map((x) => x.reviewerId)), status: 'NOT_STARTED', result: 'PENDING', note: null,
            startedAt: null, completedAt: null, reviewedAt: null, ...at,
          }
          const before = { ...rs, owners: { ...rs.owners } }
          // 케이스를 적은 담당자가 적지 않은 담당자보다 앞선다
          const mine = picked.filter((x) => x.suiteId === s.id)
          for (const o of [...mine.filter((x) => x.branchKey == null), ...mine.filter((x) => x.branchKey != null && x.branchKey === (at.branchKey ?? ''))]) {
            if (o.memberId) rs.owners[platformKey(o.platform)] = o.memberId
            else delete rs.owners[platformKey(o.platform)]
          }
          changes.push({ before, after: rs })
          db.state.testRunSuites.push(rs)
          runSuitesOf.set(s.id, [...(runSuitesOf.get(s.id) ?? []), rs.id])
        })
      // 선택한 케이스를 현재 내용 그대로 스냅샷 (이후 원본 수정과 분리).
      let order = 0
      for (const item of items) {
        const t = db.state.testCases.find((x) => x.id === item.caseId)
        if (!t) continue
        const runSuiteIds: (number | null)[] = (t.suiteId != null && runSuitesOf.get(t.suiteId)) || [null]
        // OS를 고르지 않았으면 공통 1회(null)
        for (const runSuiteId of runSuiteIds) for (const platform of item.platforms.length > 0 ? item.platforms : [null]) {
          const rc: DemoTestRunCase = {
            id: db.nextId(),
            runId: run.id,
            runSuiteId,
            caseId: t.id,
            platform,
            sortOrder: order++,
            title: t.title,
            precondition: t.precondition,
            steps: JSON.parse(JSON.stringify(t.steps)),
            priority: t.priority,
            result: 'PENDING',
            mainResult: 'PENDING',
            note: null,
            qaItemId: null,
            executedAt: null,
            sub: { result: 'PENDING' },
          }
          db.state.testRunCases.push(rc)
        }
      }
      notifyAssigned(db, run.id, changes)
      db.save()
      return db.runDetailDto(run)
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/projects\/(\d+)\/test-runs$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const updIds = db.state.updates.filter((u) => u.projectId === Number(params[0])).map((u) => u.id)
      return db.state.testRuns
        .filter((r) => updIds.includes(r.updateId))
        .map((r) => db.runDto(r))
    },
  },
  {
    method: 'GET',
    pattern: /^\/api\/test-runs\/(\d+)$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const run = db.state.testRuns.find((r) => r.id === Number(params[0]))
      if (!run) throw TESTING_NOT_FOUND()
      return db.runDetailDto(run)
    },
  },
  {
    method: 'POST',
    pattern: /^\/api\/test-runs\/(\d+)\/duplicate$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const src = db.state.testRuns.find((r) => r.id === Number(params[0]))
      if (!src) throw TESTING_NOT_FOUND()
      const run = copyRun(db, src, {
        updateId: src.updateId,
        name: (String(body?.name ?? '').trim() || `${src.name} (복제)`).slice(0, 150),
        keepResults: body?.keepResults !== false,
      })
      run.closedAt = null
      db.save()
      return db.runDetailDto(run)
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/test-runs\/(\d+)$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const run = db.state.testRuns.find((r) => r.id === Number(params[0]))
      if (!run) throw TESTING_NOT_FOUND()
      // { closed } 로 마감/재개 토글.
      if (body?.closed !== undefined) run.closedAt = body.closed ? db.nowIso() : null
      db.save()
      return db.runDto(run)
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/test-runs\/(\d+)$/,
    handler: ({ params, db }) => {
      requireUser(db)
      const id = Number(params[0])
      db.state.testRunCases = db.state.testRunCases.filter((c) => c.runId !== id)
      db.state.testRunSuites = db.state.testRunSuites.filter((s) => s.runId !== id)
      db.state.testRuns = db.state.testRuns.filter((r) => r.id !== id)
      db.save()
      return null
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/test-run-cases\/(\d+)$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const rc = db.state.testRunCases.find((x) => x.id === Number(params[0]))
      if (!rc) throw TESTING_NOT_FOUND()
      requireOpenRun(db, rc.runId)
      // 역할을 안 보내면 그 OS의 정이 아닌 부담당자만 부의 칸에 남긴다
      const suite = db.state.testRunSuites.find((s) => s.id === rc.runSuiteId)
      const me = db.state.currentUserId
      if (body?.role === 'SUB' && suite?.ownerSubId == null && !hasSubRecord(rc)) {
        throw apiError(400, 'BAD_REQUEST', tr('demo.api.noSubOwner', '담당자(부)가 없는 시나리오입니다.'))
      }
      const slot: TestResultSlot = body?.role
        ?? (suite?.ownerSubId != null && suite.ownerSubId === me && suite.owners[platformKey(rc.platform)] !== me ? 'SUB' : 'MAIN')
      if (body?.result !== undefined) {
        const result = body.result as TestRunCaseResult
        // PENDING 으로 되돌리면 실행 이력도 초기화.
        const done = result === 'PENDING' ? { executedAt: null, executedBy: null } : { executedAt: db.nowIso(), executedBy: me }
        if (slot === 'SUB') Object.assign(rc.sub, { result }, done)
        else Object.assign(rc, { mainResult: result }, done)
        rc.result = combineSlots(rc.mainResult, rc.sub.result)
      }
      if (body?.note !== undefined) (slot === 'SUB' ? rc.sub : rc).note = String(body.note).trim() === '' ? null : body.note
      if (body?.qaItemId !== undefined) rc.qaItemId = body.qaItemId === 0 ? null : body.qaItemId
      db.save()
      return rc
    },
  },

  {
    method: 'PUT',
    pattern: /^\/api\/test-run-suites\/(\d+)$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const suite = db.state.testRunSuites.find((s) => s.id === Number(params[0]))
      if (!suite) throw TESTING_NOT_FOUND()
      requireOpenRun(db, suite.runId)
      const before = { ...suite }
      if (body?.owners) {
        suite.owners = {}
        setOwners(db, suite, body.owners)
      }
      for (const k of ['ownerSubId', 'reviewerId', 'status', 'result', 'note', 'startedAt', 'completedAt', 'reviewedAt'] as const) {
        Object.assign(suite, { [k]: body?.[k] ?? null })
      }
      notifyAssigned(db, suite.runId, [{ before, after: suite }])
      db.save()
      return db.runSuiteDto(suite)
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/test-runs\/(\d+)\/assignees$/,
    handler: ({ params, body, db }) => {
      requireUser(db)
      const runId = Number(params[0])
      requireOpenRun(db, runId)
      const suites = db.state.testRunSuites.filter((s) => s.runId === runId && (body?.runSuiteIds ?? []).includes(s.id))
      const changes = suites.map((suite) => {
        const before = { ...suite }
        if (body?.ownerMainId != null) {
          setOwners(db, suite, db.suitePlatforms(suite.id).map((k) => ({ platform: platformOf(k), memberId: body.ownerMainId })))
        }
        if (body?.owners) setOwners(db, suite, body.owners)
        for (const k of ['ownerSubId', 'reviewerId'] as const) {
          if (body?.[k] != null) suite[k] = body[k] === 0 ? null : body[k]
        }
        return { before, after: suite }
      })
      notifyAssigned(db, runId, changes)
      db.save()
      return suites.map((s) => db.runSuiteDto(s))
    },
  },
  { method: 'GET', pattern: /^\/api\/me\/test-todos$/, handler: ({ db }) => demoTestTodos(db, requireUser(db).id) },

  /* ── GitHub (데모: 항상 "설정된 상태"로 시드, 설정 변경은 불가) ── */
  {
    method: 'GET',
    pattern: /^\/api\/github\/app$/,
    handler: () => ({
      configured: true,
      appSlug: 'qa-manager-demo',
      appName: 'QA Manager Demo',
      installUrl: 'https://github.com/apps/qa-manager-demo/installations/new',
    }),
  },
  { method: 'POST', pattern: /^\/api\/github\/app\/manifest$/, handler: () => { throw FORBIDDEN() } },
  { method: 'POST', pattern: /^\/api\/github\/app\/conversion$/, handler: () => { throw FORBIDDEN() } },
  { method: 'DELETE', pattern: /^\/api\/github\/app$/, handler: () => { throw FORBIDDEN() } },
  { method: 'GET', pattern: /^\/api\/github\/repos$/, handler: ({ db }) => db.state.githubRepos ?? [] },
  {
    method: 'GET',
    pattern: /^\/api\/github\/qa\/(\d+)\/commits$/,
    handler: ({ params, db }) => {
      const q = db.state.qa.find((x) => x.id === Number(params[0]))
      if (!q) throw apiError(404, 'NOT_FOUND', tr('demo.api.qaNotFound', 'QA 항목을 찾을 수 없습니다.'))
      // 이슈 미연결 QA 는 빈 배열 (백엔드 규칙과 동일).
      if (!q.githubIssue) return []
      return db.state.githubCommits?.[String(q.id)] ?? []
    },
  },

  /* ── MCP (데모: 예시 주소 + 예시 연결 2건, 해제는 localStorage 에만 반영) ── */
  { method: 'GET', pattern: /^\/api\/mcp\/info$/, handler: () => ({ enabled: true, serverUrl: 'https://qa.example.com/api/mcp' }) },
  {
    method: 'GET',
    pattern: /^\/api\/mcp\/connections$/,
    handler: ({ db }) => {
      if (!db.state.mcpConnections) {
        const day = 86400000
        const iso = (ms: number) => new Date(ms).toISOString().slice(0, 19)
        const now = Date.now()
        db.state.mcpConnections = [
          { id: 1, clientName: 'Claude', scopes: ['qa:read', 'qa:write'], createdAt: iso(now - 2 * day), lastUsedAt: iso(now - 60000), expiresAt: iso(now + 88 * day) },
          { id: 2, clientName: 'Claude Code', scopes: ['qa:read', 'qa:write'], createdAt: iso(now - 6 * day), lastUsedAt: iso(now - 3 * day), expiresAt: iso(now + 84 * day) },
        ]
        db.save()
      }
      return db.state.mcpConnections
    },
  },
  {
    method: 'DELETE',
    pattern: /^\/api\/mcp\/connections\/(\d+)$/,
    handler: ({ params, db }) => {
      db.state.mcpConnections = (db.state.mcpConnections ?? []).filter((c) => c.id !== Number(params[0]))
      db.save()
      return null
    },
  },

  /* ── Notifications (수신자 = 로그인 사용자 기준) ── */
  {
    method: 'GET',
    pattern: /^\/api\/notifications$/,
    handler: ({ db }) => {
      const me = requireUser(db)
      return (db.state.notifications ?? [])
        .filter((n) => n.recipientId === me.id)
        .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
        .map((n) => db.notificationDto(n))
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/notifications\/(\d+)\/read$/,
    handler: ({ params, db }) => {
      const me = requireUser(db)
      const n = (db.state.notifications ?? []).find(
        (x) => x.id === Number(params[0]) && x.recipientId === me.id,
      )
      if (!n) throw apiError(404, 'NOT_FOUND', tr('demo.api.notificationNotFound', '알림을 찾을 수 없습니다.'))
      n.read = true
      db.save()
      return db.notificationDto(n)
    },
  },
  {
    method: 'PATCH',
    pattern: /^\/api\/notifications\/read-all$/,
    handler: ({ db }) => {
      const me = requireUser(db)
      for (const n of db.state.notifications ?? []) {
        if (n.recipientId === me.id) n.read = true
      }
      db.save()
      return { unread: 0 }
    },
  },

  /* ── 빌드 · 패치노트 (데모: 빌드 기록 없음, 패치노트는 읽기 전용 빈 목록) ── */
  { method: 'GET', pattern: /^\/api\/build$/, handler: () => undefined },
  { method: 'GET', pattern: /^\/api\/patch-notes$/, handler: () => [] },
  { method: 'POST', pattern: /^\/api\/patch-notes$/, handler: () => { throw FORBIDDEN() } },
  { method: 'PUT', pattern: /^\/api\/patch-notes\/(\d+)$/, handler: () => { throw FORBIDDEN() } },
  { method: 'DELETE', pattern: /^\/api\/patch-notes\/(\d+)$/, handler: () => { throw FORBIDDEN() } },

  /* ── Files (데모: 업로드는 useUpload 에서 data URL 로 우회) ── */
  { method: 'POST', pattern: /^\/api\/files\/presigned$/, handler: () => { throw FORBIDDEN() } },
]

/**
 * 데모용 $api 대체 함수. plugins/api.ts 에서 데모 모드일 때 $fetch 대신 주입한다.
 * composable 들이 호출하는 `api(url, { method, body, query })` 시그니처를 따른다.
 */
export function createDemoApi() {
  const impl = (request: unknown, opts: Record<string, any> = {}) => {
    const db = getDemoDb()
    const rawUrl = typeof request === 'string' ? request : String((request as any)?.url ?? request)
    const path = (rawUrl.split('?')[0] ?? '').replace(/\/+$/, '') || '/'
    const method = String(opts.method ?? 'GET').toUpperCase()
    const query = (opts.query ?? opts.params ?? {}) as Record<string, unknown>
    const body = opts.body

    for (const r of ROUTES) {
      if (r.method !== method) continue
      const m = r.pattern.exec(path)
      if (!m) continue
      // 비동기 시그니처 유지(호출부가 await 한다).
      return Promise.resolve(r.handler({ params: m.slice(1), query, body, db }))
    }
    return Promise.reject(apiError(404, 'NOT_FOUND', tr('demo.api.notImplemented', `데모 mock 미구현 경로: ${method} ${path}`, { method, path })))
  }
  return impl
}
