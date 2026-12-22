<script setup lang="ts">
import { Plus, ArrowUpDown, ChevronRight, Copy, Ellipsis, Layers, List, ListRestart, PlayCircle, Trash2 } from '@lucide/vue'
import StatusBadge from '~/components/base/StatusBadge.vue'
import { executedCount, executedPercent, resultChips } from '~/utils/testRunMetrics'
import ProjectHeader from '~/components/feature/ProjectHeader.vue'
import UpdateDetailPanel from '~/components/feature/UpdateDetailPanel.vue'
import UpdateListPanel from '~/components/feature/UpdateListPanel.vue'
import QaStatusSummary from '~/components/feature/QaStatusSummary.vue'
import DuplicateRunModal from '~/components/feature/testing/DuplicateRunModal.vue'
import ReorderUpdateModal from '~/components/feature/ReorderUpdateModal.vue'
import RunFromQaModal from '~/components/feature/RunFromQaModal.vue'
import NewProjectModal from '~/components/feature/NewProjectModal.vue'
import DeleteConfirmModal from '~/components/base/DeleteConfirmModal.vue'
import TestCaseListView from '~/components/feature/testing/TestCaseListView.vue'
import TestFlowView from '~/components/feature/testing/TestFlowView.vue'
import PlatformProgress from '~/components/feature/testing/PlatformProgress.vue'
import ProjectQaFilterBar from '~/components/feature/ProjectQaFilterBar.vue'
import ProjectQaTable from '~/components/feature/ProjectQaTable.vue'
import { isClosedQaStatus, QA_STATUS_KEYS } from '~/composables/useSelectOptions'
import { applyQaFilter, saveQaFilter } from '~/utils/qaFilter'
import { mergeQuery, queryId } from '~/utils/queryState'
import {
  defaultSortDir,
  emptyProjectQaFilter,
  isProjectQaFiltering,
  parseProjectQaQuery,
  projectQaQueryPatch,
  sortProjectQa,
  toQaFilterState,
  type ProjectQaFilter,
  type ProjectQaSortKey,
} from '~/utils/projectQaFilter'
import type { Member, Project, ProjectUpdate, QaItem, QaStatus, QaStatusUpper, TestRun } from '~/types/api'

const route = useRoute()
const router = useRouter()
const projectId = computed(() => Number(route.params.id))

const projectsApi = useProjects()
const updatesApi = useUpdates()
const qaApi = useQa()
const membersApi = useMembers()
const auth = useAuthStore()
const sidebar = useSidebarStore()
const { t } = useI18n()

const project = ref<Project | null>(null)
const updates = ref<ProjectUpdate[]>([])
/** 내가 상단에 고정한 업데이트 */
const pinnedUpdateIds = ref(new Set<number>())
const items = ref<QaItem[]>([])
const members = ref<Member[]>([])
const loading = ref(true)
const error = ref<string | null>(null)

const reorderModalOpen = ref(false)

const projectEditOpen = ref(false)
const projectDeleteOpen = ref(false)

const updateDeleteOpen = ref(false)
const updateDeleteTarget = ref<ProjectUpdate | null>(null)

/* ─────────────── 화면: 개요(qa) | 테스트 케이스(tests) | 테스트 런(runs) ───────────────
 * 앱 사이드바의 프로젝트 하위 메뉴가 쿼리(tab, view)로 고른다. */
type ProjectTab = 'qa' | 'tests' | 'runs'
const activeTab = computed<ProjectTab>(() => {
  const tab = route.query.tab
  return tab === 'tests' ? 'tests' : tab === 'runs' ? 'runs' : 'qa'
})
// 「프로젝트 이름」, 하위 메뉴면 「메뉴 · 프로젝트 이름」 (사이드바 메뉴 이름과 같은 문구)
useHead({ title: computed(() => {
  const name = project.value?.name
  if (!name) return ''
  if (activeTab.value === 'tests') return `${t('shell.sidebar.menu.testCases')} · ${name}`
  if (activeTab.value === 'runs') return `${t('shell.sidebar.menu.testRuns')} · ${name}`
  return name
}) })
/** 왼쪽 목록에서 고른 업데이트 (?update=) — 새로고침·뒤로 가기·검색 결과 링크에서 유지된다 */
const focusUpdateId = computed(() => queryId(route.query, 'update') ?? queryId(route.query, 'upd')) // upd: 예전 링크의 업데이트 필터
/** '목록' 보기에서 모든 업데이트의 QA 를 고른 경우 (?update=all) */
const allUpdatesSelected = computed(() => qaFilter.value.view === 'list' && route.query.update === 'all')
function selectUpdate(id: number | 'all') {
  void router.replace({ query: { ...route.query, update: String(id), upd: undefined } })
}

/** 테스트 케이스 화면 내부 뷰: 리스트 | 플로우(그래프) */
// 테스트 플로우는 비활성화 — 예전 링크(?view=flow)도 케이스 목록으로 보인다
const testView = computed<'list' | 'flow'>(() => 'list')

