<script setup lang="ts">
import { ChevronDown, Loader2, Search } from '@lucide/vue'
import AppDialog from '~/components/base/AppDialog.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import type { ProjectUpdate, TestCase, TestPlatform, TestRunDetail, TestSuite } from '~/types/api'

const props = defineProps<{
  open: boolean
  projectId: number
  /** 업데이트를 정해서 여는 경우(개요의 업데이트). updates 를 주면 안에서 고를 수 있고 이 값이 기본 선택. */
  updateId?: number | null
  /** 주면 업데이트 선택칸이 보인다 (테스트 런 화면) */
  updates?: ProjectUpdate[]
  /** updates 없이 열 때의 기본 런 이름 */
  defaultName?: string
}>()
const emit = defineEmits<{ close: []; created: [detail: TestRunDetail] }>()

const testingApi = useTesting()
const { t } = useI18n()

/** 런을 만들 업데이트 — 기본: 넘겨받은 업데이트, 없으면 배포 전 업데이트 중 첫 번째 */
const updateId = ref<number | null>(null)
const updateOptions = computed(() => (props.updates ?? []).map((u) => ({
  value: u.id as number | null,
  label: `${u.version} · ${u.title}`,
})))
const nameFor = (id: number | null) => {
  const u = props.updates?.find((x) => x.id === id)
  return u ? t('project.runs.defaultRunName', { version: u.version }) : ''
}
/** 이름을 직접 고치지 않았으면 업데이트를 바꿀 때 기본 이름도 따라 바뀐다 */
function onUpdateChange(id: number | null) {
  if (name.value === nameFor(updateId.value)) name.value = nameFor(id)
  updateId.value = id
}

const name = ref('')
const suites = ref<TestSuite[]>([])
const cases = ref<TestCase[]>([])
const selected = ref(new Set<number>())
/** 케이스 검색어 / 접은 스위트 — 아래 open watch(immediate)가 초기화하므로 그보다 먼저 선언한다 */
const search = ref('')
const collapsed = ref(new Set<string>())
const loading = ref(false)
const submitting = ref(false)
const error = ref<string | null>(null)

/** 실행 플랫폼 다중 선택. 비어 있으면 플랫폼 구분 없는 공통 1회. */
const PLATFORMS: { value: TestPlatform; label: string }[] = [
  { value: 'PC', label: 'PC' },
  { value: 'ANDROID', label: 'Android' },
  { value: 'IOS', label: 'iOS' },
]
const selectedPlatforms = ref(new Set<TestPlatform>())
function togglePlatform(p: TestPlatform) {
  const next = new Set(selectedPlatforms.value)
  if (next.has(p)) next.delete(p)
  else next.add(p)
  selectedPlatforms.value = next
}
/** 생성될 실행 항목 수 = 선택 케이스 × (선택 플랫폼 수 || 1) */
const runItemCount = computed(() => selected.value.size * Math.max(selectedPlatforms.value.size, 1))

// 부모가 v-if 로 마운트와 동시에 open=true 를 넘기는 경우가 있어 immediate 로 초기 로드를 보장한다.
watch(() => props.open, async (v) => {
  if (!v) return
  updateId.value = props.updateId
    ?? props.updates?.find((u) => u.status !== 'released')?.id
    ?? props.updates?.[0]?.id
    ?? null
  name.value = nameFor(updateId.value) || props.defaultName || ''
  selected.value = new Set()
  selectedPlatforms.value = new Set()
  search.value = ''
  collapsed.value = new Set()
  error.value = null
  loading.value = true
  try {
    const [s, c] = await Promise.all([
      testingApi.listSuites(props.projectId),
      testingApi.listCases(props.projectId),
    ])
    suites.value = s
    cases.value = c
    // 기본값: 전체 선택 (런은 보통 전체 케이스 실행이 출발점)
    selected.value = new Set(c.map((x) => x.id))
    // 시나리오(스위트)에 지정한 기본 수행 OS를 합쳐 미리 체크한다
    selectedPlatforms.value = new Set(s.flatMap((x) => x.platforms ?? []))
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.modal.loadFailed')
  } finally {
    loading.value = false
  }
}, { immediate: true })

interface CaseGroup {
  key: string
  name: string
  cases: TestCase[]
}

/** 스위트별 그룹(미분류 포함). 케이스 없는 스위트는 표시하지 않는다. */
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
  for (const s of [...suites.value].sort((a, b) => a.sortOrder - b.sortOrder)) {
    const arr = bySuite.get(s.id)
    if (arr && arr.length > 0) list.push({ key: `s-${s.id}`, name: s.name, cases: arr })
  }
  if (ungrouped.length > 0) list.push({ key: 'ungrouped', name: t('testrun.modal.ungrouped'), cases: ungrouped })
  return list
})

