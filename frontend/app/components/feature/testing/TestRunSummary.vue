<script setup lang="ts">
import { Copy, ListChecks, Plus } from '@lucide/vue'
import PlatformProgress from '~/components/feature/testing/PlatformProgress.vue'
import type { TestRun } from '~/types/api'
import { executedCount, executedPercent, resultChips } from '~/utils/testRunMetrics'

const props = defineProps<{ runs: TestRun[] }>()
const emit = defineEmits<{ 'new-run': []; duplicate: [run: TestRun] }>()

/** 최근 생성 순으로 표시 */
const sortedRuns = computed(() =>
  [...props.runs].sort((a, b) => (b.createdAt ?? '').localeCompare(a.createdAt ?? '')),
)

const executed = executedCount
const percent = executedPercent
const chips = resultChips
</script>

<template>
  <div class="rounded-lg border border-slate-200 dark:border-slate-800">
    <div class="flex items-center justify-between gap-2 px-3 py-2">
      <span class="inline-flex min-w-0 items-center gap-1.5 text-xs font-semibold text-slate-600 dark:text-slate-300">
        <ListChecks class="h-3.5 w-3.5 shrink-0 text-slate-400 dark:text-slate-500" />
        {{ $t('testrun.summary.title') }}
        <span v-if="runs.length === 0" class="truncate font-normal text-slate-400 dark:text-slate-500">{{ $t('testrun.summary.empty') }}</span>
      </span>
      <button
        type="button"
        class="inline-flex shrink-0 items-center gap-1 rounded-md border border-slate-200 px-2 py-1 text-xs font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
        @click.stop="emit('new-run')"
      >
        <Plus class="h-3.5 w-3.5" /> {{ $t('testrun.summary.newRun') }}
      </button>
    </div>

    <ul v-if="runs.length > 0" class="divide-y divide-slate-100 border-t border-slate-100 dark:divide-slate-800 dark:border-slate-800">
      <li v-for="r in sortedRuns" :key="r.id" class="flex items-center transition hover:bg-slate-50 dark:hover:bg-slate-800/60">
        <NuxtLink
          :to="`/run/${r.id}`"
          class="block min-w-0 flex-1 py-2 pl-3 pr-1"
        >
          <span class="flex items-center gap-2">
          <span class="min-w-0 flex-1 truncate text-xs font-medium text-slate-700 dark:text-slate-200">{{ r.name }}</span>
          <span
            v-if="r.closedAt"
            class="shrink-0 whitespace-nowrap rounded-full bg-slate-100 px-1.5 py-0.5 text-3xs font-medium text-slate-500 dark:bg-slate-800 dark:text-slate-400"
          >{{ $t('testrun.summary.closedBadge') }}</span>
          <span
            v-for="c in chips(r.stats)"
            :key="c.key"
            :class="['shrink-0 whitespace-nowrap rounded-full px-1.5 py-0.5 text-3xs font-medium', c.cls]"
          >{{ $t('testrun.result.' + c.key) }} {{ c.count }}</span>
          <span
            class="flex shrink-0 items-center gap-1.5"
            :title="$t('testrun.summary.progressTitle', { executed: executed(r.stats), total: r.stats.total })"
          >
            <span class="h-1.5 w-20 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
              <span class="block h-full rounded-full bg-emerald-500 dark:bg-emerald-400" :style="{ width: percent(r.stats) + '%' }" />
            </span>
            <span class="text-3xs tabular-nums text-slate-400 dark:text-slate-500">{{ executed(r.stats) }}/{{ r.stats.total }}</span>
          </span>
          </span>
          <PlatformProgress :stats="r.platformStats" class="mt-1 text-3xs" />
        </NuxtLink>
        <button
          type="button"
          class="mr-2 shrink-0 rounded p-1.5 text-slate-400 hover:bg-slate-200/70 hover:text-slate-700 dark:text-slate-500 dark:hover:bg-slate-700 dark:hover:text-slate-200"
          :title="$t('testrun.duplicate.title')"
          :aria-label="$t('testrun.duplicate.buttonFor', { name: r.name })"
          @click="emit('duplicate', r)"
        >
          <Copy class="h-3.5 w-3.5" />
        </button>
      </li>
    </ul>
  </div>
</template>