/* ─────────────── 테스트 런 (업데이트 아코디언 요약) ─────────────── */
const testingApi = useTesting()
const runs = ref<TestRun[]>([])
const runsByUpdate = computed(() => {
  const map = new Map<number, TestRun[]>()
  for (const r of runs.value) {
    const arr = map.get(r.updateId) ?? []
    arr.push(r)
    map.set(r.updateId, arr)
  }
  return map
})
/* ─── 런 목록 ⋯ 메뉴 (복제·삭제) — 표가 overflow-hidden 이라 메뉴는 body 에 띄운다 ─── */
const { confirmDialog, alertDialog } = useAppDialog()
const runMenu = ref<{ run: TestRun, top: number, right: number } | null>(null)
const runMenuEl = ref<HTMLElement | null>(null)
const runBusy = ref(false)
function openRunMenu(run: TestRun, e: MouseEvent) {
  if (runMenu.value?.run.id === run.id) { runMenu.value = null; return }
  const r = (e.currentTarget as HTMLElement).getBoundingClientRect()
  runMenu.value = { run, top: r.bottom + 4, right: window.innerWidth - r.right }
}
onClickOutside(runMenuEl, () => { runMenu.value = null }, { ignore: ['[data-run-menu-trigger]'] })
useEventListener('scroll', () => { runMenu.value = null }, { capture: true, passive: true })
/** 복제할 런 — 있으면 복제 창을 연다 (개요의 테스트 런 카드 · 런 목록 ⋯ 메뉴) */
const duplicateRunTarget = ref<TestRun | null>(null)
function openRunDuplicate(run: TestRun) {
  runMenu.value = null
  duplicateRunTarget.value = run
}
async function deleteRunFromList(run: TestRun) {
  runMenu.value = null
  if (runBusy.value) return
  if (!(await confirmDialog({ message: t('project.runs.deleteConfirm', { name: run.name }), danger: true, confirmLabel: t('common.actions.delete') }))) return
  runBusy.value = true
  try {
    await testingApi.deleteRun(run.id)
    await loadRuns()
  } catch (e: any) {
    await alertDialog({ message: e?.data?.message ?? t('project.runs.deleteFailed') })
  } finally {
    runBusy.value = false
  }
}

async function loadRuns() {
  try {
    runs.value = await testingApi.listRunsByProject(projectId.value)
  } catch {
    runs.value = []
  }
}
/** 테스트 런 목록 화면용: 최근 생성 순 */
const sortedRuns = computed(() => [...runs.value].sort((a, b) => b.createdAt.localeCompare(a.createdAt)))
/** 런 목록을 업데이트 순서(업데이트 목록과 같다)대로 묶는다. 런이 없는 업데이트는 뺀다 */
const runGroups = computed(() => updates.value
  .map((u) => ({ update: u, runs: sortedRuns.value.filter((r) => r.updateId === u.id) }))
  .filter((g) => g.runs.length > 0))
/** 접은 업데이트 — 처음에는 배포완료 업데이트를 접어 둔다 */
const foldedRunUpdates = ref<Set<number> | null>(null)
const foldedRuns = computed(() => foldedRunUpdates.value ?? new Set(updates.value.filter((u) => u.status === 'released').map((u) => u.id)))
function toggleRunGroup(updateId: number) {
  const next = new Set(foldedRuns.value)
  if (!next.delete(updateId)) next.add(updateId)
  foldedRunUpdates.value = next
}
/** 담당자(정) 이름 — 두 명까지, 더 있으면 "외 n명" */
function runOwners(r: TestRun) {
  const names = r.ownerMainIds.map((id) => members.value.find((m) => m.id === id)?.name ?? t('common.state.unknown'))
  if (names.length <= 2) return names.join(', ')
  return t('project.runs.ownersMore', { names: names.slice(0, 2).join(', '), n: names.length - 2 })
}

/** 지금 오른쪽에 보이는 QA — 업데이트를 골랐으면 그 업데이트의 QA, 아니면 필터 결과 전체 */
const shownQa = computed(() => selectedUpdate.value && !allUpdatesSelected.value
  ? (qaFiltering.value ? filteredByUpdate.value : itemsByUpdate.value).get(selectedUpdate.value.id) ?? []
  : filteredItems.value)
/** 런으로 만들 수 있는 QA(테스트 케이스가 연결된 QA)가 보이는지 — 버튼 표시 */
const hasQaWithCase = computed(() => shownQa.value.some((q) => q.testCaseId != null))
/** QA 로 런 만들기 창에 넘길 QA — null 이면 닫힘 */
const runFromQaItems = ref<QaItem[] | null>(null)
function openRunFromQa(caseIds: number[]) {
  runFromQaItems.value = null
  void router.push({ path: '/run/new', query: { project: projectId.value, cases: caseIds.join(',') } })
}

/** 새 테스트 런 화면으로. update: 그 업데이트로 시작, from: 그 런의 구성으로 시작 */
function openNewRun(query: { update?: number; from?: number } = {}) {
  runMenu.value = null
  void router.push({ path: '/run/new', query: { project: projectId.value, ...query } })
}

async function load() {
  loading.value = true
  error.value = null
  try {
    project.value = await projectsApi.get(projectId.value)
    // 서로 독립인 요청은 병렬로. QA 는 이 프로젝트 것만 서버에서 거른다 (전체 QA 를 받아 클라이언트에서 거르지 않는다).
    const [ups, pins, qas, mem] = await Promise.all([
      updatesApi.listByProject(projectId.value),
      updatesApi.pins(projectId.value).catch(() => []), // 고정은 부가 정보라 실패해도 화면은 연다
      qaApi.list({ projectId: projectId.value }),
      membersApi.list(), // 담당자 이름·필터용
    ])
    updates.value = ups
    pinnedUpdateIds.value = new Set(pins)
    items.value = qas
    members.value = mem
    await loadRuns()
  } catch (e: any) {
    error.value = e?.data?.message ?? t('project.errors.loadFailed')
  } finally {
    loading.value = false
  }
}

watch(projectId, () => { if (import.meta.client) load() })
if (import.meta.client) onMounted(load)

