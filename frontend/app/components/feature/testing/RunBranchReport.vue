<script setup lang="ts">
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import { branchRows } from '~/utils/runFlow'
import { combinedByCase, combineResults, resultStats } from '~/utils/testRunMetrics'
import type { RunFlow, TestRunCase, TestRunSuite } from '~/types/api'

/** 분기마다 케이스별 결과 표 — TC 단위로 OS 결과를 합쳐 센다. */
const props = defineProps<{ flow: RunFlow; suites: TestRunSuite[]; cases: TestRunCase[] }>()
const { t } = useI18n()

const itemsOf = (rowIds: number[]) => props.cases.filter((c) => c.runSuiteId != null && rowIds.includes(c.runSuiteId))
const tables = computed(() => branchRows(props.flow, props.suites).map((f) => {
  const rows = f.branches.map((b) => {
    const results = combinedByCase(itemsOf(b.rowIds))
    const s = resultStats(results)
    return { id: b.id, label: b.label, total: s.total, pass: s.pass, fail: s.fail, blocked: s.blocked, other: s.skip + s.nt + s.na, pending: s.pending, result: combineResults(results) }
  })
  const shown = new Set(f.branches.flatMap((b) => b.rowIds))
  const outside = combinedByCase(props.cases.filter((c) => c.runSuiteId == null || !shown.has(c.runSuiteId))).length
  // Skip·NT·NA 가 있을 때만 「기타」 열을 더해 TC 수와 맞춘다
  const cols = (['total', 'pass', 'fail', 'blocked', 'other', 'pending'] as const).filter((k) => k !== 'other' || rows.some((r) => r.other > 0))
  return { id: f.forkId, name: f.name, rows, outside, cols }
}))
const colLabel = (k: 'total' | 'pass' | 'fail' | 'blocked' | 'other' | 'pending') =>
  (k === 'total' ? 'TC' : k === 'other' || k === 'pending' ? t(`testrun.report.${k}`) : t(`testrun.suite.metric.${k}`))
</script>

<template>
  <section class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
    <h2 class="px-5 pt-5 text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.report.byBranch') }}</h2>
    <p class="mt-0.5 px-5 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.report.byBranchHint') }}</p>
    <div v-for="f in tables" :key="f.id" class="mt-3">
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-y border-slate-100 bg-slate-50 text-slate-500 dark:border-slate-800 dark:bg-slate-800/50 dark:text-slate-400">
            <tr>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ f.name }}</th>
              <th v-for="k in f.cols" :key="k" class="whitespace-nowrap px-3 py-2.5 text-right font-medium">{{ colLabel(k) }}</th>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ $t('testrun.report.colResult') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in f.rows" :key="r.id" class="border-b border-slate-50 last:border-b-0 dark:border-slate-800">
              <th scope="row" class="px-5 py-2.5 text-left font-medium text-slate-700 dark:text-slate-200">{{ r.label }}</th>
              <td
                v-for="k in f.cols"
                :key="k"
                :class="['px-3 py-2.5 text-right tabular-nums', k === 'fail' && r.fail > 0 ? 'font-semibold text-rose-600 dark:text-rose-400' : 'text-slate-600 dark:text-slate-300']"
              >{{ r[k] }}</td>
              <td class="whitespace-nowrap px-5 py-2.5"><TestResultBadge v-if="r.total > 0" :result="r.result" /><template v-else>—</template></td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="f.outside > 0" class="px-5 py-2 text-2xs text-slate-500 dark:text-slate-400">{{ $t('testrun.report.branchOutside', { name: f.name, n: f.outside }) }}</p>
    </div>
  </section>
</template>
