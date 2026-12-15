import { markdownToPlain } from '~/utils/markdownText'
import type { QaItem } from '~/types/api'

/** QA 목록 필터 상태. QAList(목록 페이지)와 상세 사이드바가 공유한다. */
export interface QaFilterState {
  status: string
  /** 여러 상태 동시 선택 (프로젝트 개요). 비어 있거나 없으면 무시한다. status 와 함께 쓰면 둘 다 만족해야 한다. */
  statuses?: string[]
  priority: string
  projectId: string
  /** 여러 프로젝트 동시 선택 (상세 사이드바). 비어 있거나 없으면 무시한다. projectId 와 함께 쓰면 둘 다 만족해야 한다. */
  projectIds?: string[]
  updateId: string
  /** 여러 업데이트 동시 선택 (상세 사이드바). 비어 있거나 없으면 무시한다. updateId 와 함께 쓰면 둘 다 만족해야 한다. */
  updateIds?: string[]
  testerId: number | null
  assigneeId: number | null
  mineOnly: boolean
  search: string
}

export function emptyQaFilter(): QaFilterState {
  return {
    status: 'all',
    priority: 'all',
    projectId: 'all',
    updateId: 'all',
    testerId: null,
    assigneeId: null,
    mineOnly: false,
    search: '',
  }
}

/**
 * items 에 필터를 적용해 반환.
 * - meId: '내 것만' 판정용(로그인 사용자 id).
 * - updateToProject: 프로젝트 필터용 updateId→projectId 매핑. 없으면 프로젝트 필터는 무시한다.
 * - excludeUpdateIds: 이 업데이트들에 속한 QA 는 제외 ('배포완료 숨기기' 토글용).
 */
export function applyQaFilter(
  items: QaItem[],
  f: QaFilterState,
  meId?: number | null,
  updateToProject?: Map<number, number>,
  excludeUpdateIds?: Set<number>,
): QaItem[] {
  return items.filter((item) => {
    if (excludeUpdateIds?.has(item.updateId)) return false
    if (f.status !== 'all' && item.status !== f.status) return false
    if (f.statuses?.length && !f.statuses.includes(item.status)) return false
    if (f.priority !== 'all' && item.priority !== f.priority) return false
    if (f.projectId !== 'all' && updateToProject) {
      if (String(updateToProject.get(item.updateId) ?? '') !== f.projectId) return false
    }
    if (f.projectIds?.length && updateToProject) {
      if (!f.projectIds.includes(String(updateToProject.get(item.updateId) ?? ''))) return false
    }
    if (f.updateId !== 'all' && String(item.updateId) !== f.updateId) return false
    if (f.updateIds?.length && !f.updateIds.includes(String(item.updateId))) return false

    if (f.testerId != null && item.tester?.id !== f.testerId) return false
    if (f.assigneeId != null
      && item.assignee1?.id !== f.assigneeId
      && item.assignee2?.id !== f.assigneeId) return false

    if (f.mineOnly && meId != null) {
      const matchMine = item.tester?.id === meId
        || item.assignee1?.id === meId
        || item.assignee2?.id === meId
      if (!matchMine) return false
    }

    if (f.search.trim()) {
      const s = f.search.toLowerCase()
      const names = [item.tester?.name, item.assignee1?.name, item.assignee2?.name]
        .filter((x): x is string => Boolean(x))
        .join(' ')
        .toLowerCase()
      return (
        item.title.toLowerCase().includes(s) ||
        markdownToPlain(item.description).toLowerCase().includes(s) ||
        names.includes(s)
      )
    }
    return true
  })
}

const FILTER_KEY = 'qa:nav:filter'

/** 목록에서 상세로 진입할 때 현재 필터를 저장. 상세 사이드바가 이를 복원한다. */
export function saveQaFilter(f: QaFilterState) {
  if (!import.meta.client) return
  try {
    sessionStorage.setItem(FILTER_KEY, JSON.stringify(f))
  } catch { /* sessionStorage 접근 불가 환경은 무시 */ }
}

export function loadQaFilter(): QaFilterState | null {
  if (!import.meta.client) return null
  try {
    const raw = sessionStorage.getItem(FILTER_KEY)
    if (!raw) return null
    return { ...emptyQaFilter(), ...JSON.parse(raw) }
  } catch {
    return null
  }
}
