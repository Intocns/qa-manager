import type { RunFlow, RunFlowBranch, RunFlowNode } from '../app/types/api'

const at = { x: 0, y: 0 }
export const start = (): RunFlowNode => ({ id: 'n0', type: 'start', position: at })
export const scenario = (suiteId: number, basis: string[] = [], skip: string[] = []): RunFlowNode =>
  ({ id: `n${suiteId}`, type: 'scenario', suiteId, basis, skip, position: at })
/** fork('f1', '회원 유형', { b1: '일반', b2: '기업' }) */
export const fork = (id: string, name: string, branches: Record<string, string>): RunFlowNode =>
  ({ id, type: 'fork', name, branches: Object.entries(branches).map(([b, label]): RunFlowBranch => ({ id: b, label })), position: at })
/** 화살표는 'n0>n1' 또는 갈래에서 나가면 'f1:b1>n3' */
export function flowOf(nodes: RunFlowNode[], ...edges: string[]): RunFlow {
  return {
    nodes,
    edges: edges.map((e, i) => {
      const [from, target] = e.split('>') as [string, string]
      const [source, branchId] = from.split(':') as [string, string | undefined]
      return { id: `e${i + 1}`, source, target, ...(branchId ? { branchId } : {}) }
    }),
  }
}

/** 로그인(1) → 회원 유형 { 일반 → 주문 확인(3), 기업 → 세금계산서 { 발행, 미발행 } → 3 } → 로그아웃(4) */
export const tax = (orderBasis: string[] = [], logoutBasis: string[] = [], orderSkip: string[] = []) => flowOf(
  [start(), scenario(1), fork('f1', '회원 유형', { b1: '일반', b2: '기업' }), fork('f2', '세금계산서', { b3: '발행', b4: '미발행' }),
    scenario(3, orderBasis, orderSkip), scenario(4, logoutBasis)],
  'n0>n1', 'n1>f1', 'f1:b1>n3', 'f1:b2>f2', 'f2:b3>n3', 'f2:b4>n3', 'n3>n4',
)
/** 1 → 회원 유형 { 일반 → 2 → 5, 기업 → 3 } → 4 */
export const lanes = (mergeBasis: string[] = []) => flowOf(
  [start(), scenario(1), fork('f1', '회원 유형', { b1: '일반', b2: '기업' }), scenario(2), scenario(3), scenario(4, mergeBasis), scenario(5)],
  'n0>n1', 'n1>f1', 'f1:b1>n2', 'n2>n5', 'n5>n4', 'f1:b2>n3', 'n3>n4',
)
