import type { TestCase, TestPlatform, TestRunCase, TestRunCaseResult, TestRunItemRequest, TestRunStats, TestSuite } from '~/types/api'

/**
 * 새 테스트 런 구성 — 어떤 케이스를 어떤 OS로 돌릴지.
 * 화면(NewTestRunModal)과 분리한 순수 함수. 모두 새 값을 돌려주고 받은 값은 바꾸지 않는다.
 */

export const RUN_PLATFORMS: TestPlatform[] = ['PC', 'ANDROID', 'IOS']
/** 서버와 같은 런 이름 최대 길이 */
export const RUN_NAME_MAX = 150

/** 케이스 id → 실행할 OS. 빈 배열은 OS 구분 없는 공통 1회. 선택하지 않은 케이스의 값도 들고 있는다. */
export type PlatformPlan = Map<number, TestPlatform[]>
export type PlatformState = 'on' | 'off' | 'mixed'

/** 이전 런에서 불러올 범위: 전체 / 실패·차단만 / 통과하지 못한 항목 전부 */
export const SOURCE_SCOPES = ['all', 'failed', 'notPassed'] as const
export type SourceScope = (typeof SOURCE_SCOPES)[number]

const sortPlatforms = (ps: Iterable<TestPlatform>) => {
  const set = new Set(ps)
  return RUN_PLATFORMS.filter((p) => set.has(p))
}

/** 시나리오에 저장된 기본 OS. 기본 OS가 없거나 미분류면 공통 1회. */
export function defaultPlan(cases: TestCase[], suites: TestSuite[]): PlatformPlan {
  const bySuite = new Map(suites.map((s) => [s.id, sortPlatforms(s.platforms ?? [])]))
  return new Map(cases.map((c) => [c.id, (c.suiteId != null && bySuite.get(c.suiteId)) || []]))
}

/** 선택한 케이스들의 OS 상태 — 일부만 켜져 있으면 mixed */
export function platformState(caseIds: number[], plan: PlatformPlan, p: TestPlatform): PlatformState {
  const on = caseIds.filter((id) => plan.get(id)?.includes(p)).length
  return on === 0 ? 'off' : on === caseIds.length ? 'on' : 'mixed'
}

/**
 * OS 하나를 켜거나 끈다. 방향은 선택한 케이스의 상태로 정하고(일부만 켜져 있으면 모두 켬),
 * 적용은 allIds 전부에 한다 — 나중에 체크하는 케이스도 같은 OS를 따르도록.
 */
export function togglePlatform(plan: PlatformPlan, selectedIds: number[], allIds: number[], p: TestPlatform): PlatformPlan {
  const turnOn = platformState(selectedIds, plan, p) !== 'on'
  const next = new Map(plan)
  for (const id of allIds) {
    const cur = next.get(id) ?? []
    next.set(id, turnOn ? sortPlatforms([...cur, p]) : cur.filter((x) => x !== p))
  }
  return next
}

/** 시나리오 줄에 켜져 있는 OS(일부만 켜진 것 포함)와 다른 케이스 — 케이스 줄에 OS를 따로 보인다 */
export function differsFromGroup(caseId: number, groupSelectedIds: number[], plan: PlatformPlan): boolean {
  const union = sortPlatforms(groupSelectedIds.flatMap((id) => plan.get(id) ?? []))
  return (plan.get(caseId) ?? []).length !== union.length
}

/** 생성될 실행 항목 수 — 케이스마다 OS 수(없으면 1) */
export function itemCount(caseIds: number[], plan: PlatformPlan): number {
  return caseIds.reduce((n, id) => n + Math.max(plan.get(id)?.length ?? 0, 1), 0)
}

export function toItems(caseIds: number[], plan: PlatformPlan): TestRunItemRequest[] {
  return caseIds.map((caseId) => ({ caseId, platforms: plan.get(caseId) ?? [] }))
}

/* ─── 이전 런에서 불러오기 ─── */

const IN_SCOPE: Record<SourceScope, (r: TestRunCaseResult) => boolean> = {
  all: (r) => r !== 'NA',
  failed: (r) => r === 'FAIL' || r === 'BLOCKED',
  notPassed: (r) => r !== 'PASS' && r !== 'NA',
}

/** 실패·차단이 있으면 그것부터, 없으면 전체 */
export function initialScope(stats: TestRunStats): SourceScope {
  return stats.fail + stats.blocked > 0 ? 'failed' : 'all'
}

export interface SourceSelection {
  selected: Set<number>
  plan: PlatformPlan
  /** 이전 런 이후 지워져 뺀 케이스 수 */
  deletedCases: number
  /** NA 라서 뺀 실행 항목 수 (범위가 전체일 때만) */
  excludedNa: number
}

/**
 * 이전 런의 케이스 × OS 를 지금 케이스 목록에 맞춰 고른다.
 * 지워진 케이스는 빼고 세며, 고르지 않은 케이스의 OS는 시나리오 기본값으로 둔다.
 */
export function fromRun(runCases: TestRunCase[], cases: TestCase[], suites: TestSuite[], scope: SourceScope): SourceSelection {
  const current = new Set(cases.map((c) => c.id))
  const picked = new Map<number, TestPlatform[]>()
  const deleted = new Set<string>()
  for (const rc of runCases) {
    if (!IN_SCOPE[scope](rc.result)) continue
    if (rc.caseId == null || !current.has(rc.caseId)) {
      // 원본이 지워지면 caseId 가 비므로 시나리오·TC ID·제목이 같은 OS별 항목을 케이스 하나로 센다
      deleted.add(JSON.stringify([rc.runSuiteId, rc.code, rc.title]))
      continue
    }
    picked.set(rc.caseId, [...(picked.get(rc.caseId) ?? []), ...(rc.platform ? [rc.platform] : [])])
  }
  const plan = defaultPlan(cases, suites)
  for (const [id, ps] of picked) plan.set(id, sortPlatforms(ps))
  return {
    selected: new Set(picked.keys()),
    plan,
    deletedCases: deleted.size,
    excludedNa: scope === 'all' ? runCases.filter((rc) => rc.result === 'NA').length : 0,
  }
}

/** 최대 길이에 맞춰 자른 이름. suffix 는 잘리지 않는다. */
export function fitRunName(name: string, suffix = ''): string {
  return name.slice(0, RUN_NAME_MAX - suffix.length).trimEnd() + suffix
}
