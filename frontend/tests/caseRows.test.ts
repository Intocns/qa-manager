import assert from 'node:assert/strict'
import { test } from 'node:test'
import { caseRowKey, suiteTitle } from '../app/utils/caseRows.ts'

test('같은 TC 라도 케이스(런 시나리오)가 다르면 다른 줄이다', () => {
  assert.notEqual(caseRowKey({ caseId: 1, runSuiteId: 10 }), caseRowKey({ caseId: 1, runSuiteId: 11 }))
})
test('같은 런 시나리오의 같은 TC 는 OS 가 달라도 한 줄이다', () => {
  const ios = { caseId: 1, runSuiteId: 10, platform: 'IOS' }
  const android = { caseId: 1, runSuiteId: 10, platform: 'ANDROID' }
  assert.equal(caseRowKey(ios), caseRowKey(android))
  assert.equal(caseRowKey({ caseId: 1 }), caseRowKey({ caseId: 1, runSuiteId: null }))
})
test('원본이 지워진 항목은 키가 없다', () => {
  assert.equal(caseRowKey({ caseId: null, runSuiteId: 10 }), null)
})
test('시나리오 이름 뒤에 케이스 이름을 붙인다', () => {
  assert.equal(suiteTitle({ name: '주문 확인', branchLabel: '기업' }), '주문 확인 · 기업')
  assert.equal(suiteTitle({ name: '주문 확인', branchLabel: null }), '주문 확인')
  assert.equal(suiteTitle({ name: '주문 확인' }), '주문 확인')
})
