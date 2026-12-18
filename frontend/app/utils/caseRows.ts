/**
 * 실행 화면이 케이스 줄과 시나리오 이름을 만드는 규칙.
 * node --test 로 바로 돌리므로 값(value) import 를 두지 않는다.
 */

/** 같은 케이스로 묶는 키. 흐름에서 나뉜 시나리오는 같은 TC 도 따로 센다. 원본이 지워졌으면 null */
export function caseRowKey(c: { caseId: number | null; runSuiteId?: number | null }): string | null {
  return c.caseId == null ? null : `c${c.runSuiteId ?? ''}/${c.caseId}`
}

/** 시나리오 이름 — 흐름에서 나뉘었으면 케이스 이름을 붙인다 (주문 확인 · 기업) */
export function suiteTitle(s: { name: string; branchLabel?: string | null }): string {
  return s.branchLabel ? `${s.name} · ${s.branchLabel}` : s.name
}
