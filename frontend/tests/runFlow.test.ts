import assert from 'node:assert/strict'
import { test } from 'node:test'
import { basisOptions, branchRows, flowNeighbors, flowProblems, flowVariants, nodeVariants, updateFork } from '../app/utils/runFlow.ts'
import type { FlowRow } from '../app/utils/runFlow.ts'
import type { RunFlow, RunFlowNode } from '../app/types/api'
import { flowOf, fork, lanes, scenario, start, tax } from './flowFixtures.ts'

const na = (name: string) => `${name} 해당 없음`
const keys = (f: RunFlow, node = 'n3') => nodeVariants(f, node, na).map((v) => v.branchKey)
const labels = (f: RunFlow, node = 'n3') => nodeVariants(f, node, na).map((v) => v.branchLabel)
const problems = (f: RunFlow) => flowProblems(f).map((p) => `${p.nodeId} ${p.kind}`)
/** 흐름에 넣을 항목을 런 시나리오로 — id 는 100 + 순서 */
const rowsOf = (f: RunFlow): FlowRow[] => flowVariants(f, na).map((v, i) => ({ id: 100 + i, flowNode: v.nodeId, branchKey: v.branchKey }))
const name = (rows: FlowRow[], ids: number[]) => ids.map((id) => {
  const r = rows.find((x) => x.id === id)!
  return r.branchKey ? `${r.flowNode} ${r.branchKey}` : r.flowNode
})

test('합류한 시나리오는 지나온 분기를 기준으로 고를 수 있고, 고르지 않으면 한 번만 한다', () => {
  assert.deepEqual(basisOptions(tax(), 'n3'), ['f1', 'f2'])
  assert.deepEqual(basisOptions(tax(), 'n1'), [])
  assert.deepEqual(keys(tax()), [''])
  assert.deepEqual(labels(tax()), [null])
})
test('기준 분기에 따라 실제로 있는 조합으로 나뉜다', () => {
  assert.deepEqual(keys(tax(['f1'])), ['f1:b1', 'f1:b2'])
  assert.deepEqual(labels(tax(['f1'])), ['일반', '기업'])
  // 고른 순서와 상관없이 흐름 순서
  assert.deepEqual(keys(tax(['f2', 'f1'])), ['f1:b1|f2:', 'f1:b2|f2:b3', 'f1:b2|f2:b4'])
  assert.deepEqual(labels(tax(['f1', 'f2'])), ['일반 · 세금계산서 해당 없음', '기업 · 발행', '기업 · 미발행'])
})
test('수행 순서는 한 갈래를 끝까지 놓은 뒤 다음 갈래, 마지막에 합류한 시나리오', () => {
  assert.deepEqual(flowVariants(lanes(), na).map((v) => v.suiteId), [1, 2, 5, 3, 4])
  assert.deepEqual(flowVariants(lanes(['f1']), na).map((v) => `${v.suiteId}${v.branchKey}`), ['1', '2', '5', '3', '4f1:b1', '4f1:b2'])
})
test('한 갈래에만 있는 시나리오는 나뉘지 않고 케이스 이름만 붙는다', () => {
  assert.deepEqual(nodeVariants(lanes(), 'n3', na), [{ nodeId: 'n3', suiteId: 3, branchKey: '', branchLabel: '기업' }])
  assert.deepEqual(basisOptions(lanes(), 'n3'), [])
})
test('이번 런에서 뺀 케이스는 빠지고, 설정 목록에는 남는다', () => {
  const f = tax(['f1'], [], ['f1:b1'])
  assert.deepEqual(flowVariants(f, na).map((v) => `${v.suiteId}${v.branchKey}`), ['1', '3f1:b2', '4'])
  assert.deepEqual(keys(f), ['f1:b1', 'f1:b2'])
  assert.deepEqual(problems(tax(['f1'], [], ['f1:b1', 'f1:b2'])), ['n3 allSkipped'])
})
/** 로그인 → 회원 유형(2) → 결제 수단(2) → 주문 확인 */
const twice = (basis: string[]) => flowOf(
  [start(), scenario(1), fork('f1', '회원 유형', { b1: '일반', b2: '기업' }), fork('f2', '결제 수단', { b3: '카드', b4: '계좌' }), scenario(3, basis)],
  'n0>n1', 'n1>f1', 'f1:b1>f2', 'f1:b2>f2', 'f2:b3>n3', 'f2:b4>n3')
