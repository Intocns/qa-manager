import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  branchOwner, branchOwnersFromRun, clearBranchOwners, clearedCases, fromRun, ownersFromRun, runSuiteIdsInScope, setBranchOwner,
} from '../app/utils/testRunSetup.ts'
import type { TestCase, TestPlatform, TestRunCase, TestRunCaseResult, TestRunSuite } from '../app/types/api'

/** 주문 확인(5)을 일반·기업으로 나눈 런 시나리오 */
const row = (id: number, suiteId: number, branchKey: string, ...owners: [TestPlatform | null, number | null][]) =>
  ({ id, suiteId, flowNode: `n${suiteId}`, branchKey, owners: owners.map(([platform, memberId]) => ({ platform, memberId })) }) as TestRunSuite
const item = (runSuiteId: number, caseId: number | null, result: TestRunCaseResult, title = '주문 내역') =>
  ({ runSuiteId, caseId, result, title, code: null, platform: null }) as TestRunCase

test('케이스 담당자는 따로 정하지 않으면 시나리오 담당자를 따른다', () => {
  const owners = new Map([[3, { PC: 7 }]])
  const plan = setBranchOwner(new Map(), 3, 'f1:b2', 'PC', 9)
  assert.equal(branchOwner(owners, plan, 3, 'f1:b1', 'PC'), 7)
  assert.equal(branchOwner(owners, plan, 3, 'f1:b2', 'PC'), 9)
  assert.equal(branchOwner(owners, plan, 3, 'f1:b2', 'IOS'), 0)
})
test('케이스 담당자를 미지정으로 둘 수 있다', () => {
  assert.equal(branchOwner(new Map([[3, { PC: 7 }]]), setBranchOwner(new Map(), 3, 'f1:b2', 'PC', 0), 3, 'f1:b2', 'PC'), 0)
})
test('시나리오 담당자를 바꾸면 그 OS의 케이스 담당자만 지운다', () => {
  let plan = setBranchOwner(new Map(), 3, 'f1:b2', 'PC', 9)
  plan = setBranchOwner(plan, 3, 'f1:b2', 'IOS', 8)
  plan = setBranchOwner(plan, 33, 'f1:b2', 'PC', 6)
  const left = clearBranchOwners(plan, [3], 'PC')
  const owners = new Map([[3, { PC: 1, IOS: 1 }]])
  assert.equal(branchOwner(owners, left, 3, 'f1:b2', 'PC'), 1)
  assert.equal(branchOwner(owners, left, 3, 'f1:b2', 'IOS'), 8)
  assert.equal(branchOwner(owners, left, 33, 'f1:b2', 'PC'), 6)
})
test('케이스마다 담당자가 같으면 시나리오 담당자만 이어받는다', () => {
  const rows = [row(1, 5, 'f1:b1', ['PC', 2]), row(2, 5, 'f1:b2', ['PC', 2])]
  assert.equal(branchOwnersFromRun(rows).size, 0)
  assert.equal(ownersFromRun(rows).get(5)?.PC, 2)
})
test('케이스마다 담당자가 다르면 케이스별로 이어받는다', () => {
  const rows = [row(1, 5, 'f1:b1', ['PC', 2]), row(2, 5, 'f1:b2', ['PC', null]), row(3, 4, '', ['PC', 3])]
  const [owners, plan] = [ownersFromRun(rows), branchOwnersFromRun(rows)]
  assert.equal(branchOwner(owners, plan, 5, 'f1:b1', 'PC'), 2)
  assert.equal(branchOwner(owners, plan, 5, 'f1:b2', 'PC'), 0)
  assert.equal(branchOwner(owners, plan, 4, '', 'PC'), 3)
})
test('이어받을 범위에 드는 런 시나리오를 고른다', () => {
  const items = [item(1, 8, 'PASS'), item(2, 8, 'FAIL'), item(3, 9, 'NA')]
  assert.deepEqual([...runSuiteIdsInScope(items, 'failed')], [2])
  assert.deepEqual([...runSuiteIdsInScope(items, 'all')], [1, 2])
})
test('지워진 TC 는 케이스마다 있어도 한 번만 센다', () => {
  const rows = [row(1, 5, 'f1:b1'), row(2, 5, 'f1:b2'), row(3, 4, '')]
  const items = [item(1, null, 'PASS'), item(2, null, 'FAIL'), item(3, null, 'PASS')]
  assert.equal(fromRun(items, [] as TestCase[], [], 'all', rows).deletedCases, 2)
})
test('이전 런의 케이스마다 담당자가 달랐으면 새 케이스와 한 번만 수행은 미지정이다', () => {
  const rows = [row(1, 5, 'f1:b1', ['PC', 7], ['IOS', 4]), row(2, 5, 'f1:b2', ['PC', 8], ['IOS', 4])]
  const [owners, plan] = [ownersFromRun(rows), branchOwnersFromRun(rows)]
  assert.equal(branchOwner(owners, plan, 5, 'f1:b3', 'PC'), 0)
  assert.equal(branchOwner(owners, plan, 5, '', 'PC'), 0)
  assert.equal(branchOwner(owners, plan, 5, 'f1:b3', 'IOS'), 4)
  assert.equal(branchOwner(owners, plan, 5, 'f1:b2', 'PC'), 8)
})
test('TC 를 모두 해제한 시나리오는 해제 직전에 고른 TC 를 기억한다', () => {
  const suites = new Map([[5, [1, 2, 3]], [6, [4, 5]]])
  assert.deepEqual([...clearedCases(suites, new Set([1, 3, 4, 5]), new Set([4]))], [[5, [1, 3]]])
  assert.deepEqual([...clearedCases(suites, new Set([4]), new Set([1, 4]))], [])
})
