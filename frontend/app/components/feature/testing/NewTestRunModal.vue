<script setup lang="ts">
import { ChevronDown, Info, Loader2, Minus, Search } from '@lucide/vue'
import AppDialog from '~/components/base/AppDialog.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import ScenarioFlow from '~/components/feature/testing/ScenarioFlow.vue'
import type { FlowStep } from '~/components/feature/testing/ScenarioFlow.vue'
import { PLATFORM_LABELS, platformOf } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'
import {
  activePlatforms, defaultPlan, differsFromGroup, fitRunName, fromRun, initialScope, itemCount, ownersFromRun, platformState,
  reorderVisible, RUN_NAME_MAX, RUN_PLATFORMS, setOwner, SOURCE_SCOPES, suiteOrder, toItems, togglePlatform,
} from '~/utils/testRunSetup'
import type { OwnerPlan, PlatformPlan, SourceScope } from '~/utils/testRunSetup'
import type { Member, ProjectUpdate, TestCase, TestPlatform, TestRun, TestRunDetail, TestSuite } from '~/types/api'

const props = defineProps<{
  open: boolean
  projectId: number
  updates: ProjectUpdate[]
  /** 업데이트를 정해서 여는 경우의 기본 선택(개요의 업데이트) */
  updateId?: number | null
  /** 이 런의 구성을 미리 채운다 ("이 구성으로 새 런") */
  sourceRunId?: number | null
}>()
const emit = defineEmits<{ close: []; created: [detail: TestRunDetail] }>()

const testingApi = useTesting()
const membersApi = useMembers()
const platformLabel = usePlatformLabel()
const { confirmDialog } = useAppDialog()
const { t } = useI18n()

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
const members = ref<Member[]>([])
/** 케이스 검색어 / 접은 스위트 — 아래 open watch(immediate)가 초기화하므로 그보다 먼저 선언한다 */
const search = ref('')
const collapsed = ref(new Set<string>())
const loading = ref(false)
const submitting = ref(false)
const error = ref<string | null>(null)