// 프로젝트를 열면 사이드바의 새 알림 배지를 지운다. 보는 동안 온 알림도 나갈 때 확인한 것으로 본다.
if (import.meta.client) {
  watch(projectId, (id, prev) => {
    if (prev != null) void sidebar.markSeen(prev)
    void sidebar.markSeen(id)
  }, { immediate: true })
  onBeforeUnmount(() => { void sidebar.markSeen(projectId.value) })
}

/* ─────────────── QA 보기·필터 (URL 쿼리가 원본) ───────────────
 * 새로고침·뒤로 가기·링크 공유에서 유지되도록 상태를 쿼리에 둔다. 바꿀 때는 자기 키만 patch 한다(tab, view 등은 그대로). */
const qaFilter = computed(() => parseProjectQaQuery(route.query))
const qaFiltering = computed(() => isProjectQaFiltering(qaFilter.value))
function patchQaFilter(patch: Partial<ProjectQaFilter>) {
  void router.replace({ query: mergeQuery(route.query, projectQaQueryPatch({ ...qaFilter.value, ...patch })) })
}
/** 조건만 지운다 — 보기와 정렬은 유지 */
function resetQaFilter() {
  const { view, sort, dir } = qaFilter.value
  patchQaFilter({ ...emptyProjectQaFilter(), view, sort, dir })
}
function onQaSort(key: ProjectQaSortKey) {
  const f = qaFilter.value
  patchQaFilter(f.sort === key ? { dir: f.dir === 'asc' ? 'desc' : 'asc' } : { sort: key, dir: defaultSortDir(key) })
}

// '내 작업만' 은 상단 수치와 아래 목록에 함께 적용한다. 수치는 다른 조건의 영향을 받지 않는다(프로젝트 현황).
function isMine(q: QaItem) {
  const uid = auth.user?.id
  return uid != null && [q.tester?.id, q.assignee1?.id, q.assignee2?.id].includes(uid)
}
const statsItems = computed(() => (qaFilter.value.mineOnly ? items.value.filter(isMine) : items.value))

const stats = computed(() => {
  const list = statsItems.value
  const count = (s: QaItem['status']) => list.filter((q) => q.status === s).length
  return {
    total: list.length,
    needsFix: count('needs_fix'),
    inProgress: count('in_progress'),
    fixDone: count('fix_done'),
    confirmed: count('confirmed'),
    onHold: count('on_hold'),
    needsRecheck: count('needs_recheck'),
    notApplicable: count('not_applicable'),
    critical: list.filter((q) => q.priority === 'critical').length,
  }
})

// 프로젝트 헤더/목록 요약은 '내 작업만' 필터와 무관하게 전체 기준을 유지한다.
const resolvedAll = computed(
  () => items.value.filter((q) => q.status === 'fix_done' || isClosedQaStatus(q.status)).length,
)

/* '배포완료 숨기기' 토글 (localStorage 영속) */
const HIDE_RELEASED_KEY = 'project-hide-released-updates'
const hideReleased = ref(false)
if (import.meta.client) {
  onMounted(() => {
    const v = localStorage.getItem(HIDE_RELEASED_KEY)
    if (v !== null) hideReleased.value = v === '1'
  })
}
watch(hideReleased, (v) => localStorage.setItem(HIDE_RELEASED_KEY, v ? '1' : '0'))

/** 숨기는 중이라도 링크로 지정된 업데이트는 보인다 */
const visibleUpdates = computed(() =>
  hideReleased.value ? updates.value.filter((u) => u.status !== 'released' || u.id === focusUpdateId.value) : updates.value,
)
function setHideReleased(v: boolean) {
  hideReleased.value = v
  // 배포완료 업데이트를 보고 있었다면 선택을 풀어 함께 숨긴다
  if (v && focusUpdateId.value != null && releasedUpdateIds.value.has(focusUpdateId.value)) {
    void router.replace({ query: { ...route.query, update: undefined, upd: undefined } })
  }
}
const hiddenReleasedCount = computed(() => updates.value.length - visibleUpdates.value.length)

function groupByUpdate(list: QaItem[]) {
  const map = new Map<number, QaItem[]>()
  for (const q of list) {
    const arr = map.get(q.updateId) ?? []
    arr.push(q)
    map.set(q.updateId, arr)
  }
  return map
}
const itemsByUpdate = computed(() => groupByUpdate(items.value))

const releasedUpdateIds = computed(() => new Set(updates.value.filter((u) => u.status === 'released').map((u) => u.id)))
/** 숨긴 배포완료 업데이트의 QA 는 건수에서도 뺀다 (링크로 지정해 보고 있는 업데이트는 예외) */
const hiddenUpdateIds = computed(() => {
  if (!hideReleased.value) return undefined
  return new Set([...releasedUpdateIds.value].filter((id) => id !== focusUpdateId.value))
})

function filterItems(f: ProjectQaFilter) {
  return applyQaFilter(
    items.value,
    toQaFilterState(f),
    auth.user?.id,
    undefined,
    hiddenUpdateIds.value,
  )
}
const filteredItems = computed(() => filterItems(qaFilter.value))
const filteredByUpdate = computed(() => groupByUpdate(filteredItems.value))
/** 상태 칩 건수 — 상태를 뺀 나머지 조건 기준이라, 칩을 눌렀을 때 몇 건이 나올지 미리 보인다 */
const statusCounts = computed(() => {
  const counts = Object.fromEntries(QA_STATUS_KEYS.map((s) => [s, 0])) as Record<QaStatus, number>
  for (const q of filterItems({ ...qaFilter.value, statuses: [] })) counts[q.status]++
  return counts
})

