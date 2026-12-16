import assert from 'node:assert/strict'
import { test } from 'node:test'
import { branchOwner, clearBranchOwners, setBranchOwner } from '../app/utils/testRunSetup.ts'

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