test('이어진 분기는 고른 기준만큼만 곱해진다', () => {
  assert.equal(keys(twice(['f1', 'f2'])).length, 4)
  assert.deepEqual(labels(twice(['f2'])), ['카드', '계좌'])
})
test('기준으로 고른 분기가 사라지거나 더는 갈리지 않으면 한 번만 한다', () => {
  const gone = flowOf([start(), scenario(1), scenario(3, ['f9'], ['f9:b1'])], 'n0>n1', 'n1>n3')
  assert.deepEqual(keys(gone), [''])
  const cut = { ...tax(['f2']), edges: tax().edges.filter((e) => e.branchId !== 'b4') }
  assert.deepEqual(keys(cut), [''])
  assert.deepEqual(problems(gone), [])
})
test('다음이 없는 갈래와 같은 곳으로 바로 가는 갈래는 문제가 아니다', () => {
  const open = flowOf([start(), scenario(1), fork('f1', '회원 유형', { b1: '일반', b2: '기업' }), scenario(3)], 'n0>n1', 'n1>f1', 'f1:b2>n3')
  assert.deepEqual(problems(open), [])
  assert.deepEqual(labels(open), ['기업'])
  assert.deepEqual(problems(twice([])), [])
})
test('만들 수 없는 흐름을 알려 준다', () => {
  assert.deepEqual(problems(flowOf([start(), scenario(1), scenario(2)], 'n0>n1')), ['n2 unreachable'])
  const forks = (a: RunFlowNode, b: RunFlowNode) => flowOf([start(), a, b], 'n0>f1', 'f1:b1>f2')
  assert.deepEqual(problems(forks(fork('f1', '가', { b1: '1' }), fork('f2', '나', { b3: '1', b4: '2' }))), ['f1 fewBranches'])
  assert.deepEqual(problems(forks(fork('f1', ' ', { b1: '1', b2: ' ' }), fork('f2', '나', { b3: '같음', b4: '같음 ' }))),
    ['f1 forkName', 'f1 branchName', 'f2 branchName'])
  assert.deepEqual(problems(forks(fork('f1', '같음', { b1: '1', b2: '2' }), fork('f2', '같음', { b3: '1', b4: '2' }))), ['f2 forkName'])
  const wide = (n: number) => {
    const ids = Array.from({ length: n }, (_, i) => `b${i + 1}`)
    return flowOf([start(), fork('f1', '지점', Object.fromEntries(ids.map((b) => [b, b]))), scenario(1, ['f1'])],
      'n0>f1', ...ids.map((b) => `f1:${b}>n1`))
  }
  assert.deepEqual(problems(wide(20)), [])
  assert.deepEqual(problems(wide(21)), ['n1 tooMany'])
})
/** 분기가 n 번 이어지고 그 사이마다 시나리오가 하나 있는 흐름. 경로는 2^n 개 */
function diamonds(n: number, basis: string[] = []): RunFlow {
  const nodes: RunFlowNode[] = [start()]
  const edges: string[] = []
  let prev = 'n0'
  for (let i = 1; i <= n; i++) {
    nodes.push(fork(`f${i}`, `분기 ${i}`, { [`a${i}`]: '가', [`b${i}`]: '나' }), scenario(i, i === n ? basis : []))
    edges.push(`${prev}>f${i}`, `f${i}:a${i}>n${i}`, `f${i}:b${i}>n${i}`)
    prev = `n${i}`
  }
  return flowOf(nodes, ...edges)
}
test('경로가 100만 개를 넘는 흐름도 바로 계산한다', () => {
  const began = performance.now()
  const all = Array.from({ length: 20 }, (_, i) => `f${i + 1}`)
  const rows = rowsOf(diamonds(20))
  assert.equal(rows.length, 20)
  assert.deepEqual(problems(diamonds(20, all)), ['n20 tooMany'])
  // 첫 시나리오와 마지막만 맡았을 때: 사이를 모두 건너뛴다
  assert.deepEqual(flowNeighbors(diamonds(20), rows, 100, new Set([100, 119])).next, [119])
  branchRows(diamonds(20), rows)
  assert.ok(performance.now() - began < 1000)
})
test('이전·다음은 화살표를 따르고 갈래가 맞는 항목끼리 이어진다', () => {
  const f = tax(['f1'], ['f1'])
  const rows = rowsOf(f) // 100 로그인, 101·102 주문 확인, 103·104 로그아웃
  const all = new Set(rows.map((r) => r.id))
  assert.deepEqual(flowNeighbors(f, rows, 100, all), { prev: [], next: [101, 102] })
  assert.deepEqual(flowNeighbors(f, rows, 101, all), { prev: [100], next: [103] })
  assert.deepEqual(flowNeighbors(f, rows, 104, all), { prev: [102], next: [] })
})
test('한 갈래의 시나리오 다음은 그 갈래의 항목이고, 한 번만 하는 시나리오에서는 모두 모인다', () => {
  const split = lanes(['f1'])
  const rows = rowsOf(split) // 1, 2, 5, 3, 4b1, 4b2
  const all = new Set(rows.map((r) => r.id))
  assert.deepEqual(name(rows, flowNeighbors(split, rows, 103, all).next), ['n4 f1:b2'])
  const once = rowsOf(lanes())
  assert.deepEqual(name(once, flowNeighbors(lanes(), once, 104, all).prev), ['n5', 'n3'])
})
test('맡지 않았거나 이번 런에서 뺀 시나리오는 건너뛴다', () => {
  const f = tax(['f1'], ['f1'])
  const rows = rowsOf(f)
  assert.deepEqual(flowNeighbors(f, rows, 100, new Set([100, 103, 104])).next, [103, 104])
  // 일반의 주문 확인만 맡지 않았으면 일반은 로그아웃으로, 기업은 주문 확인으로
  assert.deepEqual(flowNeighbors(f, rows, 100, new Set([100, 102, 103, 104])).next, [102, 103])
  const skipped = tax(['f1'], ['f1'], ['f1:b1'])
  const left = rowsOf(skipped) // 100 로그인, 101 주문 확인 기업, 102·103 로그아웃
  assert.deepEqual(flowNeighbors(skipped, left, 100, new Set(left.map((r) => r.id))).next, [101, 102])
})
test('리포트의 줄은 시나리오가 아니라 항목의 케이스로 정한다', () => {
  const f = tax(['f2'])
  const rows = rowsOf(f) // 로그인, 주문 확인 { 발행, 미발행, 해당 없음 }, 로그아웃
  assert.deepEqual(rows.map((r) => r.branchKey), ['', 'f2:b3', 'f2:b4', 'f2:', ''])
  const [member, invoice] = branchRows(f, rows)
  assert.deepEqual(member!.branches.map((b) => [b.label, name(rows, b.rowIds)]), [
    ['일반', ['n1', 'n3 f2:', 'n4']],
    ['기업', ['n1', 'n3 f2:b3', 'n3 f2:b4', 'n4']],
  ])
  assert.deepEqual(member!.outside, [])
  assert.deepEqual(invoice!.branches.map((b) => [b.label, name(rows, b.rowIds)]), [
    ['발행', ['n1', 'n3 f2:b3', 'n4']],
    ['미발행', ['n1', 'n3 f2:b4', 'n4']],
  ])
  assert.deepEqual(name(rows, invoice!.outside), ['n3 f2:'])
})
test('케이스 이름은 서버가 받는 255자를 넘지 않는다', () => {
  const nodes: RunFlowNode[] = [start()]
  const edges: string[] = []
  let prev = 'n0'
  for (let i = 1; i <= 10; i++) {
    nodes.push(fork(`f${i}`, `분기 ${i}`, { [`a${i}`]: `${i}`.padEnd(30, '가'), [`b${i}`]: '나' }))
    edges.push(`${prev}>f${i}`)
    prev = `f${i}:a${i}`
  }
  const f = flowOf([...nodes, scenario(1)], ...edges, `${prev}>n1`)
  assert.equal(nodeVariants(f, 'n1', na)[0]!.branchLabel!.length, 255)
})
test('중간이 끊기면 끊긴 첫 카드만 알린다', () => {
  const f = lanes()
  const cut = { ...f, edges: f.edges.filter((e) => e.target !== 'n1') }
  assert.deepEqual(problems(cut), ['n1 unreachable'])
})

