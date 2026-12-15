<script setup lang="ts">
import { Pin, PinOff } from '@lucide/vue'
import StatusBadge from '~/components/base/StatusBadge.vue'
import type { ProjectUpdate } from '~/types/api'

/** 프로젝트 개요 왼쪽의 업데이트 목록. 고른 업데이트의 QA 가 오른쪽에 나온다. */
defineProps<{
  /** 보일 순서대로 (고정한 업데이트가 앞) */
  updates: ProjectUpdate[]
  selectedId: number | 'all' | null
  /** '모든 업데이트' 줄에 보일 QA 수. 없으면 줄을 보이지 않는다('목록' 보기에서만 쓴다) */
  allCount?: number
  pinnedIds: Set<number>
  /** 업데이트 id → QA 수. matched 는 필터가 걸렸을 때 조건에 맞는 수 */
  qaCounts: Map<number, { total: number; matched?: number }>
  runCounts: Map<number, number>
}>()
const emit = defineEmits<{ select: [updateId: number | 'all']; togglePin: [updateId: number] }>()
</script>

<template>
  <nav
    :aria-label="$t('project.updateList.label')"
    class="max-h-72 overflow-y-auto rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900 lg:max-h-none"
  >
    <ul class="divide-y divide-slate-100 dark:divide-slate-800">
      <li v-if="allCount != null">
        <button
          type="button"
          :aria-current="selectedId === 'all' ? 'true' : undefined"
          :class="[
            'flex w-full items-center justify-between gap-2 border-l-4 px-3 py-3 text-left transition',
            selectedId === 'all'
              ? 'border-emerald-500 bg-emerald-50/60 dark:border-emerald-400 dark:bg-emerald-500/10'
              : 'border-transparent hover:bg-slate-50 dark:hover:bg-slate-800/60',
          ]"
          @click="emit('select', 'all')"
        >
          <span class="text-sm font-medium text-slate-800 dark:text-slate-100">{{ $t('qa.filter.allUpdates') }}</span>
          <span class="text-2xs tabular-nums text-slate-400 dark:text-slate-500">{{ $t('project.updateList.qa', { n: allCount }) }}</span>
        </button>
      </li>
      <li v-for="u in updates" :key="u.id" class="relative">
        <button
          type="button"
          :aria-current="u.id === selectedId ? 'true' : undefined"
          :class="[
            'block w-full border-l-4 py-3 pl-3 pr-11 text-left transition',
            u.id === selectedId
              ? 'border-emerald-500 bg-emerald-50/60 dark:border-emerald-400 dark:bg-emerald-500/10'
              : 'border-transparent hover:bg-slate-50 dark:hover:bg-slate-800/60',
          ]"
          @click="emit('select', u.id)"
        >
          <span class="flex items-center gap-2">
            <span class="truncate rounded bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-600 dark:bg-slate-800 dark:text-slate-300">{{ u.version }}</span>
            <StatusBadge :status="u.status" class="shrink-0" />
          </span>
          <span class="mt-1.5 line-clamp-2 text-sm font-medium text-slate-800 dark:text-slate-100">{{ u.title }}</span>
          <span class="mt-1 block text-2xs tabular-nums text-slate-400 dark:text-slate-500">
            {{ qaCounts.get(u.id)?.matched != null
              ? $t('project.updateList.qaMatched', { n: qaCounts.get(u.id)!.matched!, total: qaCounts.get(u.id)!.total })
              : $t('project.updateList.qa', { n: qaCounts.get(u.id)?.total ?? 0 }) }}
            · {{ $t('project.updateList.runs', { n: runCounts.get(u.id) ?? 0 }) }}
          </span>
        </button>
        <button
          type="button"
          :aria-pressed="pinnedIds.has(u.id)"
          :aria-label="$t(pinnedIds.has(u.id) ? 'project.updateList.unpin' : 'project.updateList.pin', { name: u.version })"
          :title="$t(pinnedIds.has(u.id) ? 'project.header.unpin' : 'project.header.pin')"
          :class="[
            'absolute right-2 top-2 inline-flex h-7 w-7 items-center justify-center rounded-md transition hover:bg-slate-100 dark:hover:bg-slate-800',
            pinnedIds.has(u.id)
              ? 'text-emerald-600 dark:text-emerald-400'
              : 'text-slate-300 hover:text-slate-600 dark:text-slate-600 dark:hover:text-slate-300',
          ]"
          @click="emit('togglePin', u.id)"
        >
          <component :is="pinnedIds.has(u.id) ? Pin : PinOff" class="h-3.5 w-3.5" />
        </button>
      </li>
    </ul>
  </nav>
</template>
