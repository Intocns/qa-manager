import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  addForkAfter, autoLayout, chainFlow, clearLayout, connect, flowProblems, flowVariants, hasFork, isAutoLayout, linkTargets, removeFork, removeScenario, restoreFlow, restoreScenario, setNext, updateFork,
} from '../app/utils/runFlow.ts'
import type { RunFlow, RunFlowFork, RunFlowScenario } from '../app/types/api'
import { flowOf, fork, lanes, scenario, start, tax } from './flowFixtures.ts'

const names = { fork: (n: number) => `분기 ${n}`, branch: (n: number) => `케이스 ${n}` }
const na = (name: string) => `${name} 해당 없음`
/** 화살표를 'n0>n1', 'f1:b1>n3' 로 — 순서와 id 는 보지 않는다 */
const arrows = (f: RunFlow | null) => f && f.edges.map((e) => `${e.source}${e.branchId ? `:${e.branchId}` : ''}>${e.target}`).sort()
const keys = (f: RunFlow) => flowVariants(f, na).map((v) => `${v.suiteId}${v.branchKey ? ` ${v.branchKey}` : ''}`)
const nodeOf = (f: RunFlow, suiteId: number) => f.nodes.find((n): n is RunFlowScenario => n.type === 'scenario' && n.suiteId === suiteId)!
const forkOf = (f: RunFlow, id = 'f1') => f.nodes.find((n): n is RunFlowFork => n.id === id && n.type === 'fork')!

