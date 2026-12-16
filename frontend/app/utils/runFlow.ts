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

/* ─── 그래프 ─── */

const isFork = (n: RunFlowNode | undefined): n is RunFlowFork => n?.type === 'fork'
const isScenario = (n: RunFlowNode | undefined): n is RunFlowScenario => n?.type === 'scenario'
const nodeMap = (flow: RunFlow) => new Map(flow.nodes.map((n) => [n.id, n]))

/** 카드에서 나가는 화살표. 분기는 갈래 순서대로 */
function outgoing(flow: RunFlow): (id: string) => RunFlowEdge[] {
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
}

/** 시작에서 닿는 카드를 수행 순서로 — 한 갈래를 끝까지 놓은 뒤 다음 갈래, 마지막에 합류한 카드. 화살표는 늘 앞에서 뒤로 간다 */
function flowOrder(flow: RunFlow): string[] {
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
}

/* ─── 갈래 조합 ─── */

/** 분기 id → 지나온 갈래 id. 그 분기를 지나지 않았으면 빈 문자열 */
type Combo = Map<string, string>
const comboKey = (c: Combo) => [...c].map(([fork, branch]) => `${fork}:${branch}`).join('|')
const parseKey = (key: string): Combo => new Map(key === '' ? [] : key.split('|').map((x) => x.split(':') as [string, string]))

/**
 * 카드마다 forks 에 대한 갈래 조합. 경로를 늘어놓지 않고 조합의 집합만 넘기므로 경로 수와 상관없다.
 * limit 을 넘으면 더 모으지 않는다 — 조합은 뒤로 갈수록 줄지 않으므로 넘은 카드는 계속 넘는다.
 */
function combosByNode(flow: RunFlow, forks: string[], limit = Infinity): Map<string, Combo[]> {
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
}

/** 카드까지 오면서 지나온 forkId 의 갈래들. given 을 주면 그 조합과 맞는 경로만 본다 */
function branchesAt(flow: RunFlow, nodeId: string, forkId: string, given: Combo = new Map()): Set<string> {
  const combos = combosByNode(flow, [...new Set([...given.keys(), forkId])]).get(nodeId) ?? []
  return new Set(combos.filter((c) => [...given].every(([f, b]) => c.get(f) === b)).map((c) => c.get(forkId)!))
}

function forksInOrder(flow: RunFlow): RunFlowFork[] {
  const nodes = nodeMap(flow)
  return flowOrder(flow).map((id) => nodes.get(id)).filter(isFork)
}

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
  return combos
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
      return { nodeId, suiteId: node.suiteId, branchKey: comboKey(c), branchLabel: label || null }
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
    if (!reached.has(n.id)) add('unreachable')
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

/** 이 항목 다음에 할 항목들. allowed 밖이거나 이번 런에서 뺀 항목은 건너뛰고 그 다음을 찾는다 */
function nextRows(flow: RunFlow, rows: FlowRow[], from: FlowRow, allowed: Set<number>): number[] {
  const out = outgoing(flow)
  const order = flowOrder(flow)
  const begin = order.indexOf(from.flowNode ?? '')
  if (begin < 0) return []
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
      const variants = nodeVariants(flow, id, () => '')
      if (variants.length === 0) on = here // 분기
      for (const v of variants) {
        const key = parseKey(v.branchKey)
        if (!fits(here, key)) continue
        const row = rows.find((r) => r.flowNode === id && (r.branchKey ?? '') === v.branchKey)
        if (row && allowed.has(row.id)) found.add(row.id)
        else on = merge(on, new Map([...here, ...[...key].map(([f, b]): [string, Set<string>] => [f, new Set([b])])]))
      }
    }
    if (!on) continue
    for (const e of out(id)) {
      at.set(e.target, merge(at.get(e.target), e.branchId ? new Map(on).set(id, new Set([e.branchId])) : on))
    }
  }
  return rows.filter((r) => found.has(r.id)).map((r) => r.id)
}

/** 흐름에서 이어지는 앞뒤 항목. 갈래가 서로 맞는 것만 잇는다 (일반 → 일반) */
export function flowNeighbors(flow: RunFlow, rows: FlowRow[], rowId: number, allowed: Set<number>): { prev: number[]; next: number[] } {
  const row = rows.find((r) => r.id === rowId)
  if (!row) return { prev: [], next: [] }
  const withSelf = new Set([...allowed, rowId])
  return {
    prev: rows.filter((r) => r.id !== rowId && allowed.has(r.id) && nextRows(flow, rows, r, withSelf).includes(rowId)).map((r) => r.id),
    next: nextRows(flow, rows, row, allowed),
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
