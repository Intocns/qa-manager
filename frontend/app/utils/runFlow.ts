import type { RunFlow, RunFlowEdge, RunFlowFork, RunFlowNode, RunFlowScenario } from '~/types/api'

/**
 * 테스트 런의 시나리오 흐름 — 분기가 있는 흐름의 계산과 편집.
 * 화면과 분리한 순수 함수. 모두 새 값을 돌려주고 받은 값은 바꾸지 않는다.
 * node --test 로 바로 돌리므로 값(value) import 를 두지 않는다.
 *
 * 흐름은 되돌아가지 않는 그래프다. 시작·시나리오에서는 화살표가 하나까지, 분기에서는 갈래마다 하나까지 나간다.
 */

/** 시나리오 하나를 나눌 수 있는 최대 케이스 수 (서버 MAX_BRANCHES 와 같은 값) */
export const MAX_VARIANTS = 20
export const FORK_NAME_MAX = 50
export const BRANCH_LABEL_MAX = 30
/** 서버가 받는 케이스 이름(갈래 이름을 이은 값) 길이 */
const VARIANT_LABEL_MAX = 255

/* ─── 그래프 ─── */

const isFork = (n: RunFlowNode | undefined): n is RunFlowFork => n?.type === 'fork'
const isScenario = (n: RunFlowNode | undefined): n is RunFlowScenario => n?.type === 'scenario'

/** 흐름 하나에서 되풀이해 쓰는 계산. 흐름은 고치지 않고 늘 새로 만들므로 흐름 값에 묶어 둔다 */
const memos = new WeakMap<RunFlow, Map<string, unknown>>()
function memo<T>(flow: RunFlow, key: string, make: () => T): T {
  const values = memos.get(flow) ?? new Map<string, unknown>()
  memos.set(flow, values)
  if (!values.has(key)) values.set(key, make())
  return values.get(key) as T
}

const nodeMap = (flow: RunFlow) => memo(flow, 'nodes', () => new Map(flow.nodes.map((n) => [n.id, n])))

/** 카드에서 나가는 화살표. 분기는 갈래 순서대로 */
const outgoing = (flow: RunFlow) => memo(flow, 'outgoing', (): (id: string) => RunFlowEdge[] => {
  const nodes = nodeMap(flow)
  const bySource = new Map<string, RunFlowEdge[]>()
  for (const e of flow.edges) {
    if (nodes.has(e.source) && nodes.has(e.target)) bySource.set(e.source, [...(bySource.get(e.source) ?? []), e])
  }
  return (id) => {
    const list = bySource.get(id) ?? []
    const node = nodes.get(id)
    return isFork(node) ? node.branches.flatMap((b) => list.filter((e) => e.branchId === b.id)) : list
  }
})

/** 시작에서 닿는 카드를 수행 순서로 — 한 갈래를 끝까지 놓은 뒤 다음 갈래, 마지막에 합류한 카드. 화살표는 늘 앞에서 뒤로 간다 */
const flowOrder = (flow: RunFlow) => memo(flow, 'order', (): string[] => {
  const out = outgoing(flow)
  const seen = new Set<string>()
  const order: string[] = []
  const visit = (id: string) => {
    if (seen.has(id)) return
    seen.add(id)
    for (const e of [...out(id)].reverse()) visit(e.target)
    order.push(id)
  }
  const begin = flow.nodes.find((n) => n.type === 'start')
  if (begin) visit(begin.id)
  return order.reverse()
})

/* ─── 갈래 조합 ─── */

/** 분기 id → 지나온 갈래 id. 그 분기를 지나지 않았으면 빈 문자열 */
type Combo = Map<string, string>
/** 분기 id 순으로 적는다 — 흐름에서 분기의 앞뒤가 바뀌어도 뺀 케이스와 담당자가 같은 케이스에 남는다 */
const comboKey = (c: Combo) => [...c].map(([fork, branch]) => `${fork}:${branch}`).sort().join('|')
const parseKey = (key: string): Combo => new Map(key === '' ? [] : key.split('|').map((x) => x.split(':') as [string, string]))

/**
 * 카드마다 forks 에 대한 갈래 조합. 경로를 늘어놓지 않고 조합의 집합만 넘기므로 경로 수와 상관없다.
 * limit 을 넘으면 더 모으지 않는다 — 조합은 뒤로 갈수록 줄지 않으므로 넘은 카드는 계속 넘는다.
 */