test('한 줄 흐름은 받은 순서대로 이어지고 분기가 없다', () => {
  const f = chainFlow([30, 10, 20])
  assert.deepEqual(keys(f), ['30', '10', '20'])
  assert.equal(hasFork(f), false)
  assert.deepEqual(flowProblems(f), [])
})
test('다음이 있는 시나리오에서 하나 더 이으면 분기가 생기고, 또 이으면 갈래가 늘어난다', () => {
  const f = flowOf([start(), scenario(1), scenario(2), scenario(3), scenario(4)], 'n0>n1', 'n1>n2')
  const once = connect(f, { nodeId: 'n1' }, 'n3', names)!
  assert.deepEqual(arrows(once), ['f1:b1>n2', 'f1:b2>n3', 'n0>n1', 'n1>f1'])
  assert.equal(forkOf(once).name, '분기 1')
  assert.deepEqual(forkOf(once).branches, [{ id: 'b1', label: '케이스 1' }, { id: 'b2', label: '케이스 2' }])
  const twice = connect(once, { nodeId: 'n1' }, 'n4', names)!
  assert.deepEqual(forkOf(twice).branches.map((b) => b.label), ['케이스 1', '케이스 2', '케이스 3'])
  assert.deepEqual(flowProblems(twice), [])
  assert.deepEqual(arrows(f), ['n0>n1', 'n1>n2']) // 받은 값은 그대로
})
test('시작에서도 갈라지고, 이미 이어진 곳을 다시 이으면 그대로다', () => {
  const f = flowOf([start(), scenario(1), scenario(2)], 'n0>n1')
  assert.deepEqual(arrows(connect(f, { nodeId: 'n0' }, 'n2', names)), ['f1:b1>n1', 'f1:b2>n2', 'n0>f1'])
  assert.deepEqual(arrows(connect(f, { nodeId: 'n0' }, 'n1', names)), ['n0>n1'])
})
test('다음이 없으면 그대로 잇고, 갈래는 다음을 바꾼다', () => {
  assert.deepEqual(arrows(connect(flowOf([start(), scenario(1)]), { nodeId: 'n0' }, 'n1', names)), ['n0>n1'])
  const f = connect(lanes(), { nodeId: 'f1', branchId: 'b2' }, 'n4', names)!
  assert.ok(arrows(f)!.includes('f1:b2>n4') && !arrows(f)!.includes('f1:b2>n3'))
})
test('되돌아가거나 시작·자기 자신으로 가는 연결은 만들지 않는다', () => {
  assert.equal(connect(lanes(), { nodeId: 'n4' }, 'n1', names), null)
  assert.equal(connect(lanes(), { nodeId: 'n4' }, 'n4', names), null)
  assert.equal(connect(lanes(), { nodeId: 'n4' }, 'n0', names), null)
  assert.equal(setNext(lanes(), { nodeId: 'n5' }, 'f1'), null)
  // n2 의 다음 분기에 갈래를 더하면 그 분기로 되돌아오는 경우
  const f = flowOf([start(), fork('f1', '가', { b1: '1', b2: '2' }), scenario(1), scenario(2), fork('f2', '나', { b3: '1', b4: '2' })],
    'n0>f1', 'f1:b1>n1', 'n1>f2', 'f1:b2>n2', 'n2>f2')
  assert.equal(connect(f, { nodeId: 'n1' }, 'n2', names), null)
})
test('다음 목록은 분기를 만들지 않고 바꾸거나 끝낸다', () => {
  assert.ok(arrows(setNext(lanes(), { nodeId: 'n2' }, 'n4'))!.includes('n2>n4'))
  const ended = setNext(lanes(), { nodeId: 'f1', branchId: 'b1' }, null)!
  assert.ok(!arrows(ended)!.some((a) => a.startsWith('f1:b1')))
})
test('분기를 뒤에 넣으면 두 갈래 모두 원래 다음으로 이어진다', () => {
  const f = addForkAfter(flowOf([start(), scenario(1), scenario(2)], 'n0>n1', 'n1>n2'), { nodeId: 'n1' }, names)
  assert.deepEqual(arrows(f), ['f1:b1>n2', 'f1:b2>n2', 'n0>n1', 'n1>f1'])
  const nested = addForkAfter(f, { nodeId: 'f1', branchId: 'b2' }, names)
  assert.deepEqual(arrows(nested), ['f1:b1>n2', 'f1:b2>f2', 'f2:b3>n2', 'f2:b4>n2', 'n0>n1', 'n1>f1'])
  assert.equal(forkOf(nested, 'f2').name, '분기 2')
})
test('갈래를 지우면 그 화살표도 지워진다', () => {
  const f = updateFork(lanes(['f1']), 'f1', { name: '유형', branches: [{ id: 'b2', label: '기업 회원' }] })
  assert.equal(forkOf(f).name, '유형')
  assert.ok(!arrows(f)!.includes('f1:b1>n2') && arrows(f)!.includes('f1:b2>n3'))
})
test('분기를 지우면 첫 갈래만 이어지고 기준과 뺀 케이스에서도 빠진다', () => {
  const f = removeFork(lanes(['f1']), 'f1')
  assert.deepEqual(arrows(f), ['n0>n1', 'n1>n2', 'n2>n5', 'n3>n4', 'n5>n4'])
  assert.deepEqual(flowProblems(f), [{ nodeId: 'n3', kind: 'unreachable' }])
  const g = removeFork(tax(['f1', 'f2'], [], ['f1:b2|f2:b3']), 'f2')
  assert.deepEqual([nodeOf(g, 3).basis, nodeOf(g, 3).skip], [['f1'], []])
})
test('갈래의 유일한 시나리오를 빼면 갈래는 남아 합류 카드로 이어진다', () => {
  const f = removeScenario(lanes(['f1']), 3)
  assert.ok(arrows(f)!.includes('f1:b2>n4'))
  assert.deepEqual(flowProblems(f), [])
  assert.deepEqual(keys(f), ['1', '2', '5', '4 f1:b1', '4 f1:b2'])
})
test('여러 갈래가 모이던 시나리오를 빼면 모두 다음으로, 마지막이면 거기서 끝난다', () => {
  assert.deepEqual(arrows(removeScenario(tax(), 3)), ['f1:b1>n4', 'f1:b2>f2', 'f2:b3>n4', 'f2:b4>n4', 'n0>n1', 'n1>f1'])
  const f = removeScenario(lanes(), 4)
  assert.deepEqual(arrows(f), ['f1:b1>n2', 'f1:b2>n3', 'n0>n1', 'n1>f1', 'n2>n5'])
  assert.deepEqual(flowProblems(f), [])
})
test('뺀 시나리오를 되살리면 제자리로 돌아오고, 뺀 순서를 거꾸로 하면 모두 돌아온다', () => {
  const full = tax(['f1'], [], ['f1:b1'])
  const a = removeScenario(full, 3)
  const b = removeScenario(a, 4)
  const back = restoreScenario(restoreScenario(b, 4, a), 3, full)
  assert.deepEqual(arrows(back), arrows(full))
  assert.deepEqual(nodeOf(back, 3).skip, ['f1:b1'])
  const tail = removeScenario(lanes(), 4)
  assert.deepEqual(arrows(restoreScenario(tail, 4, lanes())), arrows(lanes()))
})
test('이웃이 함께 빠져 있어도 남은 카드 사이의 제자리로 돌아온다', () => {
  // 실패한 로그아웃(4)만 이어받은 뒤 나머지를 하나씩 다시 넣는다
  const full = lanes(['f1'])
  const only4 = [1, 2, 5, 3].reduce(removeScenario, full)
  const with5 = restoreScenario(only4, 5, full)
  assert.deepEqual(arrows(with5), ['f1:b1>n5', 'f1:b2>n4', 'n0>f1', 'n5>n4'])
  assert.deepEqual(flowProblems(with5), [])
  const all = [2, 1, 3].reduce((f, id) => restoreScenario(f, id, full), with5)
  assert.deepEqual(arrows(all), arrows(full))
})
test('빠져 있는 동안 고친 이름과 뺀 케이스는 다시 넣어도 남는다', () => {
  const full = lanes(['f1'])
  let f = updateFork([2, 5].reduce(removeScenario, full), 'f1', { name: '등급' })
  f = { ...f, nodes: f.nodes.map((n) => (n.id === 'n4' ? { ...n, skip: ['f1:b1'] } as typeof n : n)) }
  const back = restoreScenario(f, 2, full)
  assert.deepEqual(flowProblems(back), [])
  assert.equal(back.nodes.find((n) => n.type === 'fork')!.name, '등급')
  assert.deepEqual(nodeOf(back, 4).skip, ['f1:b1'])
})
test('그 사이 연결이 바뀌었거나 처음 넣는 시나리오는 이어지지 않은 카드로 놓인다', () => {
  const cut = setNext(removeScenario(lanes(), 3), { nodeId: 'f1', branchId: 'b2' }, 'n5')!
  const f = restoreScenario(cut, 3, lanes())
  assert.ok(arrows(f)!.includes('f1:b2>n5'))
  assert.deepEqual(flowProblems(f), [{ nodeId: nodeOf(f, 3).id, kind: 'unreachable' }])
  const added = restoreScenario(lanes(), 9, null)
  assert.deepEqual(flowProblems(added), [{ nodeId: nodeOf(added, 9).id, kind: 'unreachable' }])
  assert.equal(restoreScenario(lanes(), 3, null).nodes.length, lanes().nodes.length) // 이미 있으면 그대로
  // 예전 분기의 기준을 새 분기에 잘못 쓰지 않도록 나누기 설정은 비운다
  assert.deepEqual([nodeOf(restoreScenario(setNext(removeScenario(tax(['f1'], [], ['f1:b1']), 3), { nodeId: 'f1', branchId: 'b1' }, null)!, 3, tax(['f1'], [], ['f1:b1'])), 3)]
    .map((n) => [n.basis, n.skip]), [[[], []]])
})
test('이을 수 있는 카드에는 시작·자기 자신·앞 카드가 없다', () => {
  assert.deepEqual(linkTargets(lanes(), 'n2'), ['n3', 'n4', 'n5'])
  assert.deepEqual(linkTargets(lanes(), 'n4'), [])
})
test('손으로 옮기지 않은 흐름은 자동으로 놓고, 옮기면 그 자리를 지킨다', () => {
  assert.equal(isAutoLayout(chainFlow([1, 2])), true)
  const laid = autoLayout(chainFlow([1, 2]))
  assert.equal(isAutoLayout(laid), false)
  assert.equal(isAutoLayout(clearLayout(laid)), true)
  // 옮긴 흐름에 분기를 끼우면 뒤 카드를 밀어 자리를 만든다
  const x = (f: RunFlow, id: string) => f.nodes.find((n) => n.id === id)!.position.x
  const f = addForkAfter(laid, { nodeId: 'n1' }, names)
  assert.ok(x(f, 'n1') + 240 < x(f, 'f1') && x(f, 'f1') + 240 < x(f, 'n2'))
})