/* ─── 업데이트와 기본 이름 ─── */
const versionOf = (id: number) => props.updates.find((u) => u.id === id)?.version ?? '-'
const updateOptions = computed(() => props.updates.map((u) => ({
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

async function applySource(run: TestRun | null, nextScope: SourceScope) {
  if (run) {
    sourceLoading.value = true
    error.value = null
    try {
      const detail = sourceDetails.get(run.id) ?? await testingApi.getRun(run.id)
      sourceDetails.set(run.id, detail)
      const picked = fromRun(detail.cases, cases.value, suites.value, nextScope)
      selected.value = picked.selected
      plan.value = picked.plan
      owners.value = ownersFromRun(detail.suites ?? [])
      order.value = suiteOrder(suites.value, detail.suites ?? [])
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
    order.value = suiteOrder(suites.value)
    sourceNotice.value = { deletedCases: 0, excludedNa: 0 }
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

/* ─── 닫기: 손댄 내용이 있으면 확인 ─── */
/** 케이스·OS·담당자·순서를 직접 고쳤는지 (시작 구성을 바꾸면 다시 false) */
const selectionTouched = ref(false)
const sourceTouched = ref(false)
const dirty = computed(() => selectionTouched.value || sourceTouched.value
  || name.value !== autoName.value || updateId.value !== initialUpdateId.value)
async function requestClose() {
  if (submitting.value) return
  if (dirty.value && !(await confirmDialog({
    message: t('testrun.modal.discardConfirm'), confirmLabel: t('testrun.modal.discard'), danger: true,
  }))) return
  emit('close')
}

// 부모가 v-if 로 마운트와 동시에 open=true 를 넘기는 경우가 있어 immediate 로 초기 로드를 보장한다.
watch(() => props.open, async (v) => {
  if (!v) return
  source.value = null
  selected.value = new Set()
  plan.value = new Map()
  owners.value = new Map()
  order.value = []
  search.value = ''
  collapsed.value = new Set()
  selectionTouched.value = false
  sourceTouched.value = false
  sourceDetails.clear()
  error.value = null
  const open = props.updates.filter((u) => u.status !== 'released')
  updateId.value = props.updateId ?? open[0]?.id ?? props.updates[0]?.id ?? null
  name.value = autoName.value = defaultName()
  loading.value = true
  try {
    const [s, c, r, m] = await Promise.all([
      testingApi.listSuites(props.projectId),
      testingApi.listCases(props.projectId),
      testingApi.listRunsByProject(props.projectId),
      membersApi.list(),
    ])
    suites.value = s
    cases.value = c
    runs.value = r
    members.value = m
    const from = r.find((x) => x.id === props.sourceRunId) ?? null
    // 이전 런의 업데이트가 아직 배포 전이면 같은 업데이트에서 다시 테스트하는 것으로 본다
    if (from && props.updateId == null && open.some((u) => u.id === from.updateId)) updateId.value = from.updateId
    if (!from || !(await applySource(from, initialScope(from.stats)))) await applySource(null, 'all') // 못 불러오면 오류를 보인 채 전체 케이스로
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.modal.loadFailed')
  } finally {
    initialUpdateId.value = updateId.value
    loading.value = false
  }
}, { immediate: true })

interface CaseGroup {
  key: string
  /** 미분류는 null — 담당자와 순서를 정할 수 없다 */
  suiteId: number | null
  name: string
  cases: TestCase[]
}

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
  for (const id of order.value) {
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
const ownerOf = (suiteId: number, key: PlatformKey) => owners.value.get(suiteId)?.[key] ?? UNASSIGNED
function assignOwner(suiteIds: number[], key: PlatformKey, memberId: number) {
  owners.value = setOwner(owners.value, suiteIds, key, memberId)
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
      return { label: platformLabel(k), name: id === UNASSIGNED ? null : members.value.find((m) => m.id === id)?.name ?? t('common.state.unknown') }
    }),
  }]
}))
const isDefaultOrder = computed(() => suiteOrder(suites.value).every((id, i) => order.value[i] === id))
function setOrder(next: number[]) {
  order.value = next
  selectionTouched.value = true
}
/** 흐름 카드를 누르면 아래 목록의 그 시나리오로 옮긴다 */
const listEl = ref<HTMLElement | null>(null)
async function showScenario(suiteId: number) {
  search.value = ''
  await nextTick()
  const el = listEl.value?.querySelector<HTMLElement>(`[data-scenario="${suiteId}"]`)
  if (!el || !listEl.value) return
  listEl.value.scrollIntoView({ block: 'nearest' })
  listEl.value.scrollTop = el.offsetTop
}

const runItemCount = computed(() => itemCount(selectedIds.value, plan.value))
const canSubmit = computed(() => updateId.value != null && name.value.trim() !== '' && selected.value.size > 0 && !sourceLoading.value)

async function onSubmit() {
  if (submitting.value || !canSubmit.value) return
  submitting.value = true
  error.value = null
  try {
    const detail = await testingApi.createRun(updateId.value!, {
      name: name.value.trim(),
      items: toItems(selectedIds.value, plan.value), // 화면에 보이는 순서(스위트 정렬 → 미분류)
      ownersFromRunId: source.value?.id,
      owners: flowSteps.value.flatMap(({ id }) => (activeKeys.value.get(id) ?? [])
        .map((k) => ({ suiteId: id, platform: platformOf(k), memberId: ownerOf(id, k) }))),
      suiteOrder: flowSteps.value.map((s) => s.id),
    })
    emit('created', detail)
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
  <AppDialog :open="open" :title="$t('testrun.modal.title')" max-width="max-w-4xl" @close="requestClose">
    <form id="new-testrun-form" class="space-y-4" @submit.prevent="onSubmit">
      <div v-if="runs.length > 0 && cases.length > 0">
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

      <!-- 시나리오 흐름: 수행 순서 -->
      <div v-if="!loading && flowSteps.length > 0">
        <div class="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs">
          <span class="font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.flow.title') }}</span>
          <span class="text-2xs text-slate-400 dark:text-slate-500">{{ $t('testrun.flow.hint') }}</span>
          <button
            v-if="!isDefaultOrder"
            type="button"
            class="ml-auto font-medium text-emerald-600 hover:underline dark:text-emerald-400"
            @click="setOrder(suiteOrder(suites))"
          >{{ $t('testrun.flow.reset') }}</button>
        </div>
        <div class="mt-2 max-h-72 overflow-y-auto rounded-lg border border-slate-200 bg-slate-50 p-3 dark:border-slate-800 dark:bg-slate-950">
          <ScenarioFlow :steps="flowSteps" @reorder="(ids) => setOrder(reorderVisible(order, ids))" @select="showScenario" />
        </div>
      </div>

      <div>
        <div class="flex items-center justify-between gap-2">
          <span class="text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.casesLabel') }}</span>
          <div v-if="!loading && cases.length > 0" class="flex items-center gap-2 text-xs">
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

        <div v-if="loading" class="mt-2 flex items-center justify-center rounded-lg border border-slate-200 py-10 dark:border-slate-800">
          <Loader2 class="h-5 w-5 animate-spin text-slate-400 dark:text-slate-500" />
        </div>

        <div
          v-else-if="cases.length === 0"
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
        <!-- OS 일괄 적용 -->
        <div class="mt-2 flex flex-wrap items-start gap-2 text-xs">
          <span class="py-1 font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.platformLabel') }}</span>
          <div v-for="b in osButtons(allOs)" :key="b.p" class="w-28 space-y-1">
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
          <div v-if="bulkOwners.has('COMMON')" class="w-28 space-y-1">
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
          <button type="button" class="ml-auto py-1 font-medium text-emerald-600 hover:underline dark:text-emerald-400" @click="resetOs">{{ $t('testrun.modal.platformReset') }}</button>
        </div>
        <p class="mt-1 text-2xs text-slate-400 dark:text-slate-500">{{ $t('testrun.modal.platformHint') }}</p>
        <div
          v-if="visibleGroups.length === 0"
          class="mt-2 rounded-lg border border-dashed border-slate-200 px-4 py-8 text-center text-xs text-slate-400 dark:border-slate-800 dark:text-slate-500"
        >
          {{ $t('testrun.modal.noSearchMatch') }}
        </div>
        <div v-else ref="listEl" class="relative mt-2 max-h-96 overflow-y-auto rounded-lg border border-slate-200 dark:border-slate-800">
          <div v-for="g in visibleGroups" :key="g.key" :data-scenario="g.suiteId">
            <!-- 스위트(1단계) -->
            <div class="sticky top-0 z-10 flex flex-wrap items-start gap-2 bg-slate-50 px-3 py-1.5 dark:bg-slate-800">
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
              <div class="ml-auto flex flex-wrap items-start justify-end gap-1">
                <div v-if="keysOf(g).includes('COMMON')" class="w-28 space-y-1">
                  <span class="block border border-transparent py-0.5 text-center text-2xs text-slate-500 dark:text-slate-400">{{ platformLabel('COMMON') }}</span>
                  <AppSelect
                    size="xs"
                    searchable
                    :label="$t('testrun.modal.ownerFor', { name: g.name, platform: platformLabel('COMMON') })"
                    :model-value="ownerOf(g.suiteId!, 'COMMON')"
                    :options="memberOptions"
                    :placeholder="$t('common.state.unknown')"
                    @update:model-value="(id: number) => assignOwner([g.suiteId!], 'COMMON', id)"
                  />
                </div>
                <div v-for="b in osButtons(idsOf(g))" :key="b.p" class="w-28 space-y-1">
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
                  :placeholder="$t('common.state.unknown')"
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

      <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>
    </form>

    <template #footer>
      <button
        type="button"
        class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
        @click="requestClose"
      >{{ $t('common.actions.cancel') }}</button>
      <span v-if="canSubmit" class="mr-auto self-center text-xs tabular-nums text-slate-400 dark:text-slate-500">
        {{ $t('testrun.modal.itemCount', runItemCount) }}
      </span>
      <button
        type="submit"
        form="new-testrun-form"
        :disabled="submitting || loading || !canSubmit"
        class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
      >
        {{ submitting ? $t('testrun.modal.creating') : $t('testrun.modal.create') }}
      </button>
    </template>
  </AppDialog>
</template>