const combosByNode = (flow: RunFlow, forks: string[], limit = Infinity) => memo(flow, `combos ${limit} ${forks.join('|')}`, (): Map<string, Combo[]> => {
  const out = outgoing(flow)
  const order = flowOrder(flow)
  const at = new Map<string, Map<string, Combo>>()
  const empty: Combo = new Map(forks.map((f) => [f, '']))
  if (order[0]) at.set(order[0], new Map([[comboKey(empty), empty]]))
  for (const id of order) {
    for (const e of out(id)) {
      const target = at.get(e.target) ?? new Map<string, Combo>()
      for (const c of at.get(id)!.values()) {
        if (target.size > limit) break
        const next = e.branchId && forks.includes(id) ? new Map(c).set(id, e.branchId) : c
        target.set(comboKey(next), next)
      }
      at.set(e.target, target)
    }
  }
  return new Map([...at].map(([id, set]) => [id, [...set.values()]]))
})

/** 카드까지 오면서 지나온 forkId 의 갈래들. given 을 주면 그 조합과 맞는 경로만 본다 */
function branchesAt(flow: RunFlow, nodeId: string, forkId: string, given: Combo = new Map()): Set<string> {
  const combos = combosByNode(flow, [...new Set([...given.keys(), forkId])]).get(nodeId) ?? []
  return new Set(combos.filter((c) => [...given].every(([f, b]) => c.get(f) === b)).map((c) => c.get(forkId)!))
}

const forksInOrder = (flow: RunFlow) => memo(flow, 'forks', (): RunFlowFork[] => {
  const nodes = nodeMap(flow)
  return flowOrder(flow).map((id) => nodes.get(id)).filter(isFork)
})

/** 기준으로 고를 수 있는 분기 id, 흐름 순서 — 갈래가 둘 이상 이 카드로 모이는 분기 */
export function basisOptions(flow: RunFlow, nodeId: string): string[] {
  return forksInOrder(flow)
    .filter((f) => [...branchesAt(flow, nodeId, f.id)].filter((b) => b !== '').length >= 2)
    .map((f) => f.id)
}

/* ─── 나뉜 항목 ─── */

export interface FlowVariant { nodeId: string; suiteId: number; branchKey: string; branchLabel: string | null }

/** 카드 하나의 나뉜 항목 — 이번 런에서 뺀 것도 포함. 최대 수를 넘으면 하나 더까지만 돌려준다 */
export function nodeVariants(flow: RunFlow, nodeId: string, naLabel: (fork: string) => string): FlowVariant[] {
  const node = nodeMap(flow).get(nodeId)
  if (!isScenario(node)) return []
  const forks = forksInOrder(flow)
  // 기준으로 골라 둔 분기가 지워졌거나 더는 갈리지 않으면 무시한다
  const options = node.basis.length > 0 ? basisOptions(flow, nodeId).filter((id) => node.basis.includes(id)) : []
  /** 모든 경로가 같은 갈래를 지나는 분기 — 나누지 않아도 케이스 이름에 넣는다 */
  const fixed = new Map<string, string>()
  for (const f of forks) {
    const [only, ...more] = branchesAt(flow, nodeId, f.id)
    if (only && more.length === 0) fixed.set(f.id, only)
  }
  const rank = (forkId: string, branch: string) => {
    const i = forks.find((f) => f.id === forkId)!.branches.findIndex((b) => b.id === branch)
    return i < 0 ? Infinity : i // 해당 없음은 맨 뒤
  }
  const combos = combosByNode(flow, options, MAX_VARIANTS).get(nodeId) ?? [new Map()]
  return [...combos]
    .sort((a, b) => {
      const differs = options.find((f) => a.get(f) !== b.get(f))
      return differs == null ? 0 : rank(differs, a.get(differs)!) < rank(differs, b.get(differs)!) ? -1 : 1
    })
    .map((c) => {
      const label = forks.flatMap((f) => {
        const branch = c.get(f.id) ?? fixed.get(f.id)
        if (branch == null) return []
        return [branch === '' ? naLabel(f.name.trim()) : f.branches.find((b) => b.id === branch)!.label.trim()]
      }).join(' · ')
      return { nodeId, suiteId: node.suiteId, branchKey: comboKey(c), branchLabel: label.slice(0, VARIANT_LABEL_MAX) || null }
    })
}