/** 업데이트별 보기: 조건이 걸리면 일치 QA 가 없는 업데이트는 접어 숨긴다 */
const shownUpdates = computed(() => {
  const list = qaFiltering.value
    ? visibleUpdates.value.filter((u) => (filteredByUpdate.value.get(u.id)?.length ?? 0) > 0)
    : visibleUpdates.value
  // 고정한 업데이트를 앞으로. 그 안의 순서는 모두가 공유하는 순서 그대로 둔다.
  const pinned = pinnedUpdateIds.value
  return [...list.filter((u) => pinned.has(u.id)), ...list.filter((u) => !pinned.has(u.id))]
})
/** 오른쪽에 보일 업데이트 — 직접 고르기 전이거나 조건에 안 맞아 가려졌으면 null (QA 를 보이지 않는다) */
const selectedUpdate = computed(() => shownUpdates.value.find((u) => u.id === focusUpdateId.value) ?? null)
const updateQaCounts = computed(() => new Map(updates.value.map((u) => [u.id, {
  total: itemsByUpdate.value.get(u.id)?.length ?? 0,
  matched: qaFiltering.value ? filteredByUpdate.value.get(u.id)?.length ?? 0 : undefined,
}])))
const updateRunCounts = computed(() => new Map([...runsByUpdate.value].map(([id, list]) => [id, list.length])))
async function toggleUpdatePin(id: number) {
  try {
    const { pinned } = await updatesApi.togglePin(id)
    const next = new Set(pinnedUpdateIds.value)
    if (pinned) next.add(id)
    else next.delete(id)
    pinnedUpdateIds.value = next
  } catch (e: any) {
    await alertDialog({ message: e?.data?.message ?? t('project.updateList.pinFailed') })
  }
}
const noMatchHiddenCount = computed(() => visibleUpdates.value.length - shownUpdates.value.length)

/** 목록 보기 — 왼쪽에서 고른 업데이트의 QA, '모든 업데이트' 면 모두 */
const listItems = computed(() => sortProjectQa(allUpdatesSelected.value ? filteredItems.value : filteredByUpdate.value.get(selectedUpdate.value?.id ?? 0) ?? [], updates.value, qaFilter.value.sort, qaFilter.value.dir))
/** 상세 사이드바가 같은 조건의 목록을 보이도록 필터를 넘긴다. 사이드바는 상태를 하나만 고를 수 있어, 여러 개면 '전체'로 넘긴다. */
function openQaFromList(item: QaItem) {
  const f = qaFilter.value
  saveQaFilter({
    ...toQaFilterState(f, projectId.value),
    updateId: selectedUpdate.value ? String(selectedUpdate.value.id) : 'all',
    statuses: undefined,
    status: f.statuses.length === 1 ? f.statuses[0]! : 'all',
  })
  router.push(`/qa/${item.id}`)
}

// 사이드바 우클릭 메뉴로 고정을 바꾸면 헤더의 핀 상태도 따라간다
watch(() => sidebar.projects.find((p) => p.id === projectId.value)?.pinned, (pinned) => {
  if (pinned != null && project.value && project.value.pinned !== pinned) {
    project.value = { ...project.value, pinned }
  }
})

/** 상단 고정 토글 — 사이드바 정렬(고정 우선)에 바로 반영 */
async function onTogglePin() {
  if (!project.value) return
  await projectsApi.togglePin(project.value.id)
  project.value = await projectsApi.get(project.value.id)
  void sidebar.reload()
}
async function onProjectStatus(status: 'ACTIVE' | 'PAUSED' | 'COMPLETED') {
  if (!project.value) return
  project.value = await projectsApi.update(project.value.id, { status })
  void sidebar.reload()
}
async function onUpdateStatus(updateId: number, status: 'IN_PROGRESS' | 'TESTING' | 'RELEASED') {
  const updated = await updatesApi.update(updateId, { status })
  updates.value = updates.value.map((u) => u.id === updateId ? updated : u)
}
async function onQaStatusChange(qaId: number, status: QaStatusUpper) {
  const updated = await qaApi.update(qaId, { status })
  items.value = items.value.map((q) => (q.id === qaId ? updated : q))
  void sidebar.reload()
}
function openNewUpdate() {
  void router.push({ path: '/update/new', query: { project: projectId.value } })
}
/** 새 QA 화면으로. updateId: 그 업데이트를 골라서 시작 */
function openNewQa(updateId?: number) {
  void router.push({ path: '/qa/new', query: { project: projectId.value, update: updateId } })
}
function onUpdatesReordered(reordered: ProjectUpdate[]) {
  updates.value = reordered
}

function onProjectEdited(updated: Project) {
  project.value = updated
  void sidebar.reload()
}
async function confirmProjectDelete() {
  if (!project.value) return
  await projectsApi.remove(project.value.id)
  projectDeleteOpen.value = false
  await sidebar.reload()
  router.push('/')
}

