<script setup lang="ts">
import { Search, X } from '@lucide/vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { QA_STATUS_KEYS, useSelectOptions } from '~/composables/useSelectOptions'
import { isProjectQaFiltering, type ProjectQaFilter } from '~/utils/projectQaFilter'
import type { Member, ProjectUpdate, QaPriority, QaStatus } from '~/types/api'

/**
 * 프로젝트 개요의 QA 필터 바. '업데이트별'·'목록' 두 보기가 함께 쓴다(업데이트 선택은 '목록'에서만).
 * 상태는 여기서 갖지 않는다 — 상위가 URL 쿼리에서 읽어 내려주고, 바뀐 부분만 patch 로 올린다.
 */
const props = defineProps<{
  filter: ProjectQaFilter
  updates: ProjectUpdate[]
  members: Member[]
  /** 상태 칩에 보일 건수 — 상태를 뺀 나머지 조건을 적용한 결과 기준 */
  statusCounts: Record<QaStatus, number>
  resultCount: number
  hideReleased: boolean
  showMineOnly: boolean
  showUpdate: boolean
}>()
const emit = defineEmits<{
  patch: [patch: Partial<ProjectQaFilter>]
  reset: []
  'update:hideReleased': [value: boolean]
}>()

const { t } = useI18n()
const { priority } = useSelectOptions()

/* 검색어는 입력 즉시 URL 을 바꾸지 않고 잠깐 모았다가 올린다. 밖에서 바뀌면(초기화·뒤로 가기) 입력칸도 따라간다. */
const searchText = ref(props.filter.search)
watch(() => props.filter.search, (v) => { if (v !== searchText.value) searchText.value = v })
const pushSearch = useDebounceFn(() => {
  if (searchText.value !== props.filter.search) emit('patch', { search: searchText.value })
}, 200)
watch(searchText, pushSearch)

/** 색상은 StatusBadge 와 동일 */
const STATUS_CLS: Record<QaStatus, string> = {
  needs_fix: 'border-rose-200 bg-rose-50 text-rose-600 dark:border-rose-500/30 dark:bg-rose-500/10 dark:text-rose-400',
  in_progress: 'border-blue-200 bg-blue-50 text-blue-600 dark:border-blue-500/30 dark:bg-blue-500/10 dark:text-blue-400',
  fix_done: 'border-amber-200 bg-amber-50 text-amber-600 dark:border-amber-500/30 dark:bg-amber-500/10 dark:text-amber-400',
  confirmed: 'border-emerald-200 bg-emerald-50 text-emerald-600 dark:border-emerald-500/30 dark:bg-emerald-500/10 dark:text-emerald-400',
  on_hold: 'border-slate-300 bg-slate-100 text-slate-700 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-200',
  needs_recheck: 'border-purple-200 bg-purple-50 text-purple-600 dark:border-purple-500/30 dark:bg-purple-500/10 dark:text-purple-400',
}
const IDLE_CLS = 'border-slate-200 bg-white text-slate-500 hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-400 dark:hover:bg-slate-800/60'

function toggleStatus(s: QaStatus) {
  const on = props.filter.statuses.includes(s)
  emit('patch', { statuses: on ? props.filter.statuses.filter((x) => x !== s) : [...props.filter.statuses, s] })
}

/** 긴급 → 낮음 순 */
const priorityOptions = computed<{ value: QaPriority | 'all'; label: string }[]>(() => [
  { value: 'all', label: t('qa.filter.allPriorities') },
  ...[...priority.value].reverse(),
])
const updateOptions = computed(() => [
  { value: 'all', label: t('qa.filter.allUpdates') },
  ...props.updates.map((u) => ({ value: String(u.id), label: `${u.version} - ${u.title}` })),
])

const filtering = computed(() => isProjectQaFiltering(props.filter))
</script>