/** 나뉜 항목 중 이번 런에서 할 것. 나뉘지 않은 시나리오는 뺄 수 없다 */
function activeVariants(flow: RunFlow, nodeId: string, naLabel: (fork: string) => string): FlowVariant[] {
  const node = nodeMap(flow).get(nodeId)
  return nodeVariants(flow, nodeId, naLabel)
    .filter((v) => v.branchKey === '' || !(isScenario(node) && node.skip.includes(v.branchKey)))
}

/** 런에 넣을 항목, 수행 순서 */
export function flowVariants(flow: RunFlow, naLabel: (fork: string) => string): FlowVariant[] {
  return flowOrder(flow).flatMap((id) => activeVariants(flow, id, naLabel))
}

/* ─── 만들 수 없는 흐름 ─── */

export type FlowProblemKind = 'unreachable' | 'fewBranches' | 'branchName' | 'forkName' | 'tooMany' | 'allSkipped'
export interface FlowProblem { nodeId: string; kind: FlowProblemKind }

export function flowProblems(flow: RunFlow): FlowProblem[] {
  const reached = new Set(flowOrder(flow))
  const out: FlowProblem[] = []
  const names = new Set<string>()
  const none = () => ''
  for (const n of flow.nodes) {
    const add = (kind: FlowProblemKind) => out.push({ nodeId: n.id, kind })
    // 끊긴 묶음은 첫 카드만 이으면 되므로 그 카드만 알린다
    if (!reached.has(n.id) && !flow.edges.some((e) => e.target === n.id)) add('unreachable')
    if (isFork(n)) {
      const name = n.name.trim()
      if (!name || name.length > FORK_NAME_MAX || names.has(name)) add('forkName')
      names.add(name)
      if (n.branches.length < 2) add('fewBranches')
      const labels = n.branches.map((b) => b.label.trim())
      if (labels.some((l) => !l || l.length > BRANCH_LABEL_MAX) || new Set(labels).size < labels.length) add('branchName')
    } else if (isScenario(n) && reached.has(n.id)) {
      if (nodeVariants(flow, n.id, none).length > MAX_VARIANTS) add('tooMany')
      else if (activeVariants(flow, n.id, none).length === 0) add('allSkipped')
    }
  }
  return out
}

/* ─── 만들어진 런 ─── */

/** 런 시나리오 하나가 흐름의 어디에 있는지 */
export interface FlowRow { id: number; flowNode?: string | null; branchKey?: string | null }

const rowKey = (nodeId?: string | null, branchKey?: string | null) => `${nodeId ?? ''}/${branchKey ?? ''}`

/** 분기 id → 가능한 갈래들. 없는 분기는 지나지 않은 것(빈 문자열)이다 */
type Passed = Map<string, Set<string>>
const NOT_PASSED = new Set([''])
const fits = (passed: Passed, key: Combo) => [...key].every(([f, b]) => (passed.get(f) ?? NOT_PASSED).has(b))
function merge(a: Passed | undefined, b: Passed): Passed {
  if (!a) return b
  const out: Passed = new Map()
  for (const f of new Set([...a.keys(), ...b.keys()])) out.set(f, new Set([...(a.get(f) ?? NOT_PASSED), ...(b.get(f) ?? NOT_PASSED)]))
  return out
}

/** 시나리오 카드의 나뉜 항목들을 조합으로. 분기와 시작은 비어 있다 */
const variantKeys = (flow: RunFlow, nodeId: string) => memo(flow, `variants ${nodeId}`, () =>
  nodeVariants(flow, nodeId, () => '').map((v) => ({ branchKey: v.branchKey, key: parseKey(v.branchKey) })))

