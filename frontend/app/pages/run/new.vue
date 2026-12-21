<script setup lang="ts">
import { ChevronDown, GitFork, Info, Loader2, Minus, Plus, Search } from '@lucide/vue'
import AppSelect from '~/components/base/AppSelect.vue'
import FormPage from '~/components/base/FormPage.vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import RunFlowEditor from '~/components/feature/testing/RunFlowEditor.vue'
import ScenarioFlow from '~/components/feature/testing/ScenarioFlow.vue'
import type { FlowStep } from '~/components/feature/testing/ScenarioFlow.vue'
import {
  chainFlow, clearLayout, flowProblems, flowVariants, hasFork, keepLayout, removeScenario as dropFromFlow, restoreFlow, restoreScenario as putBackInFlow,
} from '~/utils/runFlow'
import type { FlowVariant } from '~/utils/runFlow'
import { PLATFORM_LABELS, platformOf } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'
import {
  activePlatforms, branchOwner, branchOwnersFromRun, clearBranchOwners, clearedCases, defaultPlan, differsFromGroup, fitRunName, fromRun, initialScope, itemCount, ownersFromRun, platformState,
  reorderVisible, RUN_NAME_MAX, RUN_PLATFORMS, setOwner, SOURCE_SCOPES, suiteOrder, toItems, togglePlatform,
} from '~/utils/testRunSetup'
import type { BranchOwnerPlan, OwnerPlan, PlatformPlan, SourceScope } from '~/utils/testRunSetup'
import { queryId, queryString } from '~/utils/queryState'
import type { Member, Project, ProjectUpdate, RunFlow, TestCase, TestPlatform, TestRun, TestRunDetail, TestSuite } from '~/types/api'

/**
 * 새 테스트 런 — /run/new?project=1
 * - update: 업데이트를 정해서 여는 경우의 기본 선택(개요의 업데이트)
 * - from: 이 런의 구성을 미리 채운다 ("이 구성으로 새 런")
 * - cases: 쉼표로 이은 TC id — 이 케이스만 골라 둔다 (QA 목록의 "QA로 런 만들기"). from 이 있으면 무시
 */
definePageMeta({ wide: true, key: (route) => route.fullPath })

const route = useRoute()
const router = useRouter()
const projectId = queryId(route.query, 'project')
const queryUpdateId = queryId(route.query, 'update')
const sourceRunId = queryId(route.query, 'from')
const queryCaseIds = queryString(route.query, 'cases').split(',').filter((s) => /^\d+$/.test(s)).map(Number)

const projectsApi = useProjects()
const updatesApi = useUpdates()
const testingApi = useTesting()
const membersApi = useMembers()
const platformLabel = usePlatformLabel()
const { confirmDialog } = useAppDialog()
const { t } = useI18n()

const project = ref<Project | null>(null)
const updates = ref<ProjectUpdate[]>([])
useHead({ title: computed(() => (project.value ? `${t('testrun.modal.title')} · ${project.value.name}` : '')) })

const name = ref('')
/** 업데이트·시작 구성에 맞춰 넣어 준 이름. 직접 고치지 않았으면 선택을 바꿀 때 따라 바뀐다. */
const autoName = ref('')
const updateId = ref<number | null>(null)
const initialUpdateId = ref<number | null>(null)
const suites = ref<TestSuite[]>([])
const cases = ref<TestCase[]>([])
const runs = ref<TestRun[]>([])
const selected = ref(new Set<number>())
/** 케이스별 실행 OS — 선택하지 않은 케이스의 값도 들고 있다 */
const plan = ref<PlatformPlan>(new Map())
/** 시나리오 × OS 담당자(정) — OS를 꺼도 들고 있어 다시 켜면 돌아온다 */
const owners = ref<OwnerPlan>(new Map())
/** 시나리오 순서(흐름). 케이스를 모두 뺀 시나리오도 자리를 지킨다 */
const order = ref<number[]>([])
/** 분기가 있는 시나리오 흐름. null 이면 order 순서대로 한 줄 */
const flow = ref<RunFlow | null>(null)
/** 케이스별로 나뉜 항목의 담당자(정) — 없으면 시나리오 담당자를 따른다 */
const branchOwners = ref<BranchOwnerPlan>(new Map())
const members = ref<Member[]>([])
/** 케이스 검색어 / 접은 스위트 */
const search = ref('')
const collapsed = ref(new Set<string>())
const loading = ref(true)
/** 화면을 그릴 수 없는 불러오기 오류 */
const loadError = ref<string | null>(null)
const submitting = ref(false)
const error = ref<string | null>(null)

/* ─── 업데이트와 기본 이름 ─── */
const versionOf = (id: number) => updates.value.find((u) => u.id === id)?.version ?? '-'
const updateOptions = computed(() => updates.value.map((u) => ({
  value: u.id as number | null,
  label: `${u.version} · ${u.title}`,
})))
/** 같은 업데이트에서 다시 만들면 「이전 이름 (재테스트)」, 아니면 「버전 테스트」 */
function defaultName() {
  if (source.value && source.value.updateId === updateId.value) return fitRunName(source.value.name, t('testrun.modal.retestSuffix'))
  return updateId.value == null ? '' : fitRunName(t('project.runs.defaultRunName', { version: versionOf(updateId.value) }))
}
function refreshName() {
  const next = defaultName()
  if (name.value === autoName.value) name.value = next
  autoName.value = next
}
function onUpdateChange(id: number | null) {
  updateId.value = id
  refreshName()
}

