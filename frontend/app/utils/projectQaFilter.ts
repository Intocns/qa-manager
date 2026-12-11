import type { LocationQuery } from 'vue-router'
import { QA_PRIORITY_KEYS, QA_STATUS_KEYS } from '~/composables/useSelectOptions'
import { emptyQaFilter, type QaFilterState } from '~/utils/qaFilter'
import { queryId, queryString, type SortDir } from '~/utils/queryState'
import type { ProjectUpdate, QaItem, QaPriority, QaStatus } from '~/types/api'

/** 프로젝트 개요의 QA 보기·필터·정렬 상태. URL 쿼리와 1:1 로 오간다. */
export type ProjectQaView = 'grouped' | 'list'
export type ProjectQaSortKey = 'update' | 'status' | 'priority' | 'updatedAt'

export interface ProjectQaFilter {
  view: ProjectQaView
  statuses: QaStatus[]
  priority: QaPriority | 'all'
  /** 업데이트 id 문자열 또는 'all' */
  updateId: string
  testerId: number | null
  assigneeId: number | null
  mineOnly: boolean
  search: string
  sort: ProjectQaSortKey
  dir: SortDir
}

const SORT_KEYS: ProjectQaSortKey[] = ['update', 'status', 'priority', 'updatedAt']

/** 열을 처음 눌렀을 때의 방향 — 우선순위는 긴급부터, 수정일은 최근부터 */
export function defaultSortDir(key: ProjectQaSortKey): SortDir {
  return key === 'priority' || key === 'updatedAt' ? 'desc' : 'asc'
}

export function emptyProjectQaFilter(): ProjectQaFilter {
  return {
    view: 'grouped',
    statuses: [],
    priority: 'all',
    updateId: 'all',
    testerId: null,
    assigneeId: null,
    mineOnly: false,
    search: '',
    sort: 'update',
    dir: 'asc',
  }
}

/** 쿼리 → 상태. 모르는 값은 기본값으로 떨어뜨린다. (업데이트 필터 키는 upd — update 는 '해당 업데이트로 스크롤'이 이미 쓴다) */
export function parseProjectQaQuery(query: LocationQuery): ProjectQaFilter {
  const statuses = queryString(query, 'status').split(',')
  const priority = queryString(query, 'priority')
  const sortRaw = queryString(query, 'sort') as ProjectQaSortKey
  const sort = SORT_KEYS.includes(sortRaw) ? sortRaw : 'update'
  const dirRaw = queryString(query, 'dir')
  const upd = queryId(query, 'upd')
  return {
    view: queryString(query, 'qaView') === 'list' ? 'list' : 'grouped',
    statuses: QA_STATUS_KEYS.filter((s) => statuses.includes(s)),
    priority: (QA_PRIORITY_KEYS as string[]).includes(priority) ? (priority as QaPriority) : 'all',
    updateId: upd != null ? String(upd) : 'all',
    testerId: queryId(query, 'tester'),
    assigneeId: queryId(query, 'assignee'),
    mineOnly: queryString(query, 'mine') === '1',
    search: queryString(query, 'q'),
    sort,
    dir: dirRaw === 'asc' || dirRaw === 'desc' ? dirRaw : defaultSortDir(sort),
  }
}

/** 상태 → 쿼리 patch. 기본값인 항목은 undefined(=쿼리에서 제거). */
export function projectQaQueryPatch(f: ProjectQaFilter): Record<string, string | undefined> {
  return {
    qaView: f.view === 'list' ? 'list' : undefined,
    status: f.statuses.length ? f.statuses.join(',') : undefined,
    priority: f.priority !== 'all' ? f.priority : undefined,
    upd: f.updateId !== 'all' ? f.updateId : undefined,
    tester: f.testerId != null ? String(f.testerId) : undefined,
    assignee: f.assigneeId != null ? String(f.assigneeId) : undefined,
    mine: f.mineOnly ? '1' : undefined,
    q: f.search.trim() ? f.search : undefined,
    sort: f.sort !== 'update' ? f.sort : undefined,
    dir: f.dir !== defaultSortDir(f.sort) ? f.dir : undefined,
  }
}

/** 보기·정렬을 뺀, 목록을 실제로 줄이는 조건이 하나라도 걸렸는지 */
export function isProjectQaFiltering(f: ProjectQaFilter): boolean {
  return f.statuses.length > 0
    || f.priority !== 'all'
    || f.updateId !== 'all'
    || f.testerId != null
    || f.assigneeId != null
    || f.mineOnly
    || f.search.trim() !== ''
}

/** applyQaFilter 에 넘길 상태. projectId 는 QA 상세 사이드바에 저장할 때만 채운다. */
export function toQaFilterState(f: ProjectQaFilter, projectId?: number): QaFilterState {
  return {
    ...emptyQaFilter(),
    statuses: f.statuses,
    priority: f.priority,
    projectId: projectId != null ? String(projectId) : 'all',
    updateId: f.updateId,
    testerId: f.testerId,
    assigneeId: f.assigneeId,
    mineOnly: f.mineOnly,
    search: f.search,
  }
}

/** 목록 보기 정렬. 같은 값끼리는 들어온 순서를 유지한다. */
export function sortProjectQa(items: QaItem[], updates: ProjectUpdate[], key: ProjectQaSortKey, dir: SortDir): QaItem[] {
  const updateOrder = new Map(updates.map((u, i) => [u.id, i]))
  const rank = (q: QaItem): number | string => {
    switch (key) {
      case 'update': return updateOrder.get(q.updateId) ?? Number.MAX_SAFE_INTEGER
      case 'status': return QA_STATUS_KEYS.indexOf(q.status)
      case 'priority': return QA_PRIORITY_KEYS.indexOf(q.priority)
      case 'updatedAt': return q.updatedAt ?? ''
    }
  }
  const sign = dir === 'asc' ? 1 : -1
  return items
    .map((q, i) => ({ q, i, r: rank(q) }))
    .sort((a, b) => (a.r < b.r ? -sign : a.r > b.r ? sign : a.i - b.i))
    .map((x) => x.q)
}