/** 이 항목 다음에 할 항목들. allowed 밖이거나 이번 런에서 뺀 항목은 건너뛰고 그 다음을 찾는다 */
function nextRows(flow: RunFlow, rows: Map<string, FlowRow>, from: FlowRow, allowed: Set<number>): Set<number> {
  const out = outgoing(flow)
  const order = flowOrder(flow)
  const begin = order.indexOf(from.flowNode ?? '')
  if (begin < 0) return new Set()
  const given = parseKey(from.branchKey ?? '')
  const passed: Passed = new Map()
  for (const f of forksInOrder(flow)) {
    if (order.indexOf(f.id) < begin) passed.set(f.id, branchesAt(flow, order[begin]!, f.id, given))
  }
  const found = new Set<number>()
  /** 카드마다 그곳에 닿은 상태. 앞에서 뒤로만 가므로 한 번씩 본다 */
  const at = new Map<string, Passed>([[order[begin]!, passed]])
  for (const id of order.slice(begin)) {
    const here = at.get(id)
    if (!here) continue
    let on: Passed | undefined = here
    if (id !== from.flowNode) {
      on = undefined
      const variants = variantKeys(flow, id)
      if (variants.length === 0) on = here // 분기
      for (const v of variants) {
        if (!fits(here, v.key)) continue
        const row = rows.get(rowKey(id, v.branchKey))
        if (row && allowed.has(row.id)) found.add(row.id)
        else on = merge(on, new Map([...here, ...[...v.key].map(([f, b]): [string, Set<string>] => [f, new Set([b])])]))
      }
    }
    if (!on) continue
    for (const e of out(id)) {
      at.set(e.target, merge(at.get(e.target), e.branchId ? new Map(on).set(id, new Set([e.branchId])) : on))
    }
  }
  return found
}

/** 흐름에서 이어지는 앞뒤 항목. 갈래가 서로 맞는 것만 잇는다 (일반 → 일반) */
export function flowNeighbors(flow: RunFlow, rows: FlowRow[], rowId: number, allowed: Set<number>): { prev: number[]; next: number[] } {
  const row = rows.find((r) => r.id === rowId)
  if (!row) return { prev: [], next: [] }
  const byKey = new Map(rows.map((r) => [rowKey(r.flowNode, r.branchKey), r]))
  const withSelf = new Set([...allowed, rowId])
  const next = nextRows(flow, byKey, row, allowed)
  const order = flowOrder(flow)
  const before = new Set<string | null | undefined>(order.slice(0, Math.max(order.indexOf(row.flowNode ?? ''), 0)))
  return {
    prev: rows.filter((r) => before.has(r.flowNode) && allowed.has(r.id) && nextRows(flow, byKey, r, withSelf).has(rowId)).map((r) => r.id),
    next: rows.filter((r) => next.has(r.id)).map((r) => r.id),
  }
}

export interface BranchRows {
  forkId: string
  name: string
  branches: { id: string; label: string; rowIds: number[] }[]
  /** 어느 갈래도 지나지 않는 항목 */
  outside: number[]
}

/** 리포트의 케이스별 결과 — 항목의 갈래 조합과 맞으면서 그 갈래도 지나는 경로가 있으면 그 줄에 넣는다 */
export function branchRows(flow: RunFlow, rows: FlowRow[]): BranchRows[] {
  const out = outgoing(flow)
  const order = flowOrder(flow)
  /** 카드 id → 뒤에 이어지는 카드들 */
  const after = new Map<string, Set<string>>()
  for (const id of [...order].reverse()) after.set(id, new Set(out(id).flatMap((e) => [e.target, ...after.get(e.target)!])))
  const placed = rows.filter((r) => r.flowNode != null && after.has(r.flowNode))
  return forksInOrder(flow).map((f) => {
    const passes = new Map(placed.map((r) => [r.id, after.get(r.flowNode!)!.has(f.id)
      ? new Set(f.branches.map((b) => b.id))
      : branchesAt(flow, r.flowNode!, f.id, parseKey(r.branchKey ?? ''))]))
    return {
      forkId: f.id,
      name: f.name,
      branches: f.branches.map((b) => ({ ...b, rowIds: placed.filter((r) => passes.get(r.id)!.has(b.id)).map((r) => r.id) })),
      outside: placed.filter((r) => !f.branches.some((b) => passes.get(r.id)!.has(b.id))).map((r) => r.id),
    }
  })
}

/* ─── 편집 ─── */

/** 화살표가 나가는 자리 — 분기는 갈래마다 하나씩이다 */
export interface FlowPort { nodeId: string; branchId?: string }
/** 새 분기와 갈래의 이름. n 은 1부터 */
export interface ForkNames { fork: (n: number) => string; branch: (n: number) => string }

const ORIGIN = { x: 0, y: 0 }
const sameId = (a?: string, b?: string) => (a ?? '') === (b ?? '')
const nextOf = (flow: RunFlow, from: FlowPort) =>
  flow.edges.find((e) => e.source === from.nodeId && sameId(e.branchId, from.branchId))?.target