/* ─── 검색: 케이스 제목 또는 스위트 이름. 스위트 이름이 맞으면 그 스위트의 케이스를 모두 보인다. ─── */
const searching = computed(() => search.value.trim() !== '')
const visibleGroups = computed<CaseGroup[]>(() => {
  const q = search.value.trim().toLowerCase()
  if (!q) return groups.value
  return groups.value
    .map((g) => (g.name.toLowerCase().includes(q) ? g : { ...g, cases: g.cases.filter((c) => c.title.toLowerCase().includes(q)) }))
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

function toggleCase(id: number) {
  const next = new Set(selected.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  selected.value = next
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
  selected.value = next
}
function toggleAll() {
  const next = new Set(selected.value)
  const all = allSelected.value
  for (const c of visibleCases.value) {
    if (all) next.delete(c.id)
    else next.add(c.id)
  }
  selected.value = next
}

const canSubmit = computed(() => updateId.value != null && name.value.trim() !== '' && selected.value.size > 0)

async function onSubmit() {
  if (submitting.value || !canSubmit.value) return
  submitting.value = true
  error.value = null
  try {
    // 그룹 표시 순서(스위트 정렬 → 미분류)대로 caseIds 를 구성해 런 내 정렬을 자연스럽게 유지
    const caseIds = groups.value.flatMap((g) => g.cases.filter((c) => selected.value.has(c.id)).map((c) => c.id))
    const platforms = PLATFORMS.filter((p) => selectedPlatforms.value.has(p.value)).map((p) => p.value)
    const detail = await testingApi.createRun(updateId.value!, { name: name.value.trim(), caseIds, platforms })
    emit('created', detail)
    emit('close')
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.modal.createFailed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AppDialog :open="open" :title="$t('testrun.modal.title')" max-width="max-w-2xl" @close="emit('close')">
    <form id="new-testrun-form" class="space-y-4" @submit.prevent="onSubmit">
      <label v-if="updates" class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.updateLabel') }}</span>
        <AppSelect class="mt-1" size="md" :model-value="updateId" :options="updateOptions" @update:model-value="onUpdateChange" />
      </label>
      <label class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.nameLabel') }}</span>
        <input
          v-model="name"
          type="text"
          required
          maxlength="200"
          :placeholder="$t('testrun.modal.namePlaceholder')"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
        />
      </label>

      <!-- 실행 플랫폼 (다중 선택 = 케이스 × 플랫폼으로 실행 항목 확장) -->
      <div>
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.platformLabel') }}</span>
        <div class="mt-1.5 flex items-center gap-2">
          <button
            v-for="p in PLATFORMS"
            :key="p.value"
            type="button"
            :class="[
              'rounded-md border px-3 py-1.5 text-xs font-medium transition-colors',
              selectedPlatforms.has(p.value)
                ? 'border-emerald-500 bg-emerald-50 text-emerald-700 dark:border-emerald-500/60 dark:bg-emerald-500/10 dark:text-emerald-400'
                : 'border-slate-200 text-slate-500 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-slate-800/60',
            ]"
            @click="togglePlatform(p.value)"
          >
            {{ p.label }}
          </button>
          <span class="text-2xs text-slate-400 dark:text-slate-500">{{ $t('testrun.modal.platformHint') }}</span>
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
        <div
          v-if="visibleGroups.length === 0"
          class="mt-2 rounded-lg border border-dashed border-slate-200 px-4 py-8 text-center text-xs text-slate-400 dark:border-slate-800 dark:text-slate-500"
        >
          {{ $t('testrun.modal.noSearchMatch') }}
        </div>
        <div v-else class="mt-2 max-h-72 overflow-y-auto rounded-lg border border-slate-200 dark:border-slate-800">
          <div v-for="g in visibleGroups" :key="g.key">
            <!-- 스위트(1단계) -->
            <div class="sticky top-0 z-10 flex items-center gap-2 bg-slate-50 px-3 py-1.5 dark:bg-slate-800">
              <button
                type="button"
                class="flex h-4 w-4 shrink-0 items-center justify-center rounded text-slate-400 hover:text-slate-600 disabled:opacity-40 dark:text-slate-500 dark:hover:text-slate-300"
                :aria-expanded="!isCollapsed(g)"
                :aria-label="isCollapsed(g) ? $t('testrun.modal.expandSuite', { name: g.name }) : $t('testrun.modal.collapseSuite', { name: g.name })"
                :disabled="searching"
                @click="toggleCollapsed(g.key)"
              >
                <ChevronDown :class="['h-3.5 w-3.5 transition-transform', isCollapsed(g) && '-rotate-90']" />
              </button>
              <label class="flex min-w-0 flex-1 cursor-pointer items-center gap-2">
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
            </div>
            <!-- 케이스(2단계): 스위트 체크박스 아래로 들여 쓰고 세로선으로 소속을 보인다 -->
            <div v-show="!isCollapsed(g)" class="ml-[1.4rem] border-l border-slate-200 dark:border-slate-700">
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
              <span class="min-w-0 flex-1 truncate text-sm text-slate-700 dark:text-slate-200">{{ c.title }}</span>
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
        @click="emit('close')"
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