<template>
  <div class="mb-3 flex flex-col gap-2.5 rounded-xl border border-slate-200 bg-white p-3 dark:border-slate-800 dark:bg-slate-900">
    <div class="flex flex-wrap items-center gap-2">
      <div class="relative min-w-52 flex-1 sm:max-w-xs">
        <Search class="absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400 dark:text-slate-500" />
        <input
          v-model="searchText"
          type="search"
          :placeholder="$t('project.filter.searchPlaceholder')"
          :aria-label="$t('project.filter.searchPlaceholder')"
          class="w-full rounded-md border border-slate-200 py-1.5 pl-8 pr-2.5 text-sm focus:border-emerald-300 focus:outline-none focus:ring-2 focus:ring-emerald-200 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500 dark:focus:ring-emerald-500/20"
        />
      </div>
      <div class="flex flex-wrap items-center gap-1.5" role="group" :aria-label="$t('qa.fields.status')">
        <button
          v-for="s in QA_STATUS_KEYS"
          :key="s"
          type="button"
          :aria-pressed="filter.statuses.includes(s)"
          :class="[
            'inline-flex items-center gap-1 whitespace-nowrap rounded-full border px-2.5 py-1 text-xs font-medium transition',
            filter.statuses.includes(s) ? STATUS_CLS[s] : IDLE_CLS,
          ]"
          @click="toggleStatus(s)"
        >
          {{ $t('common.qaStatus.' + s) }}
          <span class="tabular-nums opacity-70">{{ statusCounts[s] }}</span>
        </button>
      </div>
    </div>

    <div class="flex flex-wrap items-center gap-2 text-xs">
      <AppSelect
        class="min-w-32"
        :model-value="filter.priority"
        :options="priorityOptions"
        @update:model-value="(v) => emit('patch', { priority: v })"
      />
      <AppSelect
        v-if="showUpdate"
        class="min-w-36 max-w-64"
        :model-value="filter.updateId"
        :options="updateOptions"
        searchable
        @update:model-value="(v) => emit('patch', { updateId: v })"
      />
      <div class="min-w-40">
        <AppSelect
          :model-value="filter.testerId"
          searchable
          clearable
          :options="members"
          :key-fn="(m: Member) => m.id"
          :label-fn="(m: Member) => $t('qa.list.testerOption', { name: m.name })"
          :search-fn="(m: Member) => m.role ?? ''"
          :search-placeholder="$t('qa.list.searchTester')"
          :placeholder="$t('qa.list.allTesters')"
          @update:model-value="(v) => emit('patch', { testerId: v })"
        />
      </div>
      <div class="min-w-40">
        <AppSelect
          :model-value="filter.assigneeId"
          searchable
          clearable
          :options="members"
          :key-fn="(m: Member) => m.id"
          :label-fn="(m: Member) => $t('qa.list.assigneeOption', { name: m.name })"
          :search-fn="(m: Member) => m.role ?? ''"
          :search-placeholder="$t('qa.list.searchAssignee')"
          :placeholder="$t('qa.list.allAssignees')"
          @update:model-value="(v) => emit('patch', { assigneeId: v })"
        />
      </div>
      <label v-if="showMineOnly" class="flex cursor-pointer select-none items-center gap-1.5 font-medium text-slate-500 dark:text-slate-400">
        <input
          type="checkbox"
          :checked="filter.mineOnly"
          class="h-3.5 w-3.5 rounded border-slate-300 text-blue-500 focus:ring-blue-400 dark:border-slate-600 dark:bg-slate-900"
          @change="emit('patch', { mineOnly: ($event.target as HTMLInputElement).checked })"
        />
        {{ $t('project.stats.myOnly') }}
      </label>
      <label class="flex cursor-pointer select-none items-center gap-1.5 font-medium text-slate-500 dark:text-slate-400">
        <input
          type="checkbox"
          :checked="hideReleased"
          class="h-3.5 w-3.5 rounded border-slate-300 text-blue-500 focus:ring-blue-400 dark:border-slate-600 dark:bg-slate-900"
          @change="emit('update:hideReleased', ($event.target as HTMLInputElement).checked)"
        />
        {{ $t('project.updates.hideReleased') }}
      </label>

      <span class="ml-auto whitespace-nowrap tabular-nums text-slate-400 dark:text-slate-500">{{ $t('qa.list.totalCount', resultCount) }}</span>
      <button
        v-if="filtering"
        type="button"
        class="inline-flex items-center gap-1 whitespace-nowrap rounded-md px-2 py-1 font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-800 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-slate-100"
        @click="emit('reset')"
      >
        <X class="h-3.5 w-3.5" /> {{ $t('project.filter.reset') }}
      </button>
    </div>
  </div>
</template>
