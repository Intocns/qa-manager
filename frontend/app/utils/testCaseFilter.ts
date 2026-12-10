import type { LocationQuery } from 'vue-router'
import { TEST_PRIORITY_KEYS } from '~/composables/useSelectOptions'
import { queryId, queryString, type SortDir } from '~/utils/queryState'
import type { TestCase, TestCaseOrigin, TestCasePriority } from '~/types/api'

/** 테스트 케이스 목록의 스위트 선택·필터·정렬 상태. URL 쿼리와 1:1 로 오간다. */
export type TestCaseSortKey = 'default' | 'title' | 'steps' | 'priority' | 'updatedAt'

export interface TestCaseFilter {
  /** 'all' 전체 / 'none' 미분류 / number 스위트 id */
  suite: 'all' | 'none' | number
  search: string
  priority: TestCasePriority | 'all'
  origin: TestCaseOrigin | 'all'
  staleOnly: boolean
  sort: TestCaseSortKey
  dir: SortDir
}

const SORT_KEYS: TestCaseSortKey[] = ['default', 'title', 'steps', 'priority', 'updatedAt']

export function defaultTestCaseSortDir(key: TestCaseSortKey): SortDir {
  return key === 'priority' || key === 'updatedAt' || key === 'steps' ? 'desc' : 'asc'
}

export function parseTestCaseQuery(query: LocationQuery): TestCaseFilter {
  const suiteRaw = queryString(query, 'suite')
  const suiteId = queryId(query, 'suite')
  const priority = queryString(query, 'tprio')
  const origin = queryString(query, 'torigin')
  const sortRaw = queryString(query, 'tsort') as TestCaseSortKey
  const sort = SORT_KEYS.includes(sortRaw) ? sortRaw : 'default'
  const dirRaw = queryString(query, 'tdir')
  return {
    suite: suiteRaw === 'none' ? 'none' : suiteId ?? 'all',
    search: queryString(query, 'tq'),
    priority: (TEST_PRIORITY_KEYS as string[]).includes(priority) ? (priority as TestCasePriority) : 'all',
    origin: origin === 'MANUAL' || origin === 'FLOW' ? origin : 'all',
    staleOnly: queryString(query, 'tstale') === '1',
    sort,
    dir: dirRaw === 'asc' || dirRaw === 'desc' ? dirRaw : defaultTestCaseSortDir(sort),
  }
}

export function testCaseQueryPatch(f: TestCaseFilter): Record<string, string | undefined> {
  return {
    suite: f.suite === 'all' ? undefined : String(f.suite),
    tq: f.search.trim() ? f.search : undefined,
    tprio: f.priority !== 'all' ? f.priority : undefined,
    torigin: f.origin !== 'all' ? f.origin : undefined,
    tstale: f.staleOnly ? '1' : undefined,
    tsort: f.sort !== 'default' ? f.sort : undefined,
    tdir: f.dir !== defaultTestCaseSortDir(f.sort) ? f.dir : undefined,
  }
}

/** 스위트 선택을 뺀 조건이 하나라도 걸렸는지 */
export function isTestCaseFiltering(f: TestCaseFilter): boolean {
  return f.search.trim() !== '' || f.priority !== 'all' || f.origin !== 'all' || f.staleOnly
}

/** 스위트 선택을 제외한 조건만 적용 (스위트별 건수 계산용) */
export function applyTestCaseFilter(cases: TestCase[], f: TestCaseFilter): TestCase[] {
  const s = f.search.trim().toLowerCase()
  return cases.filter((c) => {
    if (f.priority !== 'all' && c.priority !== f.priority) return false
    if (f.origin !== 'all' && c.origin !== f.origin) return false
    if (f.staleOnly && !c.flowStale) return false
    if (s) {
      const hay = [c.code ?? '', c.title, c.screenId ?? '', c.requirementId ?? '', c.categoryMid ?? '', c.categorySub ?? '',
        c.precondition ?? '', c.testData ?? '', ...c.steps.flatMap((st) => [st.action, st.expected])]
        .join('\n')
        .toLowerCase()
      if (!hay.includes(s)) return false
    }
    return true
  })
}

export function inSuite(c: TestCase, suite: TestCaseFilter['suite']): boolean {
  if (suite === 'all') return true
  if (suite === 'none') return c.suiteId == null
  return c.suiteId === suite
}

export function sortTestCases(cases: TestCase[], key: TestCaseSortKey, dir: SortDir): TestCase[] {
  if (key === 'default') return cases
  const rank = (c: TestCase): number | string => {
    switch (key) {
      case 'title': return c.title.toLowerCase()
      case 'steps': return c.steps.length
      case 'priority': return TEST_PRIORITY_KEYS.indexOf(c.priority)
      case 'updatedAt': return c.updatedAt ?? ''
    }
  }
  const sign = dir === 'asc' ? 1 : -1
  return cases
    .map((c, i) => ({ c, i, r: rank(c) }))
    .sort((a, b) => (a.r < b.r ? -sign : a.r > b.r ? sign : a.i - b.i))
    .map((x) => x.c)
}
