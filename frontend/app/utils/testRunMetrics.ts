import type { TestPlatform, TestRunCase, TestRunCaseResult, TestRunStats } from '~/types/api'

export const PLATFORM_LABELS: Record<TestPlatform, string> = { PC: 'PC', ANDROID: 'Android', IOS: 'iOS' }

/** 실행 항목을 나누는 기준 — COMMON 은 플랫폼이 없는 공통 항목 */
export type PlatformKey = TestPlatform | 'COMMON'

/**
 * 플랫폼별 결과를 TC 하나의 결과로 합치는 우선순위 (통합테스트 양식).
 * 한쪽이라도 Fail 이면 Fail, 모두 NA 면 NA. 한 OS에서만 수행하는 TC는 그 OS 항목만 만든다(예전 런에는 나머지가 NA 로 적혀 있다).
 */
const COMBINE_ORDER: TestRunCaseResult[] = ['FAIL', 'BLOCKED', 'PENDING', 'NT', 'SKIP', 'PASS', 'NA']

export function combineResults(results: TestRunCaseResult[]): TestRunCaseResult {
  return COMBINE_ORDER.find((r) => results.includes(r)) ?? 'PENDING'
}

/** 실행 항목(케이스 × 플랫폼)을 TC 단위로 묶어 합친 결과. 원본 케이스가 지워진 항목은 따로 센다. */
export function combinedByCase(cases: TestRunCase[]): TestRunCaseResult[] {
  const groups = new Map<string, TestRunCaseResult[]>()
  for (const c of cases) {
    const key = c.caseId != null ? `c${c.caseId}` : `r${c.id}`
    groups.set(key, [...(groups.get(key) ?? []), c.result])
  }
  return [...groups.values()].map(combineResults)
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