/** 흐름에서 쓰지 않은 가장 작은 번호의 id. count 개를 한꺼번에 낸다 */
function freeIds(used: string[], prefix: string, count: number): string[] {
  const taken = new Set(used)
  const out: string[] = []
  for (let i = 1; out.length < count; i++) if (!taken.has(`${prefix}${i}`)) out.push(`${prefix}${i}`)
  return out
}
const freeNodeId = (flow: RunFlow, prefix: 'n' | 'f') => freeIds(flow.nodes.map((n) => n.id), prefix, 1)[0]!
const freeBranchIds = (flow: RunFlow, count: number) =>
  freeIds(flow.nodes.flatMap((n) => (isFork(n) ? n.branches.map((b) => b.id) : [])), 'b', count)

/** 겹치지 않는 이름. start 번부터 찾는다 */
function freeName(used: string[], make: (n: number) => string, start: number): string {
  let n = start
  while (used.some((u) => u.trim() === make(n))) n++
  return make(n)
}

/** 자리에서 나가는 화살표를 to 로 바꾼다. null 이면 지운다 */
function link(flow: RunFlow, from: FlowPort, to: string | null | undefined): RunFlow {
  const edges = flow.edges.filter((e) => !(e.source === from.nodeId && sameId(e.branchId, from.branchId)))
  if (to != null) {
    edges.push({
      id: freeIds(edges.map((e) => e.id), 'e', 1)[0]!,
      source: from.nodeId,
      target: to,
      ...(from.branchId ? { branchId: from.branchId } : {}),
    })
  }
  return { ...flow, edges }
}

/** from 에서 화살표를 따라 to 에 닿는지 */
function reaches(flow: RunFlow, from: string, to: string): boolean {
  const seen = new Set<string>()
  const stack = [from]
  while (stack.length > 0) {
    const id = stack.pop()!
    if (id === to) return true
    if (seen.has(id)) continue
    seen.add(id)
    for (const e of flow.edges) if (e.source === id) stack.push(e.target)
  }
  return false
}

/** from 카드에서 to 카드로 이을 수 있는지 — 시작으로 가거나 되돌아가는 연결은 안 된다 */
function canLink(flow: RunFlow, fromId: string, to: string): boolean {
  const target = flow.nodes.find((n) => n.id === to)
  return target != null && target.type !== 'start' && !reaches(flow, to, fromId)
}

/** from 카드의 다음으로 고를 수 있는 카드 id */
export const linkTargets = (flow: RunFlow, fromId: string) => flow.nodes.filter((n) => canLink(flow, fromId, n.id)).map((n) => n.id)

export function chainFlow(suiteIds: number[]): RunFlow {
  const ids = ['n0', ...suiteIds.map((_, i) => `n${i + 1}`)]
  return {
    nodes: [
      { id: 'n0', type: 'start', position: ORIGIN },
      ...suiteIds.map((suiteId, i): RunFlowNode => ({ id: ids[i + 1]!, type: 'scenario', suiteId, basis: [], skip: [], position: ORIGIN })),
    ],
    edges: suiteIds.map((_, i) => ({ id: `e${i + 1}`, source: ids[i]!, target: ids[i + 1]! })),
  }
}

export const hasFork = (flow: RunFlow) => flow.nodes.some(isFork)

/** 「다음」을 바꾼다. null 은 여기서 끝. 이을 수 없으면 null 을 돌려준다 */
export function setNext(flow: RunFlow, from: FlowPort, to: string | null): RunFlow | null {
  if (to != null && !canLink(flow, from.nodeId, to)) return null
  return nextOf(flow, from) === (to ?? undefined) ? flow : link(flow, from, to)
}

/** 분기에 갈래를 하나 더한다 */
export function addBranch(flow: RunFlow, forkId: string, names: ForkNames, to?: string): RunFlow {
  const [id] = freeBranchIds(flow, 1)
  const nodes = flow.nodes.map((n) => (n.id === forkId && isFork(n)
    ? { ...n, branches: [...n.branches, { id: id!, label: freeName(n.branches.map((b) => b.label), names.branch, n.branches.length + 1) }] }
    : n))
  return link({ ...flow, nodes }, { nodeId: forkId, branchId: id }, to)
}

