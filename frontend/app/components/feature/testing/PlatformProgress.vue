<script setup lang="ts">
import { executedCount, platformKey } from '~/utils/testRunMetrics'
import type { TestPlatformStats } from '~/types/api'

/** OS별 진행 — "Android 8/10 · 실패 1". OS 구분이 없는 런(빈 배열)이면 아무것도 그리지 않는다. */
defineProps<{ stats: TestPlatformStats[] }>()
const platformLabel = usePlatformLabel()
</script>

<template>
  <ul v-if="stats.length > 0" class="flex flex-wrap gap-x-3 gap-y-0.5 tabular-nums text-slate-500 dark:text-slate-400">
    <li v-for="s in stats" :key="platformKey(s.platform)" class="whitespace-nowrap">
      {{ $t('testrun.summary.platformProgress', { platform: platformLabel(platformKey(s.platform)), executed: executedCount(s.stats), total: s.stats.total }) }}<span
        v-if="s.stats.fail > 0"
        class="font-medium text-rose-600 dark:text-rose-400"
      > · {{ $t('testrun.summary.platformFail', { n: s.stats.fail }) }}</span>
    </li>
  </ul>
</template>
