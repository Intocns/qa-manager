import type { LocationQuery, LocationQueryRaw } from 'vue-router'

/** 쿼리 값 하나를 문자열로 (배열이면 첫 값). 없으면 ''. */
export function queryString(query: LocationQuery, key: string): string {
  const v = query[key]
  const first = Array.isArray(v) ? v[0] : v
  return typeof first === 'string' ? first : ''
}

/** 양의 정수 쿼리 값. 아니면 null. */
export function queryId(query: LocationQuery, key: string): number | null {
  const raw = queryString(query, key)
  if (!/^\d+$/.test(raw)) return null
  return Number(raw)
}

/**
 * 현재 쿼리에 patch 를 덮어쓴 새 쿼리. 값이 undefined 인 키는 지운다.
 * 필터가 자기 키만 바꾸고 다른 쿼리(tab, view 등)는 그대로 두기 위해 쓴다.
 */
export function mergeQuery(current: LocationQuery, patch: Record<string, string | undefined>): LocationQueryRaw {
  const next: LocationQueryRaw = { ...current }
  for (const [k, v] of Object.entries(patch)) {
    if (v === undefined) delete next[k]
    else next[k] = v
  }
  return next
}

export type SortDir = 'asc' | 'desc'
