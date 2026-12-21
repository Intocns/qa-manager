import assert from 'node:assert/strict'
import { test } from 'node:test'
import { suggestQaStatus } from '../app/utils/qaSuggestion.ts'

test('PASS 면 수정완료·추가확인필요 QA 를 확인완료로 제안한다', () => {
  assert.equal(suggestQaStatus('PASS', 'fix_done'), 'confirmed')
  assert.equal(suggestQaStatus('PASS', 'needs_recheck'), 'confirmed')
})
test('FAIL 이면 수정완료·확인완료 QA 를 수정필요로 제안한다', () => {
  assert.equal(suggestQaStatus('FAIL', 'fix_done'), 'needs_fix')
  assert.equal(suggestQaStatus('FAIL', 'confirmed'), 'needs_fix')
})
test('사람이 다루는 중인 QA 와 PASS·FAIL 이 아닌 결과는 제안하지 않는다', () => {
  for (const s of ['needs_fix', 'in_progress', 'on_hold'] as const) {
    assert.equal(suggestQaStatus('PASS', s), null)
    assert.equal(suggestQaStatus('FAIL', s), null)
  }
  assert.equal(suggestQaStatus('PASS', 'confirmed'), null)
  assert.equal(suggestQaStatus('BLOCKED', 'fix_done'), null)
  assert.equal(suggestQaStatus('PENDING', 'fix_done'), null)
})
