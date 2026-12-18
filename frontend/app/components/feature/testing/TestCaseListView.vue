<script setup lang="ts">
import draggable from 'vuedraggable'
import { ClipboardList, GripVertical, Pencil, Plus, Search, Trash2, TriangleAlert, X } from '@lucide/vue'
import { sortableOptions } from '~/utils/sortable'
import AppTooltip from '~/components/base/AppTooltip.vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import { combineResults } from '~/utils/testRunMetrics'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import ExpandableText from '~/components/base/ExpandableText.vue'
import DeleteConfirmModal from '~/components/base/DeleteConfirmModal.vue'
import TestCaseDetailPanel from '~/components/feature/testing/TestCaseDetailPanel.vue'
import TestSuiteEditModal from '~/components/feature/testing/TestSuiteEditModal.vue'
import { formatDate } from '~/utils/format'
import AppSelect from '~/components/base/AppSelect.vue'
import SortableTh from '~/components/base/SortableTh.vue'
import { useSelectOptions } from '~/composables/useSelectOptions'
import { mergeQuery } from '~/utils/queryState'
import {
  applyTestCaseFilter,
  defaultTestCaseSortDir,
  inSuite,
  isTestCaseFiltering,
  parseTestCaseQuery,
  sortTestCases,
  testCaseQueryPatch,
  type TestCaseFilter,
  type TestCaseSortKey,
} from '~/utils/testCaseFilter'
import type { TestCase, TestCaseLastResult, TestCasePriority, TestSuite } from '~/types/api'

const props = defineProps<{ projectId: number }>()

const testing = useTesting()

const suites = ref<TestSuite[]>([])
const cases = ref<TestCase[]>([])
/** 케이스별 최근 런 결과·최근 테스트 일자 (실패해도 목록은 보인다) */
const lastResults = ref(new Map<number, TestCaseLastResult>())
const loading = ref(false)
const loadError = ref(false)

/* ── 스위트 선택·필터·정렬 (URL 쿼리가 원본 — 새로고침·링크 공유에서 유지) ── */
const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const filter = computed(() => parseTestCaseQuery(route.query))
const filtering = computed(() => isTestCaseFiltering(filter.value))
function patchFilter(patch: Partial<TestCaseFilter>) {
  void router.replace({ query: mergeQuery(route.query, testCaseQueryPatch({ ...filter.value, ...patch })) })
}
function resetFilter() {
  patchFilter({ search: '', priority: 'all', origin: 'all', staleOnly: false })
}
function onSort(key: TestCaseSortKey) {
  const f = filter.value
  patchFilter(f.sort === key ? { dir: f.dir === 'asc' ? 'desc' : 'asc' } : { sort: key, dir: defaultTestCaseSortDir(key) })
}

/** 사이드바 선택 — 'all' 전체 / 'none' 미분류 / number 스위트 id */
const selected = computed(() => filter.value.suite)
function selectSuite(suite: TestCaseFilter['suite']) {
  patchFilter({ suite })
}

/* 검색어는 잠깐 모았다가 URL 에 올린다. 밖에서 바뀌면(초기화 등) 입력칸도 따라간다. */
const searchText = ref(filter.value.search)
watch(() => filter.value.search, (v) => { if (v !== searchText.value) searchText.value = v })
const pushSearch = useDebounceFn(() => {
  if (searchText.value !== filter.value.search) patchFilter({ search: searchText.value })
}, 200)
watch(searchText, pushSearch)

const { testPriority: priority } = useSelectOptions()
/** 긴급 → 낮음 순 */
const priorityOptions = computed<{ value: TestCasePriority | 'all'; label: string }[]>(() => [
  { value: 'all', label: t('qa.filter.allPriorities') },
  ...priority.value,
])

