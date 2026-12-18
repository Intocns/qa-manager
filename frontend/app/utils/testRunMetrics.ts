import type {
  Member, TestPlatform, TestPlatformStats, TestResultSlot, TestRunCase, TestRunCaseResult, TestRunStats, TestRunSuite, TestRunSuiteResult,
} from '~/types/api'
import { caseRowKey } from '~/utils/caseRows'

export const PLATFORM_LABELS: Record<TestPlatform, string> = { PC: 'PC', ANDROID: 'Android', IOS: 'iOS' }

/** 실행 항목을 나누는 기준 — COMMON 은 플랫폼이 없는 공통 항목 */
export type PlatformKey = TestPlatform | 'COMMON'
/** 화면에 보이는 순서 (서버 RunPlatforms 와 같다) */
export const PLATFORM_KEYS: PlatformKey[] = ['PC', 'ANDROID', 'IOS', 'COMMON']

/** 서버는 값이 없는 필드를 빼고 보내므로 undefined 도 공통이다 */
export const platformKey = (p: TestPlatform | null | undefined): PlatformKey => p ?? 'COMMON'
export const platformOf = (k: PlatformKey): TestPlatform | null => (k === 'COMMON' ? null : k)

/** 실행 항목에 있는 OS — 표시 순서대로 */
export function platformKeysOf(cases: TestRunCase[]): PlatformKey[] {
  const set = new Set(cases.map((c) => platformKey(c.platform)))
  return PLATFORM_KEYS.filter((k) => set.has(k))
}

/** 시나리오에서 그 OS를 맡은 담당자(정). 없으면 null */
export function suiteOwner(suite: TestRunSuite, key: PlatformKey): number | null {
  return suite.owners.find((o) => platformKey(o.platform) === key)?.memberId ?? null
}

/* ─── 정·부 칸 ─── */

/** 정·부가 모두 기록했을 때 앞선 결과 (서버 TestRunCase.combine 과 같은 규칙) */
const SLOT_ORDER: TestRunCaseResult[] = ['FAIL', 'BLOCKED', 'PASS', 'NT', 'SKIP', 'NA']

/** 부가 미수행이면 정의 결과, 정이 미수행이면 부가 Fail 일 때만 Fail 이고 나머지는 미수행 */
export function combineSlots(main: TestRunCaseResult, sub: TestRunCaseResult): TestRunCaseResult {
  if (sub === 'PENDING') return main
  if (main === 'PENDING') return sub === 'FAIL' ? 'FAIL' : 'PENDING'
  return SLOT_ORDER.find((r) => r === main || r === sub) ?? main
}

export const slotResult = (c: Pick<TestRunCase, 'mainResult' | 'sub'>, slot: TestResultSlot) => (slot === 'SUB' ? c.sub.result : c.mainResult)
/** 담당자(부) 칸에 남은 기록이 있는지 — 부담당자를 해제해도 남는다 */
export const hasSubRecord = (c: Pick<TestRunCase, 'sub'>) => c.sub.result !== 'PENDING' || !!c.sub.note
/** 담당자(부)가 따로 확인할 항목인지. 정과 부가 같은 사람인 OS는 정의 칸 하나만 쓴다 */
export function needsSub(suite: TestRunSuite | null | undefined, c: TestRunCase): boolean {
  return suite?.ownerSubId != null && suiteOwner(suite, platformKey(c.platform)) !== suite.ownerSubId
}
/** 정·부가 모두 기록했는데 결과가 다른지 */
export const slotsDiffer = (c: Pick<TestRunCase, 'mainResult' | 'sub'>) =>
  c.mainResult !== 'PENDING' && c.sub.result !== 'PENDING' && c.mainResult !== c.sub.result

/**
 * 플랫폼별 결과를 TC 하나의 결과로 합치는 우선순위 (통합테스트 양식).
 * 한쪽이라도 Fail 이면 Fail, 모두 NA 면 NA. 한 OS에서만 수행하는 TC는 그 OS 항목만 만든다(예전 런에는 나머지가 NA 로 적혀 있다).
 */