/** 자리와 그 다음 사이에 분기를 끼운다. 두 갈래 모두 원래 다음으로 이어진다 */
export function addForkAfter(flow: RunFlow, from: FlowPort, names: ForkNames): RunFlow {
  const next = nextOf(flow, from)
  const id = freeNodeId(flow, 'f')
  const [a, b] = freeBranchIds(flow, 2)
  const forks = flow.nodes.filter(isFork)
  const source = flow.nodes.find((n) => n.id === from.nodeId)!.position
  const target = flow.nodes.find((n) => n.id === next)?.position
  const x = source.x + COLUMN
  // 자리가 모자라면 다음 카드부터 오른쪽으로 민다
  const shift = target ? Math.max(0, x + COLUMN - target.x) : 0
  const nodes = flow.nodes.map((n) => (target && n.id !== from.nodeId && n.position.x >= target.x ? { ...n, position: { ...n.position, x: n.position.x + shift } } : n))
  const fork: RunFlowFork = {
    id,
    type: 'fork',
    name: freeName(forks.map((f) => f.name), names.fork, forks.length + 1),
    branches: [{ id: a!, label: names.branch(1) }, { id: b!, label: names.branch(2) }],
    position: { x, y: source.y },
  }
  let out = link({ ...flow, nodes: [...nodes, fork] }, from, id)
  for (const branchId of [a!, b!]) out = link(out, { nodeId: id, branchId }, next)
  return out
}

/**
 * 화살표를 그린다. 다음이 이미 있는 시나리오·시작에서 하나 더 이으면 분기를 끼우고,
 * 다음이 이미 분기면 그 분기에 갈래를 더한다. 갈래에서 이으면 그 갈래의 다음을 바꾼다. 이을 수 없으면 null.
 */
export function connect(flow: RunFlow, from: FlowPort, to: string, names: ForkNames): RunFlow | null {
  if (!canLink(flow, from.nodeId, to)) return null
  const current = nextOf(flow, from)
  if (from.branchId || current == null || current === to) return setNext(flow, from, to)
  if (isFork(nodeMap(flow).get(current))) return canLink(flow, current, to) ? addBranch(flow, current, names, to) : null
  const forked = addForkAfter(flow, from, names)
  const fork = nodeMap(forked).get(nextOf(forked, from)!) as RunFlowFork
  return link(forked, { nodeId: fork.id, branchId: fork.branches[1]!.id }, to)
}

/** 뺀 케이스 목록에서 사라진 갈래가 든 조합을 지운다 */
function dropSkips(flow: RunFlow, gone: (forkId: string, branchId: string) => boolean): RunFlow {
  return {
    ...flow,
    nodes: flow.nodes.map((n) => (isScenario(n) && n.skip.length > 0
      ? { ...n, skip: n.skip.filter((key) => ![...parseKey(key)].some(([f, b]) => gone(f, b))) }
      : n)),
  }
}

/** 분기의 이름과 갈래를 바꾼다. 없어진 갈래의 화살표도 지운다 */
export function updateFork(flow: RunFlow, forkId: string, patch: { name?: string; branches?: RunFlowFork['branches'] }): RunFlow {
  const nodes = flow.nodes.map((n) => (n.id === forkId && isFork(n) ? { ...n, ...patch } : n))
  if (!patch.branches) return { ...flow, nodes }
  const left = new Set(patch.branches.map((b) => b.id))
  const edges = flow.edges.filter((e) => e.source !== forkId || left.has(e.branchId ?? ''))
  return dropSkips({ nodes, edges }, (f, b) => f === forkId && b !== '' && !left.has(b))
}

/** 카드를 빼고 들어오던 화살표를 next 로 잇는다 */
function removeNode(flow: RunFlow, id: string, next: string | undefined): RunFlow {
  return {
    nodes: flow.nodes.filter((n) => n.id !== id),
    edges: flow.edges
      .filter((e) => e.source !== id && (e.target !== id || next != null))
      .map((e) => (e.target === id ? { ...e, target: next! } : e)),
  }
}

/** 분기를 없애고 첫 갈래만 잇는다 */
export function removeFork(flow: RunFlow, forkId: string): RunFlow {
  const fork = nodeMap(flow).get(forkId)
  if (!isFork(fork)) return flow
  const first = fork.branches[0]
  const out = dropSkips(removeNode(flow, forkId, first && nextOf(flow, { nodeId: forkId, branchId: first.id })), (f) => f === forkId)
  return { ...out, nodes: out.nodes.map((n) => (isScenario(n) ? { ...n, basis: n.basis.filter((f) => f !== forkId) } : n)) }
}