async function load() {
  loading.value = true
  loadError.value = false
  try {
    const [s, c] = await Promise.all([
      testing.listSuites(props.projectId),
      testing.listCases(props.projectId),
    ])
    suites.value = s
    cases.value = c
    openFromQuery()
    loadLastResults()
  } catch (e) {
    console.error('TestCaseListView load failed', e)
    loadError.value = true
  } finally {
    loading.value = false
  }
}
onMounted(load)

// 열린 화면에서 다른 케이스 링크(검색 등)로 ?case 가 바뀌면 그 케이스를 연다
// 다른 페이지로 나갈 때(수행 이력 → 런 화면 ?case=<실행 항목 id>)는 무시한다 — id 가 같은 케이스가 열리거나 URL 이 덮이지 않게
const listPath = route.path
watch(() => route.query.case, (raw) => {
  if (route.path !== listPath) return
  if (typeof raw === 'string' && Number(raw) !== panelCase.value?.id) openFromQuery()
})

function loadLastResults() {
  testing.caseLastResults(props.projectId)
    .then((rs) => { lastResults.value = new Map(rs.map((r) => [r.caseId, r])) })
    .catch((e) => console.error('caseLastResults failed', e))
}

/** ?case=<id> 로 들어온 경우(검색 결과·공유 링크) 해당 케이스의 스위트를 고르고 패널을 연다 */
function openFromQuery() {
  const raw = route.query.case
  if (typeof raw !== 'string') return
  const target = cases.value.find((c) => c.id === Number(raw))
  if (!target) return
  if (selected.value !== 'all' && selected.value !== (target.suiteId ?? 'none')) selectSuite(target.suiteId ?? 'none')
  showPanel('edit', target)
}

/* ── 선택한 스위트의 시나리오 정보 (검색 바 아래 읽기 전용) ── */
const PLATFORM_LABELS: Record<string, string> = { PC: 'PC', ANDROID: 'Android', IOS: 'iOS' }
const selectedSuite = computed(() => (typeof selected.value === 'number' ? suites.value.find((s) => s.id === selected.value) ?? null : null))
/** 짧은 항목 — 빈 값은 '—' 로 표시 */
const suiteMeta = computed(() => {
  const s = selectedSuite.value
  if (!s) return []
  return [
    { label: t('testcase.suite.categoryLabel'), value: s.category },
    { label: t('testcase.fields.categoryMid'), value: s.categoryMid },
    { label: t('testcase.fields.screenId'), value: s.screenId },
    { label: t('testcase.fields.requirementId'), value: s.requirementId },
    { label: t('testcase.suite.platformsLabel'), value: (s.platforms ?? []).map((p) => PLATFORM_LABELS[p] ?? p).join(', ') },
  ]
})
const suiteTexts = computed(() => {
  const s = selectedSuite.value
  if (!s) return []
  return [
    { label: t('testcase.suite.preconditionLabel'), value: s.precondition },
    { label: t('testcase.suite.expectedResultLabel'), value: s.expectedResult },
  ]
})

const sortedSuites = computed(() => [...suites.value].sort((a, b) => a.sortOrder - b.sortOrder))
/** 대분류별로 묶은 스위트. 대분류가 하나도 없으면 그룹 하나(제목 없음)로 그대로 보인다. */
const suiteGroups = computed(() => {
  const groups = new Map<string, TestSuite[]>()
  for (const s of sortedSuites.value) {
    const key = s.category ?? ''
    groups.set(key, [...(groups.get(key) ?? []), s])
  }
  return [...groups.entries()].map(([category, list]) => ({ category, list }))
})

/** 스위트 선택을 뺀 조건에 맞는 케이스 — 사이드바 건수의 기준 (어느 스위트에 결과가 있는지 보이도록) */
const matched = computed(() => applyTestCaseFilter(cases.value, filter.value))
const unsortedCount = computed(() => matched.value.filter((c) => c.suiteId == null).length)

function suiteCount(id: number) {
  return matched.value.filter((c) => c.suiteId === id).length
}