const COMBINE_ORDER: TestRunCaseResult[] = ['FAIL', 'BLOCKED', 'PENDING', 'NT', 'SKIP', 'PASS', 'NA']

export function combineResults(results: TestRunCaseResult[]): TestRunCaseResult {
  return COMBINE_ORDER.find((r) => results.includes(r)) ?? 'PENDING'
}

/** 케이스 하나 — 같은 케이스의 OS별 실행 항목을 묶은 것 */
export interface CaseRow {
  /** 목록 키이자 대표 항목 (표시 순서상 첫 OS) */
  first: TestRunCase
  /** PC · Android · iOS · 공통 순 */
  items: TestRunCase[]
}

/**
 * 실행 항목(케이스 × OS)을 런 시나리오 안의 케이스 단위로 묶는다. 순서는 처음 나온 순서.
 * 원본이 지워져 caseId 가 빈 항목은 시나리오·TC ID·제목이 같고 OS가 겹치지 않을 때만 같은 케이스로 본다.
 */
export function groupCaseRows(cases: TestRunCase[]): CaseRow[] {
  const rows = new Map<string, TestRunCase[]>()
  for (const c of cases) {
    const key = caseRowKey(c)
    if (key != null) {
      rows.set(key, [...(rows.get(key) ?? []), c])
      continue
    }
    const base = JSON.stringify([c.runSuiteId ?? null, c.code ?? null, c.title])
    let n = 0
    while (rows.get(`${base}#${n}`)?.some((x) => platformKey(x.platform) === platformKey(c.platform))) n++
    rows.set(`${base}#${n}`, [...(rows.get(`${base}#${n}`) ?? []), c])
  }
  const rank = (c: TestRunCase) => PLATFORM_KEYS.indexOf(platformKey(c.platform))
  return [...rows.values()].map((list) => {
    const items = [...list].sort((a, b) => rank(a) - rank(b))
    return { first: items[0]!, items }
  })
}

/** 케이스 단위로 OS 결과를 합친 값 */
export function combinedByCase(cases: TestRunCase[]): TestRunCaseResult[] {
  return groupCaseRows(cases).map((r) => combineResults(r.items.map((c) => c.result)))
}

/** 케이스 결과에서 나온 시나리오 결과 제안. 모두 끝나기 전이고 Fail·Block 이 없으면 미수행 */
export function suggestSuiteResult(cases: TestRunCase[]): TestRunSuiteResult {
  const results = combinedByCase(cases)
  if (results.length === 0) return 'PENDING'
  return (['FAIL', 'BLOCKED', 'PENDING', 'PASS'] as const).find((r) => results.includes(r)) ?? 'NT'
}

/** 실행 항목 수 집계 — 서버가 주는 런 통계와 같은 기준 */
export function itemStats(cases: TestRunCase[]): TestRunStats {
  return resultStats(cases.map((c) => c.result))
}
export function resultStats(results: TestRunCaseResult[]): TestRunStats {
  const n = (r: TestRunCaseResult) => results.filter((x) => x === r).length
  return {
    total: results.length, pass: n('PASS'), fail: n('FAIL'), blocked: n('BLOCKED'),
    skip: n('SKIP'), nt: n('NT'), na: n('NA'), pending: n('PENDING'),
  }
}

/** OS별 실행 항목 집계. OS 구분이 없으면 빈 배열 (서버 platformStats 와 같은 기준) */
export function platformStats(cases: TestRunCase[]): TestPlatformStats[] {
  const keys = platformKeysOf(cases)
  if (keys.every((k) => k === 'COMMON')) return []
  return keys.map((k) => ({ platform: platformOf(k), stats: itemStats(cases.filter((c) => platformKey(c.platform) === k)) }))
}

/** 담당자 한 명이 한 역할로 맡은 OS 하나의 결과. memberId null 은 담당자(정)가 없는 칸 */
export interface OwnerStats {
  memberId: number | null
  slot: TestResultSlot
  platform: PlatformKey
  stats: TestRunStats
}