function openUpdateEdit(u: ProjectUpdate) {
  void router.push(`/update/${u.id}/edit`)
}
function openUpdateDuplicate(u: ProjectUpdate) {
  void router.push(`/update/${u.id}/duplicate`)
}
function openUpdateDelete(u: ProjectUpdate) {
  // 업데이트를 지우면 QA 도 지워진다 — 서버가 미해결 QA 가 있으면 거절하므로 미리 알린다
  const open = items.value.filter((q) => q.updateId === u.id && !isClosedQaStatus(q.status)).length
  if (open > 0) {
    void alertDialog({ message: t('project.deleteUpdate.hasOpenQa', { n: open }) })
    return
  }
  updateDeleteTarget.value = u
  updateDeleteOpen.value = true
}
async function confirmUpdateDelete() {
  if (!updateDeleteTarget.value) return
  const id = updateDeleteTarget.value.id
  try {
    await updatesApi.remove(id)
  } catch (e: any) {
    updateDeleteOpen.value = false
    await alertDialog({ message: e?.data?.message ?? t('common.state.error') })
    return
  }
  updates.value = updates.value.filter((u) => u.id !== id)
  // 해당 업데이트에 속한 QA 항목도 화면에서 즉시 제거 (백엔드 cascade 정책에 따름)
  items.value = items.value.filter((q) => q.updateId !== id)
  updateDeleteOpen.value = false
  updateDeleteTarget.value = null
}
</script>

