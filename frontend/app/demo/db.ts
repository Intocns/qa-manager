import { useNuxtApp } from '#app'
import type {
  AssigneeSummary,
  Me,
  Member,
  Notification,
  Project,
  ProjectUpdate,
  QaComment,
  QaItem,
  TestFlowSummary,
  TestRun,
  TestRunDetail,
  TestRunStats,
  TestRunSuite,
} from '~/types/api'
import { itemStats, platformKeysOf, platformOf, platformStats } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'
import type {
  DemoComment,
  DemoMember,
  DemoNotification,
  DemoProject,
  DemoQa,
  DemoState,
  DemoTestFlow,
  DemoTestRun,
  DemoTestRunSuite,
  DemoUpdate,
} from './types'
import { createSeed } from './seed'

// v14: 회원 유형으로 갈라지는 런 시드
// v12: 런 시나리오 담당자(정)를 OS별로. (v11: 스위트 기본 OS 시드)
// v9: 플로우 노드 참고 이미지 시드. (v8: 실행 항목 플랫폼, v7: 테스트 케이스 관리 시드)
// (v6: 계정 권한(accountRole) 추가, v5: 시드 다국어화(ko/en), v4: OTP 체험 계정(hanboan) 추가, v3: 다중 GitHub repo + 알림센터 시드)
const LS_KEY = 'qa-demo-state-v14'

/** 호출 시점에 i18n 에 lazy 접근. nuxt 컨텍스트 밖(테스트 등)에서는 한국어 폴백. */
function tr(key: string, fallback: string): string {
  try {
    const { $i18n } = useNuxtApp() as any
    if ($i18n?.t) return $i18n.t(key)
  } catch { /* nuxt 컨텍스트 밖 */ }
  return fallback
}

/**
 * 데모용 인메모리 + localStorage 백엔드.
 * - 상태 전체를 직렬화해 localStorage 에 저장하므로 새로고침/재방문에도 변경이 유지된다.
 * - 브라우저(localStorage)별로 격리되므로 다른 방문자/서버에는 절대 반영되지 않는다.
 * - 클라이언트에서만 인스턴스화된다(getDemoDb).
 */
export class DemoDb {
  state: DemoState

  constructor() {
    this.state = this.load()
  }

  private load(): DemoState {
    try {
      const raw = localStorage.getItem(LS_KEY)
      if (raw) return JSON.parse(raw) as DemoState
    } catch {
      /* 파싱 실패 시 시드로 폴백 */
    }
    const seed = createSeed()
    this.persist(seed)
    return seed
  }

  private persist(state: DemoState) {
    try {
      localStorage.setItem(LS_KEY, JSON.stringify(state))
    } catch {
      /* 용량 초과 등 — 데모이므로 무시 */
    }
  }

  save() {
    this.persist(this.state)
  }

  /** 시드 상태로 초기화. 로그인 사용자는 유지하지 않는다(완전 초기화). */
  reset() {
    this.state = createSeed()
    this.save()
  }

  nextId(): number {
    this.state.seq += 1
    return this.state.seq
  }

  nowIso(): string {
    // 데모 표시는 로컬 기준이면 충분. ISO 문자열로 저장(백엔드 Jackson 과 동일 포맷).
    return new Date().toISOString()
  }

  /* ─────────────── 조회 헬퍼 ─────────────── */
  member(id: number | null): DemoMember | undefined {
    if (id == null) return undefined
    return this.state.members.find((m) => m.id === id)
  }

  currentMember(): DemoMember | undefined {
    return this.member(this.state.currentUserId)
  }

  /* ─────────────── DTO 변환 ─────────────── */
  assigneeSummary(id: number | null): AssigneeSummary | null {
    const m = this.member(id)
    if (!m) return null
    return { id: m.id, name: m.name, avatarUrl: m.avatarUrl }
  }

  meDto(m: DemoMember): Me {
    return { id: m.id, username: m.username, name: m.name, role: m.role, accountRole: m.accountRole, avatarUrl: m.avatarUrl }
  }

  memberDto(m: DemoMember): Member {
    return {
      id: m.id,
      username: m.username,
      name: m.name,
      email: m.email,
      role: m.role,
      accountRole: m.accountRole,
      avatarUrl: m.avatarUrl,
      teamsLinked: false,
      teamsNotifyEnabled: true,
    }
  }

  projectDto(p: DemoProject): Project {
    const uid = this.state.currentUserId
    return {
      id: p.id,
      name: p.name,
      description: p.description,
      status: p.status,
      pinned: uid != null && p.pinnedBy.includes(uid),
      createdAt: p.createdAt,
      updatedAt: p.updatedAt,
      // 구버전 localStorage 상태(단일 repo 필드)엔 배열이 없으므로 빈 배열로 폴백.
      githubRepos: p.githubRepos ?? [],
    }
  }