/* ─── 시작 구성: 전체 케이스 또는 이전 런 ─── */
const source = ref<TestRun | null>(null)
const scope = ref<SourceScope>('all')
const sourceLoading = ref(false)
const sourceNotice = ref({ deletedCases: 0, excludedNa: 0 })
const sourceOptions = computed(() => [
  { value: null as number | null, label: t('testrun.modal.sourceAllCases') },
  ...[...runs.value].sort((a, b) => b.createdAt.localeCompare(a.createdAt) || b.id - a.id)
    .map((r) => ({ value: r.id as number | null, label: t('testrun.modal.sourceRun', { name: r.name, version: versionOf(r.updateId) }) })),
])
/** 이미 받은 이전 런 — 범위만 바꿀 때 다시 받지 않는다 */
const sourceDetails = new Map<number, TestRunDetail>()

/** 이전 런의 흐름에서 이번에 다시 할 것만 남긴다. 남는 시나리오가 없으면 null */
function flowFromRun(detail: TestRunDetail, nextScope: SourceScope): RunFlow | null {
  if (!detail.flow) return null
  const current = new Set(cases.value.map((c) => c.id))
  const keep = runSuiteIdsInScope(detail.cases.filter((c) => c.caseId != null && current.has(c.caseId)), nextScope)
  const restored = restoreFlow(detail.flow, detail.suites ?? [], keep, new Set(suites.value.map((s) => s.id)))
  if (!restored.nodes.some((n) => n.type === 'scenario')) return null
  // 빠진 카드가 있으면 빈자리가 남지 않게 다시 놓는다
  return restored.nodes.length < detail.flow.nodes.length ? clearLayout(restored) : restored
}
async function applySource(run: TestRun | null, nextScope: SourceScope) {
  if (run) {
    sourceLoading.value = true
    error.value = null
    try {
      const detail = sourceDetails.get(run.id) ?? await testingApi.getRun(run.id)
      sourceDetails.set(run.id, detail)
      const rows = detail.suites ?? []
      const picked = fromRun(detail.cases, cases.value, suites.value, nextScope, rows)
      selected.value = picked.selected
      plan.value = picked.plan
      owners.value = ownersFromRun(rows)
      branchOwners.value = branchOwnersFromRun(rows)
      order.value = suiteOrder(suites.value, rows)
      flow.value = flowFromRun(detail, nextScope)
      sourceNotice.value = { deletedCases: picked.deletedCases, excludedNa: picked.excludedNa }
    } catch (e: any) {
      error.value = e?.data?.message ?? t('testrun.modal.sourceLoadFailed')
      return false
    } finally {
      sourceLoading.value = false
    }
  } else {
    // 런은 보통 전체 케이스 실행이 출발점
    selected.value = new Set(cases.value.map((c) => c.id))
    plan.value = defaultPlan(cases.value, suites.value)
    owners.value = new Map()
    branchOwners.value = new Map()
    order.value = suiteOrder(suites.value)
    flow.value = null
    sourceNotice.value = { deletedCases: 0, excludedNa: 0 }
  }
  removedCases.clear()
  removedFlows.clear()
  // 이번 범위에서 빠진 시나리오를 다시 고르면 이전 런에서의 자리로 돌아간다
  const before = run && sourceDetails.get(run.id)?.flow
  for (const n of before ? before.nodes : []) {
    if (n.type === 'scenario' && !flowSuiteIds.value.includes(n.suiteId)) removedFlows.set(n.suiteId, before!)
  }
  source.value = run
  scope.value = nextScope
  selectionTouched.value = false
  refreshName()
  return true
}
async function changeSource(id: number | null, nextScope?: SourceScope) {
  const run = runs.value.find((r) => r.id === id) ?? null
  const target = nextScope ?? (run ? initialScope(run.stats) : 'all')
  if (sourceLoading.value || (run?.id === source.value?.id && target === scope.value)) return
  if (selectionTouched.value && !(await confirmDialog({
    message: t('testrun.modal.replaceConfirm'), confirmLabel: t('testrun.modal.replace'),
  }))) return
  if (await applySource(run, target)) sourceTouched.value = true
}

/* ─── 나가기: 손댄 내용이 있으면 확인 ─── */
/** 케이스·OS·담당자·순서를 직접 고쳤는지 (시작 구성을 바꾸면 다시 false) */
const selectionTouched = ref(false)
const sourceTouched = ref(false)
const dirty = computed(() => !loading.value && !loadError.value && (selectionTouched.value || sourceTouched.value
  || name.value !== autoName.value || updateId.value !== initialUpdateId.value))
const { release, goBack, left } = useLeaveGuard({
  dirty: () => dirty.value,
  message: () => t('testrun.modal.discardConfirm'),
  fallback: () => (projectId == null ? '/' : `/project/${projectId}?tab=runs`),
})

async function load() {
  if (projectId == null) {
    loadError.value = t('common.form.noProject')
    loading.value = false
    return
  }
  try {
    const [p, u, s, c, r, m] = await Promise.all([
      projectsApi.get(projectId),
      updatesApi.listByProject(projectId),
      testingApi.listSuites(projectId),
      testingApi.listCases(projectId),
      testingApi.listRunsByProject(projectId),
      membersApi.list(),
    ])
    project.value = p
    updates.value = u
    suites.value = s
    cases.value = c
    runs.value = r
    members.value = m
    const open = u.filter((x) => x.status !== 'released')
    const from = r.find((x) => x.id === sourceRunId) ?? null
    const requested = u.find((x) => x.id === queryUpdateId)?.id
    // 이전 런의 업데이트가 아직 배포 전이면 같은 업데이트에서 다시 테스트하는 것으로 본다
    const retest = open.find((x) => x.id === from?.updateId)?.id
    updateId.value = requested ?? retest ?? open[0]?.id ?? u[0]?.id ?? null
    if (!from || !(await applySource(from, initialScope(from.stats)))) await applySource(null, 'all') // 못 불러오면 오류를 보인 채 전체 케이스로
    if (!from && queryCaseIds.length > 0) {
      const known = new Set(cases.value.map((c) => c.id))
      selected.value = new Set(queryCaseIds.filter((id) => known.has(id)))
      sourceNotice.value = { deletedCases: queryCaseIds.length - selected.value.size, excludedNa: 0 }
    }
    initialUpdateId.value = updateId.value
  } catch (e: any) {
    loadError.value = e?.data?.message ?? t('testrun.modal.loadFailed')
  } finally {
    loading.value = false
  }
}
onMounted(load)

