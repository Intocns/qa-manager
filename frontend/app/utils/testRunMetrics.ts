import type { TestPlatform, TestRunCase, TestPlatformStats, TestRunCaseResult, TestRunStats, TestRunSuite } from '~/types/api'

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
 * 실행 항목(케이스 × OS)을 케이스 단위로 묶는다. 순서는 처음 나온 순서.
 * 원본이 지워져 caseId 가 빈 항목은 시나리오·TC ID·제목이 같고 OS가 겹치지 않을 때만 같은 케이스로 본다.
 */
export function groupCaseRows(cases: TestRunCase[]): CaseRow[] {
  const rows = new Map<string, TestRunCase[]>()
  for (const c of cases) {
    if (c.caseId != null) {
      const key = `c${c.caseId}`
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

/** 실행 항목 수 집계 — 서버가 주는 런 통계와 같은 기준 */
export function itemStats(cases: TestRunCase[]): TestRunStats {
  const n = (r: TestRunCaseResult) => cases.filter((c) => c.result === r).length
  return {
    total: cases.length, pass: n('PASS'), fail: n('FAIL'), blocked: n('BLOCKED'),
    skip: n('SKIP'), nt: n('NT'), na: n('NA'), pending: n('PENDING'),
  }
}

/** OS별 실행 항목 집계. OS 구분이 없으면 빈 배열 (서버 platformStats 와 같은 기준) */
export function platformStats(cases: TestRunCase[]): TestPlatformStats[] {
  const keys = platformKeysOf(cases)
  if (keys.every((k) => k === 'COMMON')) return []
  return keys.map((k) => ({ platform: platformOf(k), stats: itemStats(cases.filter((c) => platformKey(c.platform) === k)) }))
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