/** 사람 × 역할 × OS 집계. 대신 기록한 결과도 그 칸의 담당자에게 센다. 순서: 멤버 목록 → 정·부 → OS, 미지정은 맨 뒤 */
export function ownerStats(cases: TestRunCase[], suites: TestRunSuite[], members: Member[]): OwnerStats[] {
  const suiteById = new Map(suites.map((s) => [s.id, s]))
  const groups = new Map<string, Omit<OwnerStats, 'stats'> & { results: TestRunCaseResult[] }>()
  const add = (memberId: number | null, slot: TestResultSlot, c: TestRunCase) => {
    const platform = platformKey(c.platform)
    const key = `${memberId}/${slot}/${platform}`
    const group = groups.get(key) ?? { memberId, slot, platform, results: [] }
    group.results.push(slotResult(c, slot))
    groups.set(key, group)
  }
  for (const c of cases) {
    const suite = c.runSuiteId != null ? suiteById.get(c.runSuiteId) : undefined
    add(suite ? suiteOwner(suite, platformKey(c.platform)) : null, 'MAIN', c)
    if (suite && needsSub(suite, c)) add(suite.ownerSubId, 'SUB', c)
  }
  const order = new Map(members.map((m, i) => [m.id, i]))
  const memberRank = (id: number | null) => (id == null ? Number.MAX_SAFE_INTEGER : order.get(id) ?? members.length)
  return [...groups.values()]
    .sort((a, b) => memberRank(a.memberId) - memberRank(b.memberId) || (a.memberId ?? 0) - (b.memberId ?? 0)
      || a.slot.localeCompare(b.slot) || PLATFORM_KEYS.indexOf(a.platform) - PLATFORM_KEYS.indexOf(b.platform))
    .map(({ results, ...rest }) => ({ ...rest, stats: resultStats(results) }))
}

export interface RunMetrics {
  total: number
  pass: number
  fail: number
  blocked: number
  /** Skip · NT · NA */
  other: number
  pending: number
  /** 수행률 (Pass + Fail) ÷ 전체 */
  tcRate: number
  /** (Pass + Fail + NT + NA + Block) ÷ 전체 */
  coverage: number
  /** Fail ÷ 전체 */
  defectRate: number
  /** Fail ÷ (Pass + Fail) */
  issueRate: number
}

/** TC 단위 지표 (0~100 정수 %). 결함 수정률은 결함(QA 항목) 쪽 작업 후에 추가한다. */
export function runMetrics(cases: TestRunCase[]): RunMetrics {
  const results = combinedByCase(cases)
  const n = (r: TestRunCaseResult) => results.filter((x) => x === r).length
  const total = results.length
  const pass = n('PASS'), fail = n('FAIL'), blocked = n('BLOCKED'), nt = n('NT'), na = n('NA'), skip = n('SKIP')
  const pct = (a: number, b: number) => (b > 0 ? Math.round((a / b) * 100) : 0)
  return {
    total, pass, fail, blocked, other: skip + nt + na, pending: n('PENDING'),
    tcRate: pct(pass + fail, total),
    coverage: pct(pass + fail + nt + na + blocked, total),
    defectRate: pct(fail, total),
    issueRate: pct(fail, pass + fail),
  }
}

/* ─── 런 목록 요약 (TestRunStats 기준) ─── */

/** 실행 완료 수 (PENDING 제외) */
export function executedCount(s: TestRunStats) {
  return s.total - s.pending
}
export function executedPercent(s: TestRunStats) {
  return s.total > 0 ? Math.round((executedCount(s) / s.total) * 100) : 0
}

/** 결과별 칩 — 0건인 결과는 생략 */
const CHIP_META = [
  { key: 'pass',    cls: 'bg-emerald-50 text-emerald-600 dark:bg-emerald-500/10 dark:text-emerald-400' },
  { key: 'fail',    cls: 'bg-rose-50 text-rose-600 dark:bg-rose-500/10 dark:text-rose-400' },
  { key: 'blocked', cls: 'bg-amber-50 text-amber-600 dark:bg-amber-500/10 dark:text-amber-400' },
  { key: 'skip',    cls: 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300' },
] as const
export function resultChips(s: TestRunStats) {
  return CHIP_META.map((m) => ({ ...m, count: s[m.key] })).filter((c) => c.count > 0)
}
