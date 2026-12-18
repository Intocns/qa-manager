<script setup lang="ts">
import RunFlowCanvas from '~/components/feature/testing/RunFlowCanvas.vue'
import type { FlowCard } from '~/components/feature/testing/RunFlowCanvas.vue'
import { combineResults, executedCount, itemStats } from '~/utils/testRunMetrics'
import type { RunFlow, TestRunCase, TestRunSuite } from '~/types/api'

/** 실행 화면의 흐름 탭 — 시나리오마다 케이스별 진행 수와 종합 결과. 줄을 누르면 그 시나리오로 간다. */
const props = defineProps<{ flow: RunFlow; suites: TestRunSuite[]; cases: TestRunCase[] }>()
const emit = defineEmits<{ selectSuite: [id: number] }>()
const { t } = useI18n()

const progress = (items: TestRunCase[]) => {
  const s = itemStats(items)
  return `${executedCount(s)}/${s.total}`
}
const cards = computed(() => new Map(props.flow.nodes.flatMap((n): [number, FlowCard][] => {
  if (n.type !== 'scenario') return []
  const rows = props.suites.filter((s) => s.flowNode === n.id)
  if (rows.length === 0) return []
  const lines = rows.map((s) => {
    const items = props.cases.filter((c) => c.runSuiteId === s.id)
    return { label: s.branchLabel ?? t('testrun.flow.panel.once'), text: progress(items), rowId: s.id, result: combineResults(items.map((c) => c.result)) }
  })
  const ids = new Set(rows.map((s) => s.id))
  const total = progress(props.cases.filter((c) => c.runSuiteId != null && ids.has(c.runSuiteId)))
  return [[n.suiteId, { name: rows[0]!.name, count: t('testrun.flow.executed', { progress: total }), lines }]]
})))
</script>

<template>
  <div>
    <p class="mb-2 text-xs text-slate-500 dark:text-slate-400">{{ $t('testrun.flow.progressHint') }}</p>
    <RunFlowCanvas :flow="flow" :cards="cards" readonly @open="emit('selectSuite', $event)" />
  </div>
</template>