// 사이드바에서 이 프로젝트를 펼쳐 보인다
const sidebar = useSidebarStore()
onMounted(() => { sidebar.activeProjectId = projectId })
onBeforeUnmount(() => { sidebar.activeProjectId = null })

interface CaseGroup {
  key: string
  /** 미분류는 null — 담당자와 순서를 정할 수 없다 */
  suiteId: number | null
  name: string
  cases: TestCase[]
}

/* ─── 흐름에서 나뉜 항목 ─── */
const naLabel = (fork: string) => t('testrun.flow.na', { name: fork })
/** 시나리오 id → 런에 만들 항목들. 수행 순서대로 들어 있고, 흐름이 없으면 비어 있다 */
const variantsBySuite = computed(() => {
  const out = new Map<number, FlowVariant[]>()
  for (const v of flow.value ? flowVariants(flow.value, naLabel) : []) out.set(v.suiteId, [...(out.get(v.suiteId) ?? []), v])
  return out
})
const flowSuiteIds = computed(() => (flow.value?.nodes ?? []).flatMap((n) => (n.type === 'scenario' ? [n.suiteId] : [])))
/** 아래 목록과 실행 항목의 순서 — 흐름이 있으면 흐름의 수행 순서를 따른다 */
const shownOrder = computed(() =>
  (flow.value ? reorderVisible(order.value, [...new Set([...variantsBySuite.value.keys(), ...flowSuiteIds.value])]) : order.value))

/** 흐름 순서대로 놓은 스위트별 그룹(미분류는 맨 뒤). 케이스 없는 스위트는 표시하지 않는다. */
const groups = computed<CaseGroup[]>(() => {
  const bySuite = new Map<number, TestCase[]>()
  const ungrouped: TestCase[] = []
  for (const c of cases.value) {
    if (c.suiteId == null) {
      ungrouped.push(c)
      continue
    }
    const arr = bySuite.get(c.suiteId) ?? []
    arr.push(c)
    bySuite.set(c.suiteId, arr)
  }
  const list: CaseGroup[] = []
  const suiteById = new Map(suites.value.map((s) => [s.id, s]))
  for (const id of shownOrder.value) {
    const arr = bySuite.get(id)
    if (arr && arr.length > 0) list.push({ key: `s-${id}`, suiteId: id, name: suiteById.get(id)!.name, cases: arr })
  }
  if (ungrouped.length > 0) list.push({ key: 'ungrouped', suiteId: null, name: t('testrun.modal.ungrouped'), cases: ungrouped })
  return list
})

/* ─── 검색: 케이스 제목·TC ID 또는 스위트 이름. 스위트 이름이 맞으면 그 스위트의 케이스를 모두 보인다. ─── */
const searching = computed(() => search.value.trim() !== '')
const visibleGroups = computed<CaseGroup[]>(() => {
  const q = search.value.trim().toLowerCase()
  if (!q) return groups.value
  return groups.value
    .map((g) => (g.name.toLowerCase().includes(q) ? g : {
      ...g,
      cases: g.cases.filter((c) => c.title.toLowerCase().includes(q) || c.code?.toLowerCase().includes(q)),
    }))
    .filter((g) => g.cases.length > 0)
})
const visibleCases = computed(() => visibleGroups.value.flatMap((g) => g.cases))