test('갈래 순서를 바꿔도 뺀 케이스와 케이스 키가 그대로다', () => {
  // 회원 유형 { 일반 → 쿠폰 { 유, 무 }, 기업 → 세금계산서 { 발행, 미발행 } } → 3, 두 안쪽 분기로 나눈다
  const f = flowOf(
    [start(), fork('f1', '회원 유형', { b1: '일반', b2: '기업' }), fork('f2', '쿠폰', { b3: '유', b4: '무' }), fork('f3', '세금계산서', { b5: '발행', b6: '미발행' }), scenario(3, ['f2', 'f3'])],
    'n0>f1', 'f1:b1>f2', 'f1:b2>f3', 'f2:b3>n3', 'f2:b4>n3', 'f3:b5>n3', 'f3:b6>n3',
  )
  const keysOf = (x: RunFlow) => flowVariants(x, () => '없음').map((v) => v.branchKey)
  const swap = (x: RunFlow) => updateFork(x, 'f1', { branches: [{ id: 'b2', label: '기업' }, { id: 'b1', label: '일반' }] })
  assert.equal(keysOf(f).length, 4)
  assert.deepEqual(keysOf(swap(f)).sort(), keysOf(f).sort())
  const [first] = keysOf(f)
  const skipped = { ...f, nodes: f.nodes.map((n) => (n.type === 'scenario' ? { ...n, skip: [first!] } : n)) }
  assert.equal(keysOf(skipped).length, 3)
  assert.deepEqual(keysOf(swap(skipped)).sort(), keysOf(skipped).sort())
})
test('시나리오마다 케이스별로 나눈 긴 흐름도 이전·다음과 리포트를 바로 계산한다', () => {
  const base = diamonds(12)
  const f = { ...base, nodes: base.nodes.map((n) => (n.type === 'scenario'
    ? { ...n, basis: Array.from({ length: 4 }, (_, i) => `f${n.suiteId - i}`) } : n)) }
  const rows = rowsOf(f)
  assert.ok(rows.length > 150, String(rows.length))
  const all = new Set(rows.map((r) => r.id))
  const began = performance.now()
  flowNeighbors(f, rows, rows.at(-1)!.id, all)
  flowNeighbors(f, rows, rows[60]!.id, all)
  branchRows(f, rows)
  const took = performance.now() - began
  assert.ok(took < 500, `${Math.round(took)}ms`)
})