const filtered = computed(() => sortTestCases(
  matched.value.filter((c) => inSuite(c, selected.value)),
  filter.value.sort,
  filter.value.dir,
))

/* ── 스위트 안 케이스 순서 — 스위트 하나를 기본 정렬·필터 없이 볼 때만 끌어서 바꾼다 ── */
const canReorder = computed(() => typeof selected.value === 'number' && filter.value.sort === 'default' && !filtering.value)
const reorderError = ref(false)

async function onReorder(next: TestCase[]) {
  const suiteId = selected.value
  if (typeof suiteId !== 'number') return
  const prev = cases.value
  // 이 스위트 케이스가 있던 자리들에 새 순서대로 다시 놓는다 (다른 스위트 케이스 위치는 그대로)
  let k = 0
  cases.value = prev.map((c) => (c.suiteId === suiteId ? next[k++]! : c))
  reorderError.value = false
  try {
    await testing.reorderSuiteCases(suiteId, next.map((c) => c.id))
  } catch (e) {
    console.error('reorderSuiteCases failed', e)
    cases.value = prev
    reorderError.value = true
  }
}

/* ── 스위트(시나리오) 만들기·정보 수정 — 같은 모달 ── */
const editingSuite = ref<TestSuite | null>(null)
const creatingSuite = ref(false)

function closeSuiteModal() {
  editingSuite.value = null
  creatingSuite.value = false
}

function onSuiteSaved(saved: TestSuite) {
  const i = suites.value.findIndex((s) => s.id === saved.id)
  if (i >= 0) suites.value[i] = saved
  else {
    suites.value.push(saved)
    selectSuite(saved.id) // 새 스위트로 이동해 바로 케이스를 담을 수 있게
  }
}

/* ── 스위트 삭제 ── */
const deletingSuite = ref<TestSuite | null>(null)

async function confirmDeleteSuite() {
  const target = deletingSuite.value
  if (!target) return
  try {
    await testing.removeSuite(target.id)
    suites.value = suites.value.filter((s) => s.id !== target.id)
    // 소속 케이스는 미분류로 이동
    cases.value = cases.value.map((c) => (c.suiteId === target.id ? { ...c, suiteId: null } : c))
    if (selected.value === target.id) selectSuite('none')
  } catch (e) {
    console.error('removeSuite failed', e)
  } finally {
    deletingSuite.value = null
  }
}

/* ── 케이스 삭제 ── */
const deletingCase = ref<TestCase | null>(null)

async function confirmDeleteCase() {
  const target = deletingCase.value
  if (!target) return
  try {
    await testing.removeCase(target.id)
    cases.value = cases.value.filter((c) => c.id !== target.id)
    if (panelCase.value?.id === target.id) showPanel(null)
  } catch (e) {
    console.error('removeCase failed', e)
  } finally {
    deletingCase.value = null
  }
}

/* ── 케이스 상세 패널 (오른쪽) — 열린 케이스는 ?case=<id> 로 URL 에 남는다 ── */
const panelMode = ref<'create' | 'edit' | null>(null)
const panelCase = ref<TestCase | null>(null)
const panelRef = ref<{ confirmLeave: () => Promise<boolean> } | null>(null)

/** 새 케이스 기본 스위트 — 특정 스위트를 보고 있으면 그 스위트로 */
const defaultSuiteId = computed(() => (typeof selected.value === 'number' ? selected.value : null))

function showPanel(mode: 'create' | 'edit' | null, c: TestCase | null = null) {
  panelMode.value = mode
  panelCase.value = c
  const id = mode === 'edit' && c ? String(c.id) : undefined
  if (route.query.case !== id) void router.replace({ query: mergeQuery(route.query, { case: id }) })
}

/** 다른 케이스로 바꾸거나 닫기 전에 고친 내용을 버릴지 패널이 묻는다 */
async function switchPanel(mode: 'create' | 'edit' | null, c: TestCase | null = null) {
  if (panelMode.value && !(await panelRef.value?.confirmLeave() ?? true)) return
  showPanel(mode, c)
}