  notificationDto(n: DemoNotification): Notification {
    const project = n.projectId != null ? this.state.projects.find((p) => p.id === n.projectId) : undefined
    const actor = n.actorId != null ? this.state.members.find((m) => m.id === n.actorId) : undefined
    return {
      id: n.id,
      type: n.type,
      title: n.title,
      message: n.message,
      projectId: n.projectId,
      projectName: project?.name ?? null,
      qaItemId: n.qaItemId,
      testRunId: n.testRunId ?? null,
      actorId: n.actorId,
      actorName: actor?.name ?? null,
      read: n.read,
      createdAt: n.createdAt,
    }
  }

  updateDto(u: DemoUpdate): ProjectUpdate {
    return {
      id: u.id,
      projectId: u.projectId,
      version: u.version,
      title: u.title,
      description: u.description,
      status: u.status,
      createdAt: u.createdAt,
      updatedAt: u.updatedAt,
    }
  }

  qaDto(q: DemoQa): QaItem {
    return {
      id: q.id,
      updateId: q.updateId,
      title: q.title,
      description: q.description,
      category: q.category,
      status: q.status,
      tester: this.assigneeSummary(q.testerId),
      assignee1: this.assigneeSummary(q.assignee1Id),
      assignee2: this.assigneeSummary(q.assignee2Id),
      priority: q.priority,
      images: q.images,
      githubIssue: q.githubIssue ?? null,
      createdAt: q.createdAt,
      updatedAt: q.updatedAt,
    }
  }

  /* ── 테스트 케이스 관리 — 저장 구조가 DTO 와 동일하므로 조립이 필요한 것만 변환 ── */
  flowSummaryDto(f: DemoTestFlow): TestFlowSummary {
    return { id: f.id, projectId: f.projectId, updateId: f.updateId, name: f.name, updatedAt: f.updatedAt }
  }

  /** 런 통계는 저장하지 않고 런 케이스 결과에서 계산한다. */
  runStats(runId: number): TestRunStats {
    return itemStats(this.state.testRunCases.filter((c) => c.runId === runId))
  }

  runSuites(runId: number) {
    return this.state.testRunSuites.filter((s) => s.runId === runId).sort((a, b) => a.sortOrder - b.sortOrder)
  }

  /** 시나리오에 실행 항목이 있는 OS */
  suitePlatforms(runSuiteId: number): PlatformKey[] {
    return platformKeysOf(this.state.testRunCases.filter((c) => c.runSuiteId === runSuiteId))
  }

  runSuiteDto(s: DemoTestRunSuite): TestRunSuite {
    const owners = this.suitePlatforms(s.id).map((k) => ({ platform: platformOf(k), memberId: s.owners[k] ?? null }))
    const ids = new Set(owners.map((o) => o.memberId))
    return { ...s, owners, ownerMainId: ids.size === 1 ? [...ids][0]! : null }
  }

  runDto(r: DemoTestRun): TestRun {
    const suites = this.runSuites(r.id).map((s) => this.runSuiteDto(s))
    const cases = this.state.testRunCases.filter((c) => c.runId === r.id)
    return {
      id: r.id,
      updateId: r.updateId,
      name: r.name,
      closedAt: r.closedAt,
      createdAt: r.createdAt,
      stats: this.runStats(r.id),
      platformStats: platformStats(cases),
      ownerMainIds: [...new Set(suites.flatMap((s) => s.owners.map((o) => o.memberId)).filter((id) => id != null))],
      unassignedSuites: suites.filter((s) => s.owners.length === 0 || s.owners.some((o) => o.memberId == null)).length,
    }
  }

  runDetailDto(r: DemoTestRun): TestRunDetail {
    return {
      run: this.runDto(r),
      suites: this.runSuites(r.id).map((s) => this.runSuiteDto(s)),
      cases: this.state.testRunCases
        .filter((c) => c.runId === r.id)
        .sort((a, b) => a.sortOrder - b.sortOrder),
      flow: r.flow ?? null,
    }
  }

  commentDto(c: DemoComment): QaComment {
    const author = this.assigneeSummary(c.authorId) ?? { id: c.authorId, name: tr('common.state.unknown', '알 수 없음'), avatarUrl: null }
    return {
      id: c.id,
      qaItemId: c.qaItemId,
      parentId: c.parentId,
      author,
      content: c.content,
      images: c.images,
      reactions: c.reactions,
      createdAt: c.createdAt,
      updatedAt: c.updatedAt,
    }
  }
}

let _db: DemoDb | null = null

/** 클라이언트 전용 싱글톤. 서버(빌드 prerender)에서는 호출되지 않아야 한다. */
export function getDemoDb(): DemoDb {
  if (!_db) _db = new DemoDb()
  return _db
}
