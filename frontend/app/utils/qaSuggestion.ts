import type { QaStatus, TestRunCaseResult } from '../types/api'

/**
 * 런 결과로 같은 TC 에서 나온 QA 상태를 바꾸자고 제안할 값. 바꾸지 않을 때는 null.
 * 제안만 하고 바꾸는 것은 사람이 누른다 — QA 상태 결정권은 사람에게 둔다.
 * - PASS: 수정완료 · 추가확인필요 → 확인완료
 * - FAIL: 수정완료 · 확인완료 → 수정필요 (고쳤다던 것·끝난 것이 다시 실패)
 * 수정필요·진행중·보류는 아직 사람이 다루는 중이라 건드리지 않는다.
 */
export function suggestQaStatus(result: TestRunCaseResult, status: QaStatus): QaStatus | null {
  if (result === 'PASS' && (status === 'fix_done' || status === 'needs_recheck')) return 'confirmed'
  if (result === 'FAIL' && (status === 'fix_done' || status === 'confirmed')) return 'needs_fix'
  return null
}