function openCreate() {
  void switchPanel('create')
}

/** 행 클릭 — 같은 행을 다시 누르면 닫힌다 */
function onRowClick(c: TestCase) {
  void switchPanel(panelMode.value === 'edit' && panelCase.value?.id === c.id ? null : 'edit', c)
}

function onSaved(saved: TestCase) {
  const i = cases.value.findIndex((c) => c.id === saved.id)
  // 새 케이스·다른 스위트로 옮긴 케이스는 서버에서 맨 뒤 순서가 된다
  if (i >= 0 && cases.value[i]!.suiteId === saved.suiteId) cases.value[i] = saved
  else cases.value = [...cases.value.filter((c) => c.id !== saved.id), saved]
  showPanel('edit', saved) // 새로 만든 케이스는 그대로 편집 패널로 이어진다
}
</script>

<template>
  <div class="flex overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
    <!-- 스위트 사이드바 -->
    <aside class="flex w-56 shrink-0 flex-col border-r border-slate-100 dark:border-slate-800">
      <!-- 스위트 추가 -->
      <div class="border-b border-slate-100 p-2 dark:border-slate-800">
        <button
          type="button"
          class="inline-flex w-full items-center gap-1 rounded-md px-2.5 py-1.5 text-sm text-slate-500 hover:bg-slate-50 hover:text-emerald-600 dark:text-slate-400 dark:hover:bg-slate-800/60 dark:hover:text-emerald-400"
          @click="creatingSuite = true"
        >
          <Plus class="h-3.5 w-3.5" /> {{ $t('testcase.suite.add') }}
        </button>
      </div>
      <nav class="flex-1 space-y-0.5 overflow-y-auto p-2">
        <button
          type="button"
          :class="[
            'flex w-full items-center justify-between gap-2 rounded-md px-2.5 py-1.5 text-left text-sm',
            selected === 'all'
              ? 'bg-emerald-50 font-medium text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400'
              : 'text-slate-600 hover:bg-slate-50 dark:text-slate-300 dark:hover:bg-slate-800/60',
          ]"
          @click="selectSuite('all')"
        >
          <span class="truncate">{{ $t('common.state.all') }}</span>
          <span class="shrink-0 rounded-full bg-slate-100 px-1.5 text-xs text-slate-500 dark:bg-slate-800 dark:text-slate-400">{{ matched.length }}</span>
        </button>
        <button
          type="button"
          :class="[
            'flex w-full items-center justify-between gap-2 rounded-md px-2.5 py-1.5 text-left text-sm',
            selected === 'none'
              ? 'bg-emerald-50 font-medium text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400'
              : 'text-slate-600 hover:bg-slate-50 dark:text-slate-300 dark:hover:bg-slate-800/60',
          ]"
          @click="selectSuite('none')"
        >
          <span class="truncate">{{ $t('testcase.suite.unsorted') }}</span>
          <span class="shrink-0 rounded-full bg-slate-100 px-1.5 text-xs text-slate-500 dark:bg-slate-800 dark:text-slate-400">{{ unsortedCount }}</span>
        </button>

        <template v-for="g in suiteGroups" :key="g.category">
        <p v-if="g.category" class="px-2.5 pb-1 pt-3 text-2xs font-semibold text-slate-400 dark:text-slate-500">{{ g.category }}</p>
        <div v-for="s in g.list" :key="s.id">
          <div
            :class="[
              'group flex w-full cursor-pointer items-center gap-2 rounded-md px-2.5 py-1.5 text-sm',
              selected === s.id
                ? 'bg-emerald-50 font-medium text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400'
                : 'text-slate-600 hover:bg-slate-50 dark:text-slate-300 dark:hover:bg-slate-800/60',
            ]"
            @click="selectSuite(s.id)"
          >
            <AppTooltip truncate class="min-w-0 flex-1" :text="s.code ? `${s.code} ${s.name}` : s.name">
              <span v-if="s.code" class="mr-1 text-2xs tabular-nums text-slate-400 dark:text-slate-500">{{ s.code }}</span>{{ s.name }}
            </AppTooltip>
            <span class="shrink-0 rounded-full bg-slate-100 px-1.5 text-xs text-slate-500 group-hover:hidden dark:bg-slate-800 dark:text-slate-400">{{ suiteCount(s.id) }}</span>
            <span class="hidden shrink-0 items-center gap-0.5 group-hover:flex">
              <button
                type="button"
                :title="$t('testcase.suite.edit')"
                class="rounded p-0.5 text-slate-400 hover:bg-slate-100 hover:text-emerald-600 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-emerald-400"
                @click.stop="editingSuite = s"
              >
                <Pencil class="h-3.5 w-3.5" />
              </button>
              <button
                type="button"
                :title="$t('common.actions.delete')"
                class="rounded p-0.5 text-slate-400 hover:bg-red-50 hover:text-red-600 dark:text-slate-500 dark:hover:bg-red-500/10 dark:hover:text-red-400"
                @click.stop="deletingSuite = s"
              >
                <Trash2 class="h-3.5 w-3.5" />
              </button>
            </span>
          </div>
        </div>
        </template>
      </nav>
    </aside>

    <!-- 케이스 테이블 -->
    <div class="flex min-w-0 flex-1 flex-col">
      <div class="flex flex-wrap items-center gap-2 border-b border-slate-100 px-4 py-3 text-xs dark:border-slate-800">
        <div class="relative min-w-search flex-1 sm:max-w-xs">
          <Search class="absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400 dark:text-slate-500" />
          <input
            v-model="searchText"
            type="search"
            :placeholder="$t('testcase.filter.searchPlaceholder')"
            :aria-label="$t('testcase.filter.searchPlaceholder')"
            class="w-full rounded-md border border-slate-200 py-1.5 pl-8 pr-2.5 text-sm focus:border-emerald-300 focus:outline-none focus:ring-2 focus:ring-emerald-200 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500 dark:focus:ring-emerald-500/20"
          />
        </div>
        <AppSelect
          class="min-w-[7.5rem]"
          :model-value="filter.priority"
          :options="priorityOptions"
          @update:model-value="(v) => patchFilter({ priority: v })"
        />
        <!-- 작성 방식·플로우 변경 필터는 테스트 플로우 비활성화로 숨김 -->
        <span class="ml-auto whitespace-nowrap tabular-nums text-slate-400 dark:text-slate-500">{{ $t('qa.list.totalCount', filtered.length) }}</span>
        <button
          v-if="filtering"
          type="button"
          class="inline-flex items-center gap-1 whitespace-nowrap rounded-md px-2 py-1 font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-800 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-slate-100"
          @click="resetFilter"
        >
          <X class="h-3.5 w-3.5" /> {{ $t('testcase.filter.reset') }}
        </button>
        <button
          type="button"
          class="inline-flex items-center gap-1 whitespace-nowrap rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700"
          @click="openCreate"
        >
          <Plus class="h-3.5 w-3.5" /> {{ $t('testcase.list.newCase') }}
        </button>
      </div>

      <!-- 선택한 스위트의 시나리오 정보 (읽기 전용 — 수정은 사이드바 연필) -->
      <section v-if="selectedSuite" class="border-b border-slate-100 bg-slate-50 px-4 py-3 dark:border-slate-800 dark:bg-slate-950/40">
        <div class="overflow-hidden rounded-lg border border-slate-200 bg-white dark:border-slate-700 dark:bg-slate-900">
          <!-- 제목 -->
          <div class="flex flex-wrap items-center gap-x-2 gap-y-1 border-b border-slate-100 px-4 py-2.5 dark:border-slate-800">
            <span class="rounded bg-emerald-50 px-1.5 py-0.5 text-2xs font-medium text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400">{{ $t('testcase.suite.editTitle') }}</span>
            <span v-if="selectedSuite.code" class="text-xs tabular-nums text-slate-400 dark:text-slate-500">{{ selectedSuite.code }}</span>
            <h2 class="text-sm font-semibold text-slate-800 dark:text-slate-100">{{ selectedSuite.name }}</h2>
          </div>
          <!-- 짧은 항목 — 비어 있어도 자리를 지켜 스위트를 바꿔도 같은 위치에서 읽힌다 -->
          <dl class="grid grid-cols-2 gap-x-4 gap-y-3 px-4 py-3 sm:grid-cols-3 xl:grid-cols-6">
            <div v-for="m in suiteMeta" :key="m.label" class="min-w-0">
              <dt class="text-2xs font-medium text-slate-400 dark:text-slate-500">{{ m.label }}</dt>
              <dd class="mt-0.5 truncate text-sm text-slate-700 dark:text-slate-200" :title="m.value || undefined">{{ m.value || '—' }}</dd>
            </div>
            <div class="min-w-0">
              <dt class="text-2xs font-medium text-slate-400 dark:text-slate-500">{{ $t('testcase.suite.priorityLabel') }}</dt>
              <dd class="mt-0.5">
                <PriorityBadge v-if="selectedSuite.priority" :priority="selectedSuite.priority" />
                <span v-else class="text-sm text-slate-700 dark:text-slate-200">—</span>
              </dd>
            </div>
          </dl>
          <!-- 긴 글 -->
          <dl
            v-if="selectedSuite.precondition || selectedSuite.expectedResult"
            class="grid border-t border-slate-100 sm:grid-cols-2 sm:divide-x sm:divide-slate-100 dark:border-slate-800 sm:dark:divide-slate-800"
          >
            <div v-for="f in suiteTexts" :key="f.label" class="px-4 py-3">
              <dt class="mb-1 text-2xs font-medium text-slate-400 dark:text-slate-500">{{ f.label }}</dt>
              <dd class="text-sm text-slate-700 dark:text-slate-200">
                <ExpandableText v-if="f.value" :key="selectedSuite.id" :text="f.value" :lines="3" text-class="text-slate-700 dark:text-slate-200" />
                <span v-else>—</span>
              </dd>
            </div>
          </dl>
        </div>
      </section>

      <div v-if="loading" class="px-5 py-12 text-center text-sm text-slate-400 dark:text-slate-500">
        {{ $t('common.state.loading') }}
      </div>
      <div v-else-if="loadError" class="px-5 py-12 text-center text-sm text-slate-400 dark:text-slate-500">
        <p>{{ $t('testcase.list.loadFailed') }}</p>
        <button
          type="button"
          class="mt-3 rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
          @click="load"
        >{{ $t('common.actions.retry') }}</button>
      </div>
      <div v-else class="overflow-x-auto">
        <table class="w-full text-left">
          <thead>
            <tr class="border-b border-slate-100 bg-slate-50 dark:border-slate-800 dark:bg-slate-800/50">
              <th v-if="canReorder" class="w-0 py-3.5 pl-3" />
              <SortableTh class="w-full" :label="$t('testcase.list.colTitle')" :active="filter.sort === 'title'" :dir="filter.dir" @sort="onSort('title')" />
              <SortableTh :label="$t('testcase.list.colSteps')" :active="filter.sort === 'steps'" :dir="filter.dir" @sort="onSort('steps')" />
              <SortableTh :label="$t('testcase.list.colPriority')" :active="filter.sort === 'priority'" :dir="filter.dir" @sort="onSort('priority')" />
              <th class="whitespace-nowrap px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.list.colLastResult') }}</th>
              <th class="hidden whitespace-nowrap px-5 py-3.5 text-xs font-medium text-slate-500 md:table-cell dark:text-slate-400">{{ $t('testcase.list.colLastTested') }}</th>
              <SortableTh class="hidden lg:table-cell" :label="$t('testcase.list.colUpdatedAt')" :active="filter.sort === 'updatedAt'" :dir="filter.dir" @sort="onSort('updatedAt')" />
              <th class="whitespace-nowrap px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.list.colActions') }}</th>
            </tr>
          </thead>
          <draggable
            tag="tbody"
            :model-value="filtered"
            item-key="id"
            v-bind="sortableOptions"
            :disabled="!canReorder"
            @update:model-value="onReorder"
          >
            <template #item="{ element: c }">
            <tr
              :class="[
                'cursor-pointer border-b border-slate-50 transition dark:border-slate-800',
                panelMode === 'edit' && panelCase?.id === c.id
                  ? 'bg-emerald-50/60 dark:bg-emerald-500/10'
                  : 'hover:bg-slate-50 dark:hover:bg-slate-800/60',
              ]"
              @click="onRowClick(c)"
            >
              <td v-if="canReorder" class="py-4 pl-3" @click.stop>
                <button
                  type="button"
                  class="drag-handle cursor-grab text-slate-300 hover:text-slate-500 active:cursor-grabbing dark:text-slate-600 dark:hover:text-slate-400"
                  :title="$t('testcase.suite.dragHandle')"
                >
                  <GripVertical class="h-4 w-4" />
                </button>
              </td>
              <td class="px-5 py-4">
                <div class="flex flex-wrap items-center gap-1.5">
                  <AppTooltip
                    v-if="lastResults.get(c.id)?.changedSinceRun"
                    :text="$t('testcase.list.changedSinceRun')"
                    class="shrink-0 text-orange-500 dark:text-orange-400"
                  >
                    <TriangleAlert class="h-3.5 w-3.5" />
                  </AppTooltip>
                  <span v-if="c.code" class="whitespace-nowrap text-xs tabular-nums text-slate-400 dark:text-slate-500">{{ c.code }}</span>
                  <p class="line-clamp-1 text-sm font-medium text-slate-800 dark:text-slate-100">{{ c.title }}</p>
                  <span
                    v-if="c.origin === 'FLOW'"
                    class="whitespace-nowrap rounded-md bg-violet-50 px-1.5 py-0.5 text-xs font-medium text-violet-600 dark:bg-violet-500/10 dark:text-violet-400"
                  >{{ $t('testcase.list.flowBadge') }}</span>
                  <span
                    v-if="c.flowStale"
                    class="whitespace-nowrap rounded-md bg-amber-50 px-1.5 py-0.5 text-xs font-medium text-amber-600 dark:bg-amber-500/10 dark:text-amber-400"
                  >{{ $t('testcase.list.flowStaleBadge') }}</span>
                </div>
                <p v-if="c.categoryMid || c.categorySub || c.screenId" class="mt-0.5 line-clamp-1 text-xs text-slate-400 dark:text-slate-500">
                  {{ [[c.categoryMid, c.categorySub].filter(Boolean).join(' › '), c.screenId].filter(Boolean).join(' · ') }}
                </p>
              </td>
              <td class="whitespace-nowrap px-5 py-4 text-sm tabular-nums text-slate-500 dark:text-slate-400">{{ c.steps.length }}</td>
              <td class="whitespace-nowrap px-5 py-4"><PriorityBadge :priority="c.priority" /></td>
              <td class="whitespace-nowrap px-5 py-4" :title="lastResults.get(c.id)?.runName">
                <TestResultBadge v-if="lastResults.get(c.id)" :result="combineResults(lastResults.get(c.id)!.results)" />
                <span v-else class="text-xs text-slate-300 dark:text-slate-600">—</span>
              </td>
              <td class="hidden whitespace-nowrap px-5 py-4 text-xs tabular-nums text-slate-400 md:table-cell dark:text-slate-500">
                {{ lastResults.get(c.id)?.lastExecutedAt ? formatDate(lastResults.get(c.id)!.lastExecutedAt) : '—' }}
              </td>
              <td class="hidden whitespace-nowrap px-5 py-4 text-xs text-slate-400 lg:table-cell dark:text-slate-500">{{ formatDate(c.updatedAt) }}</td>
              <td class="whitespace-nowrap px-5 py-4">
                <div class="flex items-center gap-1">
                  <button
                    type="button"
                    :title="$t('common.actions.delete')"
                    class="rounded p-1 text-slate-400 hover:bg-red-50 hover:text-red-600 dark:text-slate-500 dark:hover:bg-red-500/10 dark:hover:text-red-400"
                    @click.stop="deletingCase = c"
                  >
                    <Trash2 class="h-4 w-4" />
                  </button>
                </div>
              </td>
            </tr>
            </template>
            <template #footer>
            <tr v-if="filtered.length === 0">
              <td :colspan="canReorder ? 8 : 7" class="px-5 py-14 text-center">
                <ClipboardList class="mx-auto mb-2 h-7 w-7 text-slate-300 dark:text-slate-600" />
                <template v-if="filtering">
                  <p class="text-sm font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.filter.noMatch') }}</p>
                  <button
                    type="button"
                    class="mt-4 rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
                    @click="resetFilter"
                  >{{ $t('testcase.filter.reset') }}</button>
                </template>
                <template v-else>
                <p class="text-sm font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.list.empty') }}</p>
                <p class="mt-1 text-xs text-slate-400 dark:text-slate-500">{{ $t('testcase.list.emptyHint') }}</p>
                <button
                  type="button"
                  class="mt-4 inline-flex items-center gap-1 rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700"
                  @click="openCreate"
                >
                  <Plus class="h-3.5 w-3.5" /> {{ $t('testcase.list.newCase') }}
                </button>
                </template>
              </td>
            </tr>
            </template>
          </draggable>
        </table>
        <p v-if="reorderError" class="border-t border-slate-100 px-5 py-2 text-xs text-red-600 dark:border-slate-800 dark:text-red-400">{{ $t('testcase.suite.reorderFailed') }}</p>
      </div>
    </div>

    <!-- 스위트 편집 모달 · 케이스 상세 패널 -->
    <TestSuiteEditModal
      :open="editingSuite != null || creatingSuite"
      :suite="editingSuite"
      :project-id="projectId"
      @close="closeSuiteModal"
      @saved="onSuiteSaved"
    />
    <!-- body 로 옮겨야 화면 기준으로 고정된다 (조상의 overflow·transform 영향 없음). 열고 닫을 때 오른쪽에서 밀려 나온다. -->
    <Teleport to="body">
      <Transition
        enter-active-class="transition-transform duration-200 ease-out"
        enter-from-class="translate-x-full"
        leave-active-class="transition-transform duration-150 ease-in"
        leave-to-class="translate-x-full"
      >
        <TestCaseDetailPanel
          v-if="panelMode"
          ref="panelRef"
          :mode="panelMode"
          :project-id="projectId"
          :suites="sortedSuites"
          :test-case="panelCase"
          :default-suite-id="defaultSuiteId"
          @close="showPanel(null)"
          @saved="onSaved"
          @delete="deletingCase = $event"
        />
      </Transition>
    </Teleport>

    <!-- 스위트 삭제 확인 -->
    <DeleteConfirmModal
      :open="deletingSuite != null"
      :title="$t('testcase.suite.deleteTitle')"
      :message="$t('testcase.suite.deleteMessage')"
      @confirm="confirmDeleteSuite"
      @cancel="deletingSuite = null"
    />

    <!-- 케이스 삭제 확인 -->
    <DeleteConfirmModal
      :open="deletingCase != null"
      @confirm="confirmDeleteCase"
      @cancel="deletingCase = null"
    />
  </div>
</template>
