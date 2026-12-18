import type { TestCase, TestPlatform, TestRunCase, TestRunCaseResult, TestRunItemRequest, TestRunStats, TestRunSuite, TestSuite } from '~/types/api'
import { PLATFORM_KEYS, suiteOwner } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'

/**
 * 새 테스트 런 구성 — 어떤 케이스를 어떤 OS로 돌릴지.
 * 화면(pages/run/new.vue)과 분리한 순수 함수. 모두 새 값을 돌려주고 받은 값은 바꾸지 않는다.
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

/* ─── OS별 담당자(정) ─── */

/** 시나리오 id → OS → 담당자. 0·없음은 미지정. OS를 꺼도 값을 들고 있어 다시 켜면 돌아온다. */
export type OwnerPlan = Map<number, Partial<Record<PlatformKey, number>>>

/** 고른 케이스들이 실제로 실행될 OS. OS를 고르지 않은 케이스가 있으면 공통도 들어간다 */
export function activePlatforms(caseIds: number[], plan: PlatformPlan): PlatformKey[] {
  const set = new Set<PlatformKey>()
  for (const id of caseIds) {
    const ps = plan.get(id) ?? []
    if (ps.length === 0) set.add('COMMON')
    for (const p of ps) set.add(p)
  }
  return PLATFORM_KEYS.filter((k) => set.has(k))
}

export function setOwner(owners: OwnerPlan, suiteIds: number[], key: PlatformKey, memberId: number): OwnerPlan {
  const next = new Map(owners)
  for (const id of suiteIds) next.set(id, { ...next.get(id), [key]: memberId })
  return next
}

/** 케이스별로 나뉜 항목의 담당자. 키는 `시나리오 id/branchKey`. 값이 없으면 시나리오 담당자를 따른다 */
export type BranchOwnerPlan = Map<string, Partial<Record<PlatformKey, number>>>

const branchOwnerKey = (suiteId: number, branchKey: string) => `${suiteId}/${branchKey}`

export function branchOwner(owners: OwnerPlan, branchOwners: BranchOwnerPlan, suiteId: number, branchKey: string, key: PlatformKey): number {
  return branchOwners.get(branchOwnerKey(suiteId, branchKey))?.[key] ?? owners.get(suiteId)?.[key] ?? 0
}
export function setBranchOwner(plan: BranchOwnerPlan, suiteId: number, branchKey: string, key: PlatformKey, memberId: number): BranchOwnerPlan {
  const at = branchOwnerKey(suiteId, branchKey)
  return new Map(plan).set(at, { ...plan.get(at), [key]: memberId })
}
/** 시나리오 담당자를 바꾸면 그 OS의 케이스별 지정은 지운다 */
export function clearBranchOwners(plan: BranchOwnerPlan, suiteIds: number[], key: PlatformKey): BranchOwnerPlan {
  return new Map([...plan].map(([at, owners]) => (
    suiteIds.some((id) => at.startsWith(`${id}/`)) ? [at, { ...owners, [key]: undefined }] : [at, owners])))
}

/** 런 시나리오의 담당자. 그 런에 없던 OS는 담당자가 모든 OS에서 같은 사람일 때만 그 사람으로 채운다 (서버와 같은 규칙) */
function ownersOf(s: TestRunSuite): Partial<Record<PlatformKey, number>> {
  const keys = new Set(s.owners.map((o) => o.platform ?? 'COMMON'))
  const ids = new Set(s.owners.map((o) => o.memberId ?? 0))
  const shared = ids.size === 1 ? [...ids][0]! : 0
  return Object.fromEntries(PLATFORM_KEYS.map((k) => [k, keys.has(k) ? suiteOwner(s, k) ?? 0 : shared]))
}
/** 이전 런의 시나리오 담당자. 케이스마다 담당자가 다른 OS는 미지정으로 둔다 — 새로 생긴 케이스를 한 사람에게 맡기지 않는다 */
export function ownersFromRun(runSuites: TestRunSuite[]): OwnerPlan {
  const owners: OwnerPlan = new Map()
  for (const s of runSuites) {
    if (s.suiteId == null || s.owners.length === 0) continue
    const mine = ownersOf(s)
    const others = owners.get(s.suiteId) ?? mine
    owners.set(s.suiteId, Object.fromEntries(PLATFORM_KEYS.map((k) => [k, others[k] === mine[k] ? mine[k] : 0])))
  }
  return owners
}
/** 이전 런에서 케이스마다 담당자가 다른 시나리오만 케이스별로 이어받는다 */
export function branchOwnersFromRun(runSuites: TestRunSuite[]): BranchOwnerPlan {
  const plan: BranchOwnerPlan = new Map()
  for (const suiteId of new Set(runSuites.map((s) => s.suiteId))) {
    const split = runSuites.filter((s) => s.suiteId === suiteId && s.branchKey)
    if (suiteId == null || new Set(split.map((s) => JSON.stringify(ownersOf(s)))).size < 2) continue
    for (const s of split) plan.set(branchOwnerKey(suiteId, s.branchKey!), ownersOf(s))
  }
  return plan
}