<template>
  <section>
    <template v-if="loading">
      <!-- Project header skeleton -->
      <div class="animate-pulse rounded-xl border border-slate-200 bg-white p-5 dark:border-slate-800 dark:bg-slate-900">
        <div class="flex items-start justify-between">
          <div class="space-y-2">
            <div class="h-6 w-48 rounded bg-slate-200 dark:bg-slate-800" />
            <div class="h-4 w-72 rounded bg-slate-100 dark:bg-slate-800/60" />
            <div class="mt-2 flex gap-2">
              <div class="h-5 w-16 rounded-full bg-slate-100 dark:bg-slate-800/60" />
              <div class="h-5 w-20 rounded-full bg-slate-100 dark:bg-slate-800/60" />
            </div>
          </div>
          <div class="h-8 w-24 rounded-md bg-slate-100 dark:bg-slate-800/60" />
        </div>
      </div>
      <!-- Stats skeleton -->
      <div class="mt-6 h-29 animate-pulse rounded-xl border border-slate-200 bg-white px-6 py-5 dark:border-slate-800 dark:bg-slate-900">
        <div class="flex h-full items-center gap-6">
          <div class="h-10 w-10 rounded-lg bg-slate-100 dark:bg-slate-800/60" />
          <div class="space-y-2"><div class="h-3 w-16 rounded bg-slate-200 dark:bg-slate-800" /><div class="h-7 w-12 rounded bg-slate-200 dark:bg-slate-800" /></div>
          <div class="flex-1 space-y-3"><div class="h-2.5 w-full rounded-full bg-slate-100 dark:bg-slate-800/60" /><div class="h-3 w-2/3 rounded bg-slate-100 dark:bg-slate-800/60" /></div>
        </div>
      </div>
      <!-- Updates skeleton -->
      <section class="mt-6 space-y-3">
        <div class="h-4 w-32 animate-pulse rounded bg-slate-200 dark:bg-slate-800" />
        <div v-for="i in 3" :key="i" class="animate-pulse rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
          <div class="flex items-center justify-between">
            <div class="space-y-1.5">
              <div class="h-4 w-40 rounded bg-slate-200 dark:bg-slate-800" />
              <div class="h-3 w-24 rounded bg-slate-100 dark:bg-slate-800/60" />
            </div>
            <div class="h-6 w-20 rounded-full bg-slate-100 dark:bg-slate-800/60" />
          </div>
        </div>
      </section>
    </template>
    <div v-else-if="error" class="rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 dark:bg-red-500/10 dark:text-red-300">
      {{ error }}
      <button class="ml-2 underline" @click="router.push('/')">{{ $t('project.errors.goToDashboard') }}</button>
    </div>
    <template v-else-if="project">
      <ProjectHeader
        :project="project"
        :total-q-a="items.length"
        :resolved-count="resolvedAll"
        :update-count="updates.length"
        @change-status="onProjectStatus"
        @edit="projectEditOpen = true"
        @remove="projectDeleteOpen = true"
        @toggle-pin="onTogglePin"
      />

      <!-- 테스트 케이스 화면 (사이드바: 테스트 케이스 / 테스트 플로우) -->
      <section v-if="activeTab === 'tests'" class="mt-6">
        <TestCaseListView v-if="testView === 'list'" :project-id="project.id" />
        <TestFlowView v-else :project-id="project.id" :updates="updates" />
      </section>

      <!-- 테스트 런 화면 -->
      <section v-else-if="activeTab === 'runs'" class="mt-6">
        <div class="mb-3 flex items-center justify-between">
          <h2 class="text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('project.runs.title') }}</h2>
          <div class="flex items-center gap-3">
            <span class="text-xs text-slate-400 dark:text-slate-500">{{ $t('project.runs.count', runs.length) }}</span>
            <button
              type="button"
              :disabled="updates.length === 0"
              :title="updates.length === 0 ? $t('project.runs.needUpdate') : undefined"
              class="inline-flex items-center gap-1 rounded-md bg-emerald-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-emerald-700 disabled:cursor-not-allowed disabled:opacity-50"
              @click="openNewRun()"
            >
              <Plus class="h-3.5 w-3.5" /> {{ $t('testrun.modal.title') }}
            </button>
          </div>
        </div>
        <div class="overflow-x-auto rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
          <table class="w-full text-left text-sm">
            <thead class="border-b border-slate-100 bg-slate-50 dark:border-slate-800 dark:bg-slate-800/50">
              <tr>
                <th class="px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('project.runs.colName') }}</th>
                <th class="w-28 px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('project.runs.colStatus') }}</th>
                <th class="w-52 px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('project.runs.colOwner') }}</th>
                <th class="w-72 px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('project.runs.colResult') }}</th>
                <th class="w-32 px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('project.runs.colCreated') }}</th>
                <th class="w-12 px-2 py-3.5"><span class="sr-only">{{ $t('project.runs.colActions') }}</span></th>
              </tr>
            </thead>
            <tbody v-for="g in runGroups" :key="g.update.id" class="divide-y divide-slate-50 border-t border-slate-100 first:border-t-0 dark:divide-slate-800 dark:border-slate-800">
              <!-- 업데이트 머리 줄: 접기/펴기 · 버전 · 제목 · 상태 · 런 수 · 이 업데이트로 새 런 -->
              <tr class="bg-slate-50/60 dark:bg-slate-800/30">
                <td colspan="6" class="px-3 py-2">
                  <div class="flex items-center gap-2">
                    <button
                      type="button"
                      :aria-expanded="!foldedRuns.has(g.update.id)"
                      class="flex min-w-0 flex-1 items-center gap-2 text-left"
                      @click="toggleRunGroup(g.update.id)"
                    >
                      <ChevronRight :class="['h-3.5 w-3.5 shrink-0 text-slate-400 transition-transform dark:text-slate-500', !foldedRuns.has(g.update.id) && 'rotate-90']" />
                      <span class="shrink-0 rounded bg-white px-2 py-0.5 text-xs font-semibold text-slate-700 ring-1 ring-slate-200 dark:bg-slate-900 dark:text-slate-200 dark:ring-slate-700">{{ g.update.version }}</span>
                      <span class="min-w-0 truncate text-xs text-slate-600 dark:text-slate-300">{{ g.update.title }}</span>
                      <StatusBadge :status="g.update.status" class="shrink-0" />
                      <span class="shrink-0 text-xs tabular-nums text-slate-400 dark:text-slate-500">{{ $t('project.runs.count', g.runs.length) }}</span>
                    </button>
                    <button
                      type="button"
                      class="inline-flex shrink-0 items-center gap-1 rounded-md px-2 py-1 text-xs text-slate-500 hover:bg-white hover:text-slate-700 dark:text-slate-400 dark:hover:bg-slate-900 dark:hover:text-slate-200"
                      @click="openNewRun({ update: g.update.id })"
                    >
                      <Plus class="h-3.5 w-3.5" /> {{ $t('project.runs.newInUpdate') }}
                    </button>
                  </div>
                </td>
              </tr>
              <tr
                v-for="r in foldedRuns.has(g.update.id) ? [] : g.runs"
                :key="r.id"
                class="cursor-pointer transition hover:bg-slate-50 dark:hover:bg-slate-800/60"
                @click="router.push(`/run/${r.id}`)"
              >
                <td class="px-5 py-3.5 font-medium text-slate-800 dark:text-slate-100">{{ r.name }}</td>
                <td class="px-5 py-3.5">
                  <span
                    :class="[
                      'inline-flex items-center whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-medium',
                      r.closedAt
                        ? 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300'
                        : 'bg-blue-50 text-blue-600 dark:bg-blue-500/10 dark:text-blue-400',
                    ]"
                  >{{ r.closedAt ? $t('project.runs.closed') : $t('project.runs.open') }}</span>
                </td>
                <td class="px-5 py-3.5 text-xs text-slate-600 dark:text-slate-300">
                  {{ runOwners(r) }}
                  <span v-if="r.unassignedSuites > 0" class="whitespace-nowrap text-amber-600 dark:text-amber-400">{{ r.ownerMainIds.length > 0 ? '· ' : '' }}{{ $t('project.runs.unassigned', { n: r.unassignedSuites }) }}</span>
                  <span v-else-if="r.ownerMainIds.length === 0" class="text-slate-400 dark:text-slate-500">—</span>
                </td>
                <td class="px-5 py-3.5">
                  <div class="flex items-center gap-2">
                    <span
                      class="flex shrink-0 items-center gap-1.5"
                      :title="$t('testrun.summary.progressTitle', { executed: executedCount(r.stats), total: r.stats.total })"
                    >
                      <span class="h-1.5 w-16 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
                        <span class="block h-full rounded-full bg-emerald-500 dark:bg-emerald-400" :style="{ width: executedPercent(r.stats) + '%' }" />
                      </span>
                      <span class="w-9 text-right text-xs tabular-nums text-slate-500 dark:text-slate-400">{{ executedPercent(r.stats) }}%</span>
                    </span>
                    <span
                      v-for="c in resultChips(r.stats)"
                      :key="c.key"
                      :class="['whitespace-nowrap rounded-full px-1.5 py-0.5 text-3xs font-medium', c.cls]"
                    >{{ $t('testrun.result.' + c.key) }} {{ c.count }}</span>
                  </div>
                  <PlatformProgress :stats="r.platformStats" class="mt-1.5 text-2xs" />
                </td>
                <td class="px-5 py-3.5 text-xs text-slate-400 dark:text-slate-500">{{ r.createdAt.slice(0, 10) }}</td>
                <td class="px-2 py-3.5 text-right">
                  <button
                    type="button"
                    data-run-menu-trigger
                    :aria-label="$t('project.runs.colActions')"
                    :aria-expanded="runMenu?.run.id === r.id"
                    class="inline-flex h-7 w-7 items-center justify-center rounded-md text-slate-400 hover:bg-slate-100 hover:text-slate-700 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200"
                    @click.stop="openRunMenu(r, $event)"
                  >
                    <Ellipsis class="h-4 w-4" />
                  </button>
                </td>
              </tr>
            </tbody>
            <tbody v-if="runs.length === 0">
              <tr>
                <td colspan="6" class="px-5 py-10 text-center text-sm text-slate-400 dark:text-slate-500">{{ $t('project.runs.empty') }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <Teleport to="body">
        <div
          v-if="runMenu"
          ref="runMenuEl"
          role="menu"
          class="fixed z-50 w-44 overflow-hidden rounded-md border border-slate-200 bg-white py-1 text-sm shadow-lg dark:border-slate-700 dark:bg-slate-900"
          :style="{ top: runMenu.top + 'px', right: runMenu.right + 'px' }"
        >
          <button
            type="button"
            role="menuitem"
            class="flex w-full items-center gap-2 px-3 py-1.5 text-left text-slate-700 hover:bg-slate-50 dark:text-slate-200 dark:hover:bg-slate-800"
            @click="openNewRun({ from: runMenu.run.id })"
          >
            <ListRestart class="h-3.5 w-3.5 shrink-0" /> {{ $t('testrun.duplicate.newFromRun') }}
          </button>
          <button
            type="button"
            role="menuitem"
            class="flex w-full items-center gap-2 px-3 py-1.5 text-left text-slate-700 hover:bg-slate-50 dark:text-slate-200 dark:hover:bg-slate-800"
            @click="openRunDuplicate(runMenu.run)"
          >
            <Copy class="h-3.5 w-3.5" /> {{ $t('testrun.duplicate.button') }}
          </button>
          <button
            type="button"
            role="menuitem"
            class="flex w-full items-center gap-2 px-3 py-1.5 text-left text-red-600 hover:bg-red-50 dark:text-red-400 dark:hover:bg-red-500/10"
            @click="deleteRunFromList(runMenu.run)"
          >
            <Trash2 class="h-3.5 w-3.5" /> {{ $t('common.actions.delete') }}
          </button>
        </div>
      </Teleport>

      <div v-show="activeTab === 'qa'">
      <section class="mt-6">
        <div class="mb-3 flex items-center justify-between">
          <h2 class="text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('project.stats.title') }}</h2>
          <span v-if="qaFilter.mineOnly" class="text-xs font-medium text-blue-500 dark:text-blue-400">{{ $t('project.stats.myOnly') }}</span>
        </div>
        <QaStatusSummary :stats="stats" />
      </section>

      <section class="mt-6">
        <div class="mb-3 flex flex-wrap items-center justify-between gap-2">
          <div class="flex items-center gap-3">
            <h2 class="text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('project.updates.title') }}</h2>
            <div class="inline-flex rounded-md border border-slate-200 p-0.5 text-xs dark:border-slate-800" role="group" :aria-label="$t('project.filter.viewLabel')">
              <button
                v-for="v in (['grouped', 'list'] as const)"
                :key="v"
                type="button"
                :aria-pressed="qaFilter.view === v"
                :class="[
                  'inline-flex items-center gap-1 rounded px-2.5 py-1 font-medium transition',
                  qaFilter.view === v
                    ? 'bg-slate-100 text-slate-800 dark:bg-slate-800 dark:text-slate-100'
                    : 'text-slate-500 hover:text-slate-700 dark:text-slate-400 dark:hover:text-slate-200',
                ]"
                @click="patchQaFilter({ view: v })"
              >
                <component :is="v === 'grouped' ? Layers : List" class="h-3.5 w-3.5" />
                {{ $t(v === 'grouped' ? 'project.filter.viewGrouped' : 'project.filter.viewList') }}
              </button>
            </div>
          </div>
          <div class="flex flex-wrap items-center gap-2 text-xs text-slate-400 dark:text-slate-500">
            <span>{{ $t('project.updates.updateCount', updates.length) }}{{ hiddenReleasedCount > 0 ? ` (${$t('project.updates.hiddenCount', { n: hiddenReleasedCount })})` : '' }} · {{ $t('project.updates.qaCount', items.length) }}</span>
            <button
              v-if="updates.length > 1"
              type="button"
              class="inline-flex items-center gap-1 rounded-md border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
              @click="reorderModalOpen = true"
            >
              <ArrowUpDown class="h-3.5 w-3.5" /> {{ $t('project.updates.reorder') }}
            </button>
            <button
              type="button"
              class="inline-flex items-center gap-1 rounded-md bg-emerald-500 px-3 py-1.5 text-xs font-medium text-white hover:bg-emerald-600"
              @click="openNewUpdate"
            >
              <Plus class="h-3.5 w-3.5" /> {{ $t('project.updates.newUpdate') }}
            </button>
            <button
              v-if="hasQaWithCase"
              type="button"
              class="inline-flex items-center gap-1 rounded-md border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
              :title="$t('project.runFromQa.hint')"
              @click="runFromQaItems = shownQa"
            >
              <PlayCircle class="h-3.5 w-3.5" /> {{ $t('project.runFromQa.button') }}
            </button>
            <button
              type="button"
              class="inline-flex items-center gap-1 rounded-md bg-blue-500 px-3 py-1.5 text-xs font-medium text-white hover:bg-blue-600"
              @click="openNewQa(selectedUpdate?.id)"
            >
              <Plus class="h-3.5 w-3.5" /> {{ $t('project.updates.newQa') }}
            </button>
          </div>
        </div>

        <ProjectQaFilterBar
          v-if="updates.length > 0"
          :hide-released="hideReleased"
          :filter="qaFilter"
          :members="members"
          :status-counts="statusCounts"
          :result-count="filteredItems.length"
          :show-mine-only="auth.user != null"
          @patch="patchQaFilter"
          @reset="resetQaFilter"
          @update:hide-released="setHideReleased"
        />

        <div v-if="updates.length === 0" class="rounded-lg border border-dashed border-slate-200 px-4 py-10 text-center text-sm text-slate-400 dark:border-slate-800 dark:text-slate-500">
          {{ $t('project.updates.empty') }}
        </div>
        <div v-else-if="visibleUpdates.length === 0" class="rounded-lg border border-dashed border-slate-200 px-4 py-10 text-center text-sm text-slate-400 dark:border-slate-800 dark:text-slate-500">
          {{ $t('project.updates.hiddenNotice', hiddenReleasedCount) }}
        </div>
        <div v-else-if="shownUpdates.length === 0" class="rounded-lg border border-dashed border-slate-200 px-4 py-10 text-center text-sm text-slate-400 dark:border-slate-800 dark:text-slate-500">
          <p>{{ $t('qa.filter.noMatch') }}</p>
          <button
            type="button"
            class="mt-3 rounded-md border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800/60"
            @click="resetQaFilter"
          >{{ $t('project.filter.reset') }}</button>
        </div>
        <!-- 왼쪽 업데이트 목록 | 오른쪽은 업데이트를 골라야 나온다 (좁은 화면에서는 위아래) -->
        <div v-else class="flex flex-col gap-4 lg:flex-row lg:items-start">
          <div class="shrink-0 lg:sticky lg:top-4 lg:max-h-screen lg:w-64 lg:overflow-y-auto lg:pb-4 xl:w-72">
            <UpdateListPanel
              :updates="shownUpdates"
              :selected-id="allUpdatesSelected ? 'all' : selectedUpdate?.id ?? null"
              :all-count="qaFilter.view === 'list' ? filteredItems.length : undefined"
              :pinned-ids="pinnedUpdateIds"
              :qa-counts="updateQaCounts"
              :run-counts="updateRunCounts"
              @select="selectUpdate"
              @toggle-pin="toggleUpdatePin"
            />
            <p v-if="noMatchHiddenCount > 0" class="mt-2 px-1 text-center text-xs text-slate-400 dark:text-slate-500">
              {{ $t('project.filter.hiddenNoMatch', noMatchHiddenCount) }}
            </p>
          </div>
          <div
            v-if="!selectedUpdate && !allUpdatesSelected"
            class="min-w-0 flex-1 rounded-xl border border-dashed border-slate-200 px-4 py-16 text-center text-sm text-slate-400 dark:border-slate-800 dark:text-slate-500"
          >
            {{ $t(qaFilter.view === 'list' ? 'project.updateList.selectPromptList' : 'project.updateList.selectPrompt') }}
          </div>
          <ProjectQaTable
            v-else-if="qaFilter.view === 'list'"
            class="min-w-0 flex-1"
            :items="listItems"
            :updates="updates"
            :sort="qaFilter.sort"
            :dir="qaFilter.dir"
            :filtering="qaFiltering"
            @sort="onQaSort"
            @open="openQaFromList"
            @change-qa-status="onQaStatusChange"
            @reset="resetQaFilter"
          />
          <UpdateDetailPanel
            v-else-if="selectedUpdate"
            :key="selectedUpdate.id"
            class="min-w-0 flex-1"
            :update="selectedUpdate"
            :pinned="pinnedUpdateIds.has(selectedUpdate.id)"
            :items="(qaFiltering ? filteredByUpdate : itemsByUpdate).get(selectedUpdate.id) ?? []"
            :total-count="qaFiltering ? (itemsByUpdate.get(selectedUpdate.id)?.length ?? 0) : undefined"
            :runs="runsByUpdate.get(selectedUpdate.id) ?? []"
            @change-status="onUpdateStatus"
            @add-qa="openNewQa"
            @new-run="(id) => openNewRun({ update: id })"
            @duplicate-run="openRunDuplicate"
            @edit="openUpdateEdit"
            @duplicate="openUpdateDuplicate"
            @remove="openUpdateDelete"
            @toggle-pin="toggleUpdatePin"
            @change-qa-status="onQaStatusChange"
          />
        </div>
      </section>
      </div>

      <ReorderUpdateModal
        :open="reorderModalOpen"
        :project-id="project.id"
        :updates="updates"
        @close="reorderModalOpen = false"
        @reordered="onUpdatesReordered"
      />
      <DuplicateRunModal :run="duplicateRunTarget" @close="duplicateRunTarget = null" @duplicated="loadRuns" />
      <NewProjectModal
        :open="projectEditOpen"
        mode="edit"
        :project="project"
        @close="projectEditOpen = false"
        @updated="onProjectEdited"
      />
      <DeleteConfirmModal
        :open="projectDeleteOpen"
        :title="$t('project.deleteProject.title', { name: project.name })"
        :message="$t('project.deleteProject.message')"
        @confirm="confirmProjectDelete"
        @cancel="projectDeleteOpen = false"
      />
      <RunFromQaModal :items="runFromQaItems" @close="runFromQaItems = null" @confirm="openRunFromQa" />
      <DeleteConfirmModal
        :open="updateDeleteOpen"
        :title="updateDeleteTarget ? $t('project.deleteUpdate.title', { title: updateDeleteTarget.title }) : undefined"
        :message="$t('project.deleteUpdate.message')"
        @confirm="confirmUpdateDelete"
        @cancel="updateDeleteOpen = false; updateDeleteTarget = null"
      />
    </template>
  </section>
</template>