/** 흐름대로 만든 런 시나리오 */
const runRows = (f: RunFlow) => flowVariants(f, na).map((v, i) => ({ id: 100 + i, flowNode: v.nodeId, branchKey: v.branchKey, suiteId: v.suiteId }))
test('이전 런: 다시 할 케이스만 남기고, 다시 할 것이 없는 시나리오는 뺀다', () => {
  const f = lanes(['f1'])
  const rows = runRows(f) // 1, 2, 5, 3, 4 b1, 4 b2
  const next = restoreFlow(f, rows, new Set([105]), new Set([1, 2, 3, 4, 5]))
  assert.deepEqual(keys(next), ['4 f1:b2'])
  assert.deepEqual(nodeOf(next, 4).skip, ['f1:b1'])
  assert.deepEqual(flowProblems(next), [])
})
test('이전 런: 지워진 시나리오는 빠지고 분기는 남는다', () => {
  const f = lanes(['f1'])
  const rows = runRows(f).map((r) => (r.suiteId === 3 ? { ...r, suiteId: null } : r))
  const next = restoreFlow(f, rows, new Set(rows.map((r) => r.id)), new Set([1, 2, 4, 5]))
  assert.deepEqual(keys(next), ['1', '2', '5', '4 f1:b1', '4 f1:b2'])
  assert.ok(hasFork(next))
})
test('이전 런에서 뺐던 케이스는 전체를 불러와도 빠져 있다', () => {
  const f = tax(['f1'], [], ['f1:b1'])
  const rows = runRows(f)
  const next = restoreFlow(f, rows, new Set(rows.map((r) => r.id)), new Set([1, 3, 4]))
  assert.deepEqual(keys(next), keys(f))
  assert.deepEqual(nodeOf(next, 3).skip, ['f1:b1'])
})
test('자동 정렬: 화살표는 왼쪽에서 오른쪽으로 가고 카드가 겹치지 않는다', () => {
  for (const f of [tax(), lanes(), restoreScenario(lanes(), 9, null), chainFlow([1, 2, 3])]) {
    const heights = new Map(f.nodes.map((n, i) => [n.id, 80 + i * 60]))
    const laid = autoLayout(f, heights)
    const pos = new Map(laid.nodes.map((n) => [n.id, n.position]))
    for (const e of laid.edges) assert.ok(pos.get(e.source)!.x < pos.get(e.target)!.x, `${e.source}>${e.target}`)
    for (const a of laid.nodes) for (const b of laid.nodes) {
      if (a.id === b.id || a.position.x !== b.position.x || a.position.y > b.position.y) continue
      assert.ok(a.position.y + heights.get(a.id)! <= b.position.y, `${a.id} / ${b.id}`)
    }
  }
})