const scenarioOf = (flow: RunFlow | null, suiteId: number) =>
  flow?.nodes.find((n): n is RunFlowScenario => isScenario(n) && n.suiteId === suiteId)

/** 시나리오를 빼고 앞 카드들을 그 다음으로 잇는다. 갈래는 비어도 남는다 */
export function removeScenario(flow: RunFlow, suiteId: number): RunFlow {
  const node = scenarioOf(flow, suiteId)
  return node ? removeNode(flow, node.id, nextOf(flow, { nodeId: node.id })) : flow
}

/** 카드와 화살표가 같은지 — 이름·위치·나누기 설정은 보지 않는다 */
function sameShape(a: RunFlow, b: RunFlow): boolean {
  const shape = (f: RunFlow) => [
    ...f.nodes.flatMap((n) => [n.id, ...(isFork(n) ? n.branches.map((x) => `${n.id}:${x.id}`) : [])]),
    ...f.edges.map((e) => `${e.source}:${e.branchId ?? ''}>${e.target}`),
  ].sort().join()
  return shape(a) === shape(b)
}

/**
 * 시나리오를 다시 넣는다. before(빼기 직전의 흐름)에서 지금 빠져 있는 시나리오만 뺀 모양이면 그 흐름의 제자리로 돌아간다.
 * 다른 곳을 고쳤어도 앞뒤 연결이 그대로면 제자리로, 아니면 이어지지 않은 카드로 놓는다.
 */
export function restoreScenario(flow: RunFlow, suiteId: number, before: RunFlow | null): RunFlow {
  if (scenarioOf(flow, suiteId)) return flow
  const old = scenarioOf(before, suiteId)
  const nodes = nodeMap(flow)
  if (before && old) {
    const missing = before.nodes.filter((n): n is RunFlowScenario => isScenario(n) && n.suiteId !== suiteId && !nodes.has(n.id))
    const target = missing.reduce((f, n) => removeScenario(f, n.suiteId), before)
    if (sameShape(removeScenario(target, suiteId), flow)) return { ...target, nodes: target.nodes.map((n) => nodes.get(n.id) ?? n) }
  }
  const id = old && !nodes.has(old.id) ? old.id : freeNodeId(flow, 'n')
  const bottom = Math.max(0, ...flow.nodes.map((n) => n.position.y + CARD_HEIGHT + ROW_GAP))
  const added: RunFlow = {
    ...flow,
    nodes: [...flow.nodes, old ? { ...old, id } : { id, type: 'scenario', suiteId, basis: [], skip: [], position: { x: 0, y: bottom } }],
  }
  if (!old || !before) return added
  // 제자리로 돌아갈 수 없으면 나누기 설정은 비운다 — 같은 id 의 새 분기를 기준으로 삼지 않게
  const loose: RunFlow = { ...added, nodes: added.nodes.map((n) => (n.id === id && isScenario(n) ? { ...n, basis: [], skip: [] } : n)) }
  const next = nextOf(before, { nodeId: old.id })
  const ports = before.edges.filter((e) => e.target === old.id).map((e): FlowPort => ({ nodeId: e.source, branchId: e.branchId }))
  const alive = (p: FlowPort) => {
    const n = nodes.get(p.nodeId)
    return n != null && (!isFork(n) || n.branches.some((b) => b.id === p.branchId))
  }
  const intact = ports.length > 0 && (next == null || nodes.has(next)) && ports.every((p) => alive(p) && nextOf(flow, p) === next)
  if (!intact) return loose
  return ports.reduce((f, p) => link(f, p, id), link(added, { nodeId: id }, next))
}

/**
 * 이전 런의 흐름으로 새 런의 흐름을 만든다.
 * keep: 이번에 다시 할 런 시나리오 id, suites: 지금 있는 시나리오 id.
 * 다시 할 것이 없거나 지워진 시나리오는 빼고, 일부 케이스만 다시 하면 나머지 케이스를 뺀 것으로 표시한다.
 */