/* ─── 시나리오 순서 (흐름) ─── */

/** 이전 런의 순서를 앞에 두고, 그 런에 없던 시나리오는 프로젝트 순서로 뒤에 붙인다 */
export function suiteOrder(suites: TestSuite[], runSuites: TestRunSuite[] = []): number[] {
  const base = [...suites].sort((a, b) => a.sortOrder - b.sortOrder).map((s) => s.id)
  const prev = [...runSuites].sort((a, b) => a.sortOrder - b.sortOrder).map((s) => s.suiteId)
    .filter((id): id is number => id != null && base.includes(id))
  return [...new Set([...prev, ...base])]
}

/** 보이는 시나리오끼리만 순서를 바꾼다 — 케이스를 빼서 가려진 시나리오는 있던 자리를 지킨다 */
export function reorderVisible(order: number[], visible: number[]): number[] {
  const set = new Set(visible)
  let i = 0
  return order.map((id) => (set.has(id) ? visible[i++]! : id))
}

/* ─── 이전 런에서 불러오기 ─── */

const IN_SCOPE: Record<SourceScope, (r: TestRunCaseResult) => boolean> = {
  all: (r) => r !== 'NA',
  failed: (r) => r === 'FAIL' || r === 'BLOCKED',
  notPassed: (r) => r !== 'PASS' && r !== 'NA',
}

/** 이번 범위에 드는 항목이 하나라도 있는 런 시나리오 id */
export function runSuiteIdsInScope(runCases: TestRunCase[], scope: SourceScope): Set<number> {
  return new Set(runCases.flatMap((rc) => (rc.runSuiteId != null && IN_SCOPE[scope](rc.result) ? [rc.runSuiteId] : [])))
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
export function fromRun(runCases: TestRunCase[], cases: TestCase[], suites: TestSuite[], scope: SourceScope, runSuites: TestRunSuite[] = []): SourceSelection {
  // 케이스별로 나뉜 런 시나리오는 흐름의 카드가 같다
  const nodeOf = new Map(runSuites.map((s) => [s.id, s.flowNode ?? s.id]))
  const current = new Set(cases.map((c) => c.id))
  const picked = new Map<number, TestPlatform[]>()
  const deleted = new Set<string>()
  for (const rc of runCases) {
    if (!IN_SCOPE[scope](rc.result)) continue
    if (rc.caseId == null || !current.has(rc.caseId)) {
      // 원본이 지워지면 caseId 가 비므로 시나리오·TC ID·제목이 같은 OS별 항목을 케이스 하나로 센다
      deleted.add(JSON.stringify([nodeOf.get(rc.runSuiteId ?? 0) ?? rc.runSuiteId, rc.code, rc.title]))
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

/** 이번에 고른 TC 가 하나도 남지 않게 된 시나리오와, 그 직전에 골라 둔 TC */
export function clearedCases(suites: Map<number, number[]>, before: Set<number>, next: Set<number>): Map<number, number[]> {
  return new Map([...suites].flatMap(([suiteId, ids]): [number, number[]][] => {
    const had = ids.filter((id) => before.has(id))
    return had.length > 0 && !ids.some((id) => next.has(id)) ? [[suiteId, had]] : []
  }))
}