/** 스위트 접기 — 검색 중에는 결과가 숨지 않도록 모두 펼친다 */
function toggleCollapsed(key: string) {
  const next = new Set(collapsed.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  collapsed.value = next
}
function isCollapsed(g: CaseGroup) {
  return !searching.value && collapsed.value.has(g.key)
}

/** '전체 선택'은 지금 보이는 케이스(검색 결과)에만 적용한다 */
const allSelected = computed(() => visibleCases.value.length > 0 && visibleCases.value.every((c) => selected.value.has(c.id)))

function select(next: Set<number>) {
  // 흐름에서 실행 취소로 돌아올 때 해제하기 전에 고른 TC 만 되돌린다
  if (flow.value) {
    const bySuite = new Map(groups.value.flatMap((g): [number, number[]][] => (g.suiteId == null ? [] : [[g.suiteId, g.cases.map((c) => c.id)]])))
    for (const [id, ids] of clearedCases(bySuite, selected.value, next)) removedCases.set(id, ids)
  }
  selected.value = next
  selectionTouched.value = true
}
function toggleCase(id: number) {
  const next = new Set(selected.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  select(next)
}
function groupChecked(g: CaseGroup) {
  return g.cases.every((c) => selected.value.has(c.id))
}
function groupIndeterminate(g: CaseGroup) {
  return !groupChecked(g) && g.cases.some((c) => selected.value.has(c.id))
}
function toggleGroup(g: CaseGroup) {
  const next = new Set(selected.value)
  const all = groupChecked(g)
  for (const c of g.cases) {
    if (all) next.delete(c.id)
    else next.add(c.id)
  }
  select(next)
}
function toggleAll() {
  const next = new Set(selected.value)
  const all = allSelected.value
  for (const c of visibleCases.value) {
    if (all) next.delete(c.id)
    else next.add(c.id)
  }
  select(next)
}

/* ─── OS ───
 * 시나리오 줄은 그 시나리오 전체(검색으로 가려진 케이스 포함)에, 일괄 적용은 모든 케이스에 적용한다.
 */
const allIds = computed(() => cases.value.map((c) => c.id))
const selectedIds = computed(() => groups.value.flatMap((g) => g.cases.filter((c) => selected.value.has(c.id)).map((c) => c.id)))
const groupIds = computed(() => new Map(groups.value.map((g) => {
  const all = g.cases.map((c) => c.id)
  return [g.key, { all, selected: all.filter((id) => selected.value.has(id)) }]
})))
const idsOf = (g: CaseGroup) => groupIds.value.get(g.key) ?? { all: [], selected: [] }
function toggleOs(ids: { all: number[]; selected: number[] }, p: TestPlatform) {
  plan.value = togglePlatform(plan.value, ids.selected, ids.all, p)
  selectionTouched.value = true
}
function resetOs() {
  plan.value = defaultPlan(cases.value, suites.value)
  selectionTouched.value = true
}
/** 시나리오 줄과 OS가 다른 케이스에만 보이는 표시 */
function caseOsLabel(g: CaseGroup, id: number) {
  if (!selected.value.has(id) || !differsFromGroup(id, idsOf(g).selected, plan.value)) return null
  const ps = plan.value.get(id) ?? []
  return ps.length > 0 ? ps.map((p) => PLATFORM_LABELS[p]).join(' · ') : t('testrun.platform.common')
}
const OS_STATE_CLS = {
  on: 'border-emerald-500 bg-emerald-50 text-emerald-700 dark:border-emerald-500/60 dark:bg-emerald-500/10 dark:text-emerald-400',
  mixed: 'border-dashed border-emerald-500 text-emerald-700 dark:border-emerald-500/60 dark:text-emerald-400',
  off: 'border-slate-200 text-slate-500 hover:bg-slate-100 dark:border-slate-700 dark:text-slate-400 dark:hover:bg-slate-700/60',
}
/** 일괄 적용 줄과 시나리오 줄이 함께 쓰는 OS 버튼 */
function osButtons(ids: { all: number[]; selected: number[] }) {
  return RUN_PLATFORMS.map((p) => {
    const state = platformState(ids.selected, plan.value, p)
    return {
      p, state, label: PLATFORM_LABELS[p],
      pressed: state === 'mixed' ? 'mixed' as const : state === 'on',
      title: state === 'mixed' ? t('testrun.modal.platformMixed', { platform: PLATFORM_LABELS[p] }) : undefined,
    }
  })
}
const allOs = computed(() => ({ all: allIds.value, selected: selectedIds.value }))

/* ─── OS별 담당자(정) ─── */
const UNASSIGNED = 0
const memberOptions = computed(() => [
  { value: UNASSIGNED, label: t('testrun.owner.none') },
  ...members.value.map((m) => ({ value: m.id, label: m.name })),
])
/** 시나리오마다 실제로 실행될 OS (케이스를 고른 시나리오만) */
const activeKeys = computed(() => new Map(groups.value.flatMap((g): [number, PlatformKey[]][] =>
  (g.suiteId == null ? [] : [[g.suiteId, activePlatforms(idsOf(g).selected, plan.value)]]))))
const keysOf = (g: CaseGroup) => (g.suiteId == null ? [] : activeKeys.value.get(g.suiteId) ?? [])
/** 시나리오의 담당자. 케이스마다 다르면 undefined(여러 명) */
function ownerOf(suiteId: number, key: PlatformKey): number | undefined {
  const keys = variantsBySuite.value.get(suiteId)?.map((v) => v.branchKey) ?? ['']
  const ids = new Set(keys.map((k) => branchOwner(owners.value, branchOwners.value, suiteId, k, key)))
  return ids.size === 1 ? [...ids][0] : undefined
}
function assignOwner(suiteIds: number[], key: PlatformKey, memberId: number) {
  owners.value = setOwner(owners.value, suiteIds, key, memberId)
  branchOwners.value = clearBranchOwners(branchOwners.value, suiteIds, key)
  selectionTouched.value = true
}
/** 일괄 적용 줄: 그 OS를 실행하는 시나리오가 있으면 담당자 칸을 보이고, 서로 다르면 undefined(여러 명) */
const bulkOwners = computed(() => {
  const out = new Map<PlatformKey, number | undefined>()
  for (const [suiteId, keys] of activeKeys.value) {
    for (const k of keys) {
      const id = ownerOf(suiteId, k)
      out.set(k, !out.has(k) || out.get(k) === id ? id : undefined)
    }
  }
  return out
})
const orderedSuiteIds = computed(() => groups.value.flatMap((g) => (g.suiteId == null ? [] : [g.suiteId])))

/* ─── 시나리오 흐름 ─── */
const flowSteps = computed<FlowStep[]>(() => groups.value.flatMap((g) => {
  const count = idsOf(g).selected.length
  if (g.suiteId == null || count === 0) return []
  return [{
    id: g.suiteId, name: g.name, cases: count,
    owners: keysOf(g).map((k) => {
      const id = ownerOf(g.suiteId!, k)
      return { label: platformLabel(k), name: id === UNASSIGNED ? null : id == null ? t('testrun.modal.ownersMixed') : members.value.find((m) => m.id === id)?.name ?? t('common.state.unknown') }
    }),
  }]
}))
const isDefaultOrder = computed(() => suiteOrder(suites.value).every((id, i) => order.value[i] === id))
function setOrder(next: number[]) {
  order.value = next
  selectionTouched.value = true
}
/** 흐름에 없는 시나리오 — 고른 케이스가 하나도 없다 */
const excludedSteps = computed(() => groups.value.flatMap((g) =>
  (g.suiteId == null || idsOf(g).selected.length > 0 ? [] : [{ id: g.suiteId, name: g.name }])))
/** 흐름에서 해제할 때 골라 둔 케이스 — 다시 넣으면 그대로 돌아온다 */
const removedCases = new Map<number, number[]>()
function removeScenario(suiteId: number) {
  const g = groups.value.find((x) => x.suiteId === suiteId)
  if (!g) return
  const ids = idsOf(g).selected
  removedCases.set(suiteId, ids)
  const next = new Set(selected.value)
  for (const id of ids) next.delete(id)
  select(next)
}
function restoreScenario(suiteId: number) {
  const g = groups.value.find((x) => x.suiteId === suiteId)
  if (!g) return
  select(new Set([...selected.value, ...(removedCases.get(suiteId) ?? g.cases.map((c) => c.id))]))
  removedCases.delete(suiteId)
}

/* ─── 분기가 있는 흐름 ───
 * 흐름에 놓인 시나리오는 늘 TC 를 고른 시나리오와 같다. 어느 쪽이 바뀌어도 나머지를 맞춘다.
 */
function openFlow() {
  flow.value = chainFlow(flowSteps.value.map((s) => s.id))
  selectionTouched.value = true
}
/** 분기를 모두 지운 흐름을 카드 줄로 되돌린다 */
function closeFlow() {
  order.value = shownOrder.value
  flow.value = null
  branchOwners.value = new Map()
  removedFlows.clear()
}
function editFlow(next: RunFlow) {
  flow.value = next
  selectionTouched.value = true
}
/** 시나리오를 빼기 직전의 흐름 — 다시 넣을 때 제자리를 찾는다. 나중에 뺀 것이 뒤에 온다 */
const removedFlows = new Map<number, RunFlow>()
watch([() => flowSteps.value.map((s) => s.id).join(), () => flowSuiteIds.value.join()], () => {
  if (!flow.value) return
  const active = flowSteps.value.map((s) => s.id)
  let next = flow.value
  for (const id of flowSuiteIds.value.filter((x) => !active.includes(x))) {
    removedFlows.delete(id)
    removedFlows.set(id, next)
    next = keepLayout(next, dropFromFlow(next, id))
  }
  const back = active.filter((x) => !flowSuiteIds.value.includes(x))
  const removedLast = [...removedFlows.keys()].reverse()
  for (const id of [...removedLast.filter((x) => back.includes(x)), ...back.filter((x) => !removedFlows.has(x))]) {
    next = keepLayout(next, putBackInFlow(next, id, removedFlows.get(id) ?? null))
    removedFlows.delete(id)
  }
  if (next !== flow.value) flow.value = next
})
/** 실행 취소로 돌아간 흐름에 맞춰 TC 선택을 되돌린다 */
function travelFlow(next: RunFlow) {
  const before = new Set(flowSuiteIds.value)
  editFlow(next)
  const after = new Set(flowSuiteIds.value)
  for (const id of before) if (!after.has(id)) removeScenario(id)
  for (const id of after) if (!before.has(id)) restoreScenario(id)
}
const editorScenarios = computed(() => new Map(flowSteps.value.map((s) =>
  [s.id, { name: s.name, cases: s.cases, platforms: activeKeys.value.get(s.id) ?? [] }])))

/** 흐름 카드를 누르면 아래 목록의 그 시나리오로 옮긴다 */
const listEl = ref<HTMLElement | null>(null)
async function showScenario(suiteId: number) {
  search.value = ''
  await nextTick()
  listEl.value?.querySelector(`[data-scenario="${suiteId}"]`)?.scrollIntoView({ block: 'start', behavior: 'smooth' })
}

/** 케이스별로 나뉜 시나리오는 케이스마다 센다 */
const runItemCount = computed(() => groups.value.reduce((n, g) =>
  n + itemCount(idsOf(g).selected, plan.value) * ((g.suiteId != null && variantsBySuite.value.get(g.suiteId)?.length) || 1), 0))
const flowReady = computed(() => !flow.value || flowProblems(flow.value).length === 0)
const canSubmit = computed(() => updateId.value != null && name.value.trim() !== '' && selected.value.size > 0 && !sourceLoading.value && flowReady.value)

async function onSubmit() {
  if (submitting.value || !canSubmit.value) return
  submitting.value = true
  error.value = null
  // 분기를 모두 지운 흐름은 한 줄이므로 순서만 보낸다
  const variants = flow.value && hasFork(flow.value) ? [...flowVariants(flow.value, naLabel)] : []
  const targets: { suiteId: number; branchKey?: string }[] = variants.length > 0 ? variants : flowSteps.value.map((s) => ({ suiteId: s.id }))
  try {
    const detail = await testingApi.createRun(updateId.value!, {
      name: name.value.trim(),
      items: toItems(selectedIds.value, plan.value), // 화면에 보이는 순서(스위트 정렬 → 미분류)
      ownersFromRunId: source.value?.id,
      owners: targets.flatMap(({ suiteId, branchKey }) => (activeKeys.value.get(suiteId) ?? []).map((k) => ({
        suiteId, platform: platformOf(k), memberId: branchOwner(owners.value, branchOwners.value, suiteId, branchKey ?? '', k), branchKey,
      }))),
      ...(variants.length > 0
        ? { flow: { graph: flow.value!, scenarios: variants.map((v) => ({ suiteId: v.suiteId, node: v.nodeId, branchKey: v.branchKey, branchLabel: v.branchLabel })) } }
        : { suiteOrder: flowSteps.value.map((s) => s.id) }),
    })
    if (left.value) return // 만드는 사이 다른 화면으로 옮겼으면 끌고 오지 않는다
    release()
    // 담당자가 없는 시나리오가 있으면 담당자부터 정한다
    await router.replace({ path: `/run/${detail.run.id}`, query: detail.run.unassignedSuites > 0 ? { view: 'assignees' } : {} })
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.modal.createFailed')
  } finally {
    submitting.value = false
  }
}
/** 이전 런에서 자동으로 뺀 것과 고를 것이 없는 경우의 안내 */
const sourceMessages = computed(() => [
  sourceNotice.value.deletedCases > 0 && t('testrun.modal.sourceDeleted', sourceNotice.value.deletedCases),
  sourceNotice.value.excludedNa > 0 && t('testrun.modal.sourceNa', sourceNotice.value.excludedNa),
  selected.value.size === 0 && !selectionTouched.value && !sourceLoading.value && t('testrun.modal.sourceEmpty'),
].filter((m): m is string => !!m))
</script>

<template>
  <FormPage
    :title="$t('testrun.modal.title')"
    :subtitle="project?.name"
    :loading="loading"
    :load-error="loadError"
    :error="error"
    :submitting="submitting"
    :disabled="!canSubmit"
    @back="goBack()"
    @submit="onSubmit"
  >
    <div class="grid gap-4 p-4 md:grid-cols-2 xl:grid-cols-3 rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
    <div v-if="runs.length > 0 && cases.length > 0" class="md:col-span-2 xl:col-span-1">
      <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.sourceLabel') }}</span>
      <AppSelect
        class="mt-1"
        size="md"
        :searchable="runs.length > 8"
        :disabled="sourceLoading"
        :model-value="source?.id ?? null"
        :options="sourceOptions"
        @update:model-value="(id: number | null) => changeSource(id)"
      />
      <template v-if="source">
        <div class="mt-2 flex flex-wrap items-center gap-2">
          <button
            v-for="s in SOURCE_SCOPES"
            :key="s"
            type="button"
            :aria-pressed="scope === s"
            :disabled="sourceLoading"
            :class="['rounded-full border px-3 py-1 text-xs font-medium transition-colors disabled:opacity-60', scope === s ? OS_STATE_CLS.on : OS_STATE_CLS.off]"
            @click="changeSource(source.id, s)"
          >{{ $t(`testrun.modal.sourceScope.${s}`) }}</button>
          <Loader2 v-if="sourceLoading" class="h-3.5 w-3.5 animate-spin text-slate-400 dark:text-slate-500" />
        </div>
        <ul class="mt-2 space-y-1 text-2xs text-slate-500 dark:text-slate-400">
          <li>{{ $t('testrun.modal.sourceOwners') }}</li>
          <li v-for="n in sourceMessages" :key="n" class="flex items-start gap-1 text-amber-600 dark:text-amber-400">
            <Info class="mt-0.5 h-3 w-3 shrink-0" />{{ n }}
          </li>
        </ul>
      </template>
    </div>

    <label class="block">
      <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.updateLabel') }}</span>
      <AppSelect class="mt-1" size="md" :model-value="updateId" :options="updateOptions" @update:model-value="onUpdateChange" />
    </label>
    <label class="block">
      <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.nameLabel') }}</span>
      <input
        v-model="name"
        type="text"
        required
        :maxlength="RUN_NAME_MAX"
        :placeholder="$t('testrun.modal.namePlaceholder')"
        class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
      />
    </label>
    </div>

    <!-- 시나리오 흐름: 수행 순서 -->
    <div v-if="flow || flowSteps.length > 0 || excludedSteps.length > 0" class="p-4 rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <div class="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs">
        <span class="font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.flow.title') }}</span>
        <span class="text-2xs text-slate-400 dark:text-slate-500">{{ $t(flow ? 'testrun.flow.editHint' : 'testrun.flow.hint') }}</span>
        <div class="ml-auto flex items-center gap-3">
          <button
            v-if="!flow && !isDefaultOrder"
            type="button"
            class="font-medium text-emerald-600 hover:underline dark:text-emerald-400"
            @click="setOrder(suiteOrder(suites))"
          >{{ $t('testrun.flow.reset') }}</button>
          <button
            v-if="!flow && flowSteps.length > 0"
            type="button"
            class="inline-flex items-center gap-1 rounded-md border border-slate-200 px-2.5 py-1 font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800/60"
            @click="openFlow"
          ><GitFork class="h-3.5 w-3.5" />{{ $t('testrun.flow.addFork') }}</button>
          <button
            v-else-if="flow && !hasFork(flow)"
            type="button"
            class="font-medium text-emerald-600 hover:underline dark:text-emerald-400"
            @click="closeFlow"
          >{{ $t('testrun.flow.singleLine') }}</button>
        </div>
      </div>
      <div class="mt-3">
        <RunFlowEditor
          v-if="flow"
          :key="`${source?.id}-${scope}`"
          :flow="flow"
          :branch-owners="branchOwners"
          :scenarios="editorScenarios"
          :owners="owners"
          :member-options="memberOptions"
          @update:flow="editFlow"
          @update:branch-owners="(next: BranchOwnerPlan) => { branchOwners = next; selectionTouched = true }"
          @remove="removeScenario"
          @restore="travelFlow"
        />
        <ScenarioFlow
          v-else-if="flowSteps.length > 0"
          :steps="flowSteps"
          @reorder="(ids) => setOrder(reorderVisible(order, ids))"
          @select="showScenario"
          @remove="removeScenario"
        />
        <p v-else class="rounded-lg border border-dashed border-slate-200 px-4 py-6 text-center text-xs text-slate-400 dark:border-slate-800 dark:text-slate-500">{{ $t('testrun.flow.empty') }}</p>
      </div>
      <!-- 해제한 시나리오: 누르면 있던 자리로 돌아온다 -->
      <div v-if="excludedSteps.length > 0" class="mt-3 flex flex-wrap items-center gap-2 border-t border-slate-100 pt-3 text-2xs dark:border-slate-800">
        <span class="text-slate-400 dark:text-slate-500">{{ $t('testrun.flow.excluded') }}</span>
        <button
          v-for="s in excludedSteps"
          :key="s.id"
          type="button"
          :aria-label="$t('testrun.flow.restore', { name: s.name })"
          class="inline-flex max-w-full items-center gap-1 rounded-full border border-slate-200 px-2.5 py-1 font-medium text-slate-500 transition-colors hover:border-emerald-500 hover:text-emerald-700 dark:border-slate-700 dark:text-slate-400 dark:hover:border-emerald-500/60 dark:hover:text-emerald-400"
          @click="restoreScenario(s.id)"
        ><Plus class="h-3 w-3 shrink-0" /><span class="truncate">{{ s.name }}</span></button>
      </div>
    </div>

    <div class="p-4 rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <div class="flex items-center justify-between gap-2">
        <span class="text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.casesLabel') }}</span>
        <div v-if="cases.length > 0" class="flex items-center gap-2 text-xs">
          <span class="tabular-nums text-slate-400 dark:text-slate-500">{{ $t('testrun.modal.selectedCount', selected.size) }}</span>
          <button
            type="button"
            class="font-medium text-emerald-600 hover:underline dark:text-emerald-400"
            @click="toggleAll"
          >
            {{ allSelected ? $t('testrun.modal.deselectAll') : $t('testrun.modal.selectAll') }}
          </button>
        </div>
      </div>

      <div
        v-if="cases.length === 0"
        class="mt-2 rounded-lg border border-dashed border-slate-200 px-4 py-8 text-center text-xs text-slate-400 dark:border-slate-800 dark:text-slate-500"
      >
        {{ $t('testrun.modal.emptyCases') }}
      </div>

      <template v-else>
      <div class="relative mt-2">
        <Search class="absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400 dark:text-slate-500" />
        <input
          v-model="search"
          type="search"
          :placeholder="$t('testrun.modal.searchPlaceholder')"
          :aria-label="$t('testrun.modal.searchPlaceholder')"
          class="w-full rounded-md border border-slate-300 py-1.5 pl-8 pr-3 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
          @keydown.enter.prevent
        />
      </div>
      <p class="mt-1 text-2xs text-slate-400 dark:text-slate-500">{{ $t('testrun.modal.platformHint') }}</p>
      <!-- OS·담당자 일괄 적용 — 아래 시나리오 줄과 칸을 맞춘다 -->
      <div class="mt-2 flex flex-wrap items-start gap-2 rounded-t-lg border border-slate-200 px-3 py-2 text-xs dark:border-slate-800">
        <div class="min-w-32 flex-1 py-1">
          <span class="mr-3 font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.platformLabel') }}</span>
          <button type="button" class="font-medium text-emerald-600 hover:underline dark:text-emerald-400" @click="resetOs">{{ $t('testrun.modal.platformReset') }}</button>
        </div>
        <div class="grid w-full grid-cols-3 items-start gap-1 sm:ml-auto sm:flex sm:w-auto">
          <div v-if="bulkOwners.has('COMMON')" class="col-span-3 space-y-1 sm:w-28">
            <span class="block border border-transparent py-1 text-center text-slate-500 dark:text-slate-400">{{ platformLabel('COMMON') }}</span>
            <AppSelect
              size="xs"
              searchable
              :label="$t('testrun.modal.ownerForAll', { platform: platformLabel('COMMON') })"
              :model-value="bulkOwners.get('COMMON')"
              :options="memberOptions"
              :placeholder="$t('testrun.modal.ownersMixed')"
              @update:model-value="(id: number) => assignOwner(orderedSuiteIds, 'COMMON', id)"
            />
          </div>
          <div v-for="b in osButtons(allOs)" :key="b.p" class="min-w-0 space-y-1 sm:w-28">
            <button
              type="button"
              :aria-pressed="b.pressed"
              :title="b.title"
              :disabled="selectedIds.length === 0"
              :class="['flex w-full items-center justify-center gap-1 rounded-md border px-2 py-1 font-medium transition-colors disabled:opacity-40', OS_STATE_CLS[b.state]]"
              @click="toggleOs(allOs, b.p)"
            >{{ b.label }}<Minus v-if="b.state === 'mixed'" class="h-3 w-3" /></button>
            <AppSelect
              v-if="bulkOwners.has(b.p)"
              size="xs"
              searchable
              :label="$t('testrun.modal.ownerForAll', { platform: b.label })"
              :model-value="bulkOwners.get(b.p)"
              :options="memberOptions"
              :placeholder="$t('testrun.modal.ownersMixed')"
              @update:model-value="(id: number) => assignOwner(orderedSuiteIds, b.p, id)"
            />
          </div>
        </div>
      </div>
      <div
        v-if="visibleGroups.length === 0"
        class="rounded-b-lg border border-t-0 border-slate-200 px-4 py-8 text-center text-xs text-slate-400 dark:border-slate-800 dark:text-slate-500"
      >
        {{ $t('testrun.modal.noSearchMatch') }}
      </div>
      <div v-else ref="listEl" class="rounded-b-lg border border-t-0 border-slate-200 dark:border-slate-800">
        <div v-for="g in visibleGroups" :key="g.key" :data-scenario="g.suiteId" class="scroll-mt-header md:scroll-mt-0">
          <!-- 스위트(1단계) -->
          <div class="sticky top-header z-10 flex flex-wrap items-start gap-2 bg-slate-50 md:top-0 px-3 py-1.5 dark:bg-slate-800">
            <button
              type="button"
              class="mt-1 flex h-4 w-4 shrink-0 items-center justify-center rounded text-slate-400 hover:text-slate-600 disabled:opacity-40 dark:text-slate-500 dark:hover:text-slate-300"
              :aria-expanded="!isCollapsed(g)"
              :aria-label="isCollapsed(g) ? $t('testrun.modal.expandSuite', { name: g.name }) : $t('testrun.modal.collapseSuite', { name: g.name })"
              :disabled="searching"
              @click="toggleCollapsed(g.key)"
            >
              <ChevronDown :class="['h-3.5 w-3.5 transition-transform', isCollapsed(g) && '-rotate-90']" />
            </button>
            <label class="flex min-w-32 flex-1 cursor-pointer items-center gap-2 py-0.5">
              <input
                type="checkbox"
                :checked="groupChecked(g)"
                :indeterminate="groupIndeterminate(g)"
                class="h-3.5 w-3.5 rounded border-slate-300 text-emerald-600 accent-emerald-600 focus:ring-emerald-500 dark:border-slate-600 dark:bg-slate-900"
                @change="toggleGroup(g)"
              />
              <span class="min-w-0 flex-1 truncate text-xs font-semibold text-slate-600 dark:text-slate-300">{{ g.name }}</span>
              <span class="tabular-nums text-3xs text-slate-400 dark:text-slate-500">{{ g.cases.filter((c) => selected.has(c.id)).length }} / {{ g.cases.length }}</span>
            </label>
            <!-- OS 버튼 아래에 그 OS의 담당자(정) -->
            <div class="grid w-full grid-cols-3 items-start gap-1 sm:ml-auto sm:flex sm:w-auto">
              <div v-if="keysOf(g).includes('COMMON')" class="col-span-3 space-y-1 sm:w-28">
                <span class="block border border-transparent py-0.5 text-center text-2xs text-slate-500 dark:text-slate-400">{{ platformLabel('COMMON') }}</span>
                <AppSelect
                  size="xs"
                  searchable
                  :label="$t('testrun.modal.ownerFor', { name: g.name, platform: platformLabel('COMMON') })"
                  :model-value="ownerOf(g.suiteId!, 'COMMON')"
                  :options="memberOptions"
                  :placeholder="ownerOf(g.suiteId!, 'COMMON') == null ? $t('testrun.modal.ownersMixed') : $t('common.state.unknown')"
                  @update:model-value="(id: number) => assignOwner([g.suiteId!], 'COMMON', id)"
                />
              </div>
              <div v-for="b in osButtons(idsOf(g))" :key="b.p" class="min-w-0 space-y-1 sm:w-28">
              <button
                type="button"
                :aria-label="$t('testrun.modal.platformFor', { name: g.name, platform: b.label })"
                :aria-pressed="b.pressed"
                :title="b.title"
                :disabled="idsOf(g).selected.length === 0"
                :class="['flex w-full items-center justify-center gap-0.5 rounded border px-1.5 py-0.5 text-2xs font-medium transition-colors disabled:opacity-40', OS_STATE_CLS[b.state]]"
                @click="toggleOs(idsOf(g), b.p)"
              >{{ b.label }}<Minus v-if="b.state === 'mixed'" class="h-3 w-3" /></button>
              <AppSelect
                v-if="keysOf(g).includes(b.p)"
                size="xs"
                searchable
                :label="$t('testrun.modal.ownerFor', { name: g.name, platform: b.label })"
                :model-value="ownerOf(g.suiteId!, b.p)"
                :options="memberOptions"
                :placeholder="ownerOf(g.suiteId!, b.p) == null ? $t('testrun.modal.ownersMixed') : $t('common.state.unknown')"
                @update:model-value="(id: number) => assignOwner([g.suiteId!], b.p, id)"
              />
              </div>
            </div>
          </div>
          <!-- 케이스(2단계): 스위트 체크박스 아래로 들여 쓰고 세로선으로 소속을 보인다 -->
          <div v-show="!isCollapsed(g)" class="ml-5.75 border-l border-slate-200 dark:border-slate-700">
          <label
            v-for="c in g.cases"
            :key="c.id"
            class="flex cursor-pointer items-center gap-2 py-1.5 pl-5 pr-3 transition hover:bg-slate-50 dark:hover:bg-slate-800/60"
          >
            <input
              type="checkbox"
              :checked="selected.has(c.id)"
              class="h-3.5 w-3.5 rounded border-slate-300 text-emerald-600 accent-emerald-600 focus:ring-emerald-500 dark:border-slate-600 dark:bg-slate-900"
              @change="toggleCase(c.id)"
            />
            <span class="min-w-0 flex-1 truncate text-sm text-slate-700 dark:text-slate-200"><span v-if="c.code" class="mr-1.5 text-xs tabular-nums text-slate-400 dark:text-slate-500">{{ c.code }}</span>{{ c.title }}</span>
            <span v-if="caseOsLabel(g, c.id)" class="shrink-0 rounded bg-slate-100 px-1.5 py-0.5 text-2xs font-medium text-slate-600 dark:bg-slate-800 dark:text-slate-300">{{ caseOsLabel(g, c.id) }}</span>
            <PriorityBadge :priority="c.priority" />
          </label>
          </div>
        </div>
      </div>
      </template>
    </div>

    <template #summary>
      <span v-if="canSubmit" class="mr-auto text-xs tabular-nums text-slate-500 dark:text-slate-400">{{ $t('testrun.modal.itemCount', runItemCount) }}</span>
    </template>
  </FormPage>
</template>