export function restoreFlow(flow: RunFlow, rows: (FlowRow & { suiteId: number | null })[], keep: Set<number>, suites: Set<number>): RunFlow {
  let out = flow
  for (const node of flow.nodes.filter(isScenario)) {
    const mine = rows.filter((r) => r.flowNode === node.id)
    const suiteId = mine.find((r) => r.suiteId != null)?.suiteId
    if (suiteId == null || !suites.has(suiteId) || !mine.some((r) => keep.has(r.id))) {
      out = removeScenario(out, node.suiteId)
      continue
    }
    const left = mine.filter((r) => !keep.has(r.id)).map((r) => r.branchKey ?? '').filter((k) => k !== '')
    out = { ...out, nodes: out.nodes.map((n) => (n.id === node.id ? { ...node, suiteId, skip: [...new Set([...node.skip, ...left])] } : n)) }
  }
  return out
}

/* ─── 자동 정렬 ─── */

/** 손으로 옮긴 카드가 없는 흐름 — 위치가 모두 비어 있고, 캔버스가 카드 높이를 재서 놓는다 */
export const isAutoLayout = (flow: RunFlow) => flow.nodes.every((n) => n.position.x === 0 && n.position.y === 0)
export const clearLayout = (flow: RunFlow): RunFlow => ({ ...flow, nodes: flow.nodes.map((n) => ({ ...n, position: ORIGIN })) })
/** 고친 흐름이 자동 배치를 이어 가게 한다 */
export const keepLayout = (before: RunFlow, next: RunFlow) => (isAutoLayout(before) ? clearLayout(next) : next)

const COLUMN = 288
/** 시작 알약은 카드보다 좁아 첫 카드 쪽으로 당긴다 */
const START_X = 144
const ROW_GAP = 32
const CARD_HEIGHT = 96

/**
 * 왼쪽에서 오른쪽으로 놓는다 — 열은 시작에서 가장 먼 걸음 수, 세로 자리는 앞 카드 가운데를 따른다.
 * heights: 화면에서 잰 카드 높이. 없으면 기본 높이로 본다.
 */
export function autoLayout(flow: RunFlow, heights: Map<string, number> = new Map()): RunFlow {
  const height = (id: string) => heights.get(id) ?? CARD_HEIGHT
  const nodes = nodeMap(flow)
  const incoming = (id: string) => flow.edges.filter((e) => e.target === id && nodes.has(e.source))
  const depths = new Map<string, number>()
  const depth = (id: string): number => {
    if (!depths.has(id)) depths.set(id, Math.max(0, ...incoming(id).map((e) => depth(e.source) + 1)))
    return depths.get(id)!
  }
  const center = new Map<string, number>()
  const wanted = (id: string) => {
    const from = incoming(id).filter((e) => center.has(e.source)).map((e) => {
      const source = nodes.get(e.source)
      if (!isFork(source)) return center.get(e.source)!
      const i = source.branches.findIndex((b) => b.id === e.branchId)
      return center.get(e.source)! + (i - (source.branches.length - 1) / 2) * (CARD_HEIGHT + ROW_GAP)
    })
    return from.length === 0 ? 0 : from.reduce((a, b) => a + b, 0) / from.length
  }
  /** 한 무리를 열마다 놓는다 */
  const place = (ids: string[]) => {
    for (const d of [...new Set(ids.map(depth))].sort((a, b) => a - b)) {
      const column = ids.filter((id) => depth(id) === d).map((id) => ({ id, want: wanted(id) })).sort((a, b) => a.want - b.want)
      let bottom = -Infinity
      let moved = 0
      const tops = column.map(({ id, want }) => {
        const top = Math.max(want - height(id) / 2, bottom + ROW_GAP)
        moved += top + height(id) / 2 - want
        bottom = top + height(id)
        return top
      })
      column.forEach(({ id }, i) => center.set(id, tops[i]! - moved / column.length + height(id) / 2))
    }
  }
  const top = (id: string) => center.get(id)! - height(id) / 2
  const order = flowOrder(flow)
  place(order)
  // 이어지지 않은 카드는 흐름 아래에 따로 놓는다
  const reached = new Set(order)
  const loose = flow.nodes.map((n) => n.id).filter((id) => !reached.has(id))
  place(loose)
  if (loose.length > 0 && order.length > 0) {
    const shift = Math.max(...order.map((id) => top(id) + height(id))) + ROW_GAP * 2 - Math.min(...loose.map(top))
    for (const id of loose) center.set(id, center.get(id)! + shift)
  }
  return { ...flow, nodes: flow.nodes.map((n) => ({ ...n, position: { x: n.type === 'start' ? START_X : depth(n.id) * COLUMN, y: Math.round(top(n.id)) } })) }
}
