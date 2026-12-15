<script setup lang="ts">
import AppTooltip from '~/components/base/AppTooltip.vue'
import TestOwnerName from '~/components/feature/testing/TestOwnerName.vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import { formatDate } from '~/utils/format'
import { combinedByCase, PLATFORM_LABELS, runMetrics } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'
import type { Member, TestRunCase, TestRunCaseResult, TestRunSuite } from '~/types/api'

/**
 * 런 결과 보고 (노션 통합테스트 「회차별 결과 보고」 대체).
 * 결과 분포(TC 합산·플랫폼별) → 대분류별 결과 → 시나리오별 집계 순서.
 */
const props = defineProps<{ cases: TestRunCase[]; suites: TestRunSuite[]; members: Member[] }>()
const emit = defineEmits<{ selectSuite: [id: number] }>()
const { t } = useI18n()

/*
 * 결과 색 — 고정 순서. 색 있는 5개(Pass·Fail·Block·NA·NT)는 dataviz validate_palette 로 라이트(흰 배경)·다크(slate-900)
 * 둘 다 CVD·명도 검사를 통과한 조합이다. 순서를 바꾸면 인접 색 구분이 깨질 수 있으니 다시 검증한다.
 * Skip·미수행은 일부러 회색(중립)으로 둔다.
 */
const SEGMENTS: { key: TestRunCaseResult; cls: string }[] = [
  { key: 'PASS', cls: 'bg-emerald-700 dark:bg-emerald-500' },
  { key: 'FAIL', cls: 'bg-rose-400 dark:bg-rose-600' },
  { key: 'BLOCKED', cls: 'bg-amber-500 dark:bg-amber-600' },
  { key: 'NA', cls: 'bg-violet-500' },
  { key: 'NT', cls: 'bg-orange-700 dark:bg-orange-600' },
  { key: 'SKIP', cls: 'bg-slate-400 dark:bg-slate-500' },
  { key: 'PENDING', cls: 'bg-slate-200 dark:bg-slate-700' },
]
const resultLabel = (r: TestRunCaseResult) => (r === 'NT' || r === 'NA' ? r : t(`testrun.result.${r.toLowerCase()}`))

interface Bar { label: string; total: number; parts: { key: TestRunCaseResult; cls: string; n: number }[] }
function bar(label: string, results: TestRunCaseResult[]): Bar {
  return {
    label,
    total: results.length,
    parts: SEGMENTS.map((s) => ({ ...s, n: results.filter((r) => r === s.key).length })).filter((p) => p.n > 0),
  }
}
const pct = (a: number, b: number) => (b > 0 ? Math.round((a / b) * 100) : 0)

const platforms = computed(() =>
  (['IOS', 'ANDROID', 'PC'] as const).filter((p) => props.cases.some((c) => c.platform === p)))

/** OS 항목과 공통(OS 구분 없는) 항목이 섞인 런에서만 "공통" 을 따로 보인다 */
const platformKeys = computed<PlatformKey[]>(() =>
  platforms.value.length > 0 && props.cases.some((c) => !c.platform) ? [...platforms.value, 'COMMON'] : platforms.value)
const platformLabel = (p: PlatformKey) => (p === 'COMMON' ? t('testrun.platform.common') : PLATFORM_LABELS[p])

/** 보는 기준: TC 합산(플랫폼 결과를 합친 TC 단위) 또는 플랫폼 하나 */
type Basis = 'combined' | PlatformKey
const basis = ref<Basis>('combined')
function results(cs: TestRunCase[], b: Basis): TestRunCaseResult[] {
  return b === 'combined' ? combinedByCase(cs) : cs.filter((c) => (c.platform ?? 'COMMON') === b).map((c) => c.result)
}

/* 1. 결과 분포 — 합산과 플랫폼별을 한 축(100%)에서 비교 */
const distribution = computed<Bar[]>(() => [
  bar(t('testrun.report.combined'), results(props.cases, 'combined')),
  ...platformKeys.value.map((p) => bar(platformLabel(p), results(props.cases, p))),
])

/* 2. 대분류별 — 개수 축(가장 많은 대분류 기준)으로 길이를 비교 */
const byCategory = computed<Bar[]>(() => {
  const catOf = new Map(props.suites.map((s) => [s.id, s.category]))
  const groups = new Map<string, TestRunCase[]>()
  for (const c of props.cases) {
    const cat = (c.runSuiteId != null ? catOf.get(c.runSuiteId) : null) || t('testrun.report.noCategory')
    groups.set(cat, [...(groups.get(cat) ?? []), c])
  }
  return [...groups.entries()].map(([cat, cs]) => bar(cat, results(cs, basis.value)))
})
const categoryMax = computed(() => Math.max(1, ...byCategory.value.map((b) => b.total)))

/* 3. 시나리오별 집계 */
const memberName = (id: number | null) => props.members.find((m) => m.id === id)?.name ?? '—'
const scenarioRows = computed(() => props.suites.map((s) => ({
  suite: s,
  m: runMetrics(props.cases.filter((c) => c.runSuiteId === s.id)),
})))
</script>

<template>
  <div class="space-y-4">
    <!-- 범례 (두 차트 공통) -->
    <ul class="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-slate-500 dark:text-slate-400">
      <li v-for="s in SEGMENTS" :key="s.key" class="inline-flex items-center gap-1.5">
        <span :class="['h-2.5 w-2.5 rounded-sm', s.cls]" />{{ resultLabel(s.key) }}
      </li>
    </ul>

    <div class="grid gap-4 xl:grid-cols-2">
      <!-- 1. 결과 분포 -->
      <section class="rounded-xl border border-slate-200 bg-white p-5 dark:border-slate-800 dark:bg-slate-900">
        <h2 class="text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.report.distribution') }}</h2>
        <p class="mt-0.5 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.report.distributionHint') }}</p>
        <div class="mt-4 space-y-3">
          <div v-for="b in distribution" :key="b.label" class="grid grid-cols-[5rem_1fr_3.5rem] items-center gap-3">
            <span class="truncate text-xs text-slate-600 dark:text-slate-300">{{ b.label }}</span>
            <div class="flex h-4 gap-0.5">
              <AppTooltip
                v-for="p in b.parts"
                :key="p.key"
                :text="$t('testrun.report.segmentTip', { label: resultLabel(p.key), n: p.n, pct: pct(p.n, b.total) })"
                class="h-full"
                :style="{ width: `${(p.n / b.total) * 100}%` }"
              >
                <span :class="['h-full w-full rounded-sm', p.cls]" />
              </AppTooltip>
            </div>
            <span class="text-right text-xs tabular-nums text-slate-500 dark:text-slate-400">{{ $t('testrun.report.count', { n: b.total }) }}</span>
          </div>
        </div>
      </section>

      <!-- 2. 대분류별 결과 -->
      <section class="rounded-xl border border-slate-200 bg-white p-5 dark:border-slate-800 dark:bg-slate-900">
        <div class="flex flex-wrap items-start gap-2">
          <div class="min-w-0 flex-1">
            <h2 class="text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.report.byCategory') }}</h2>
            <p class="mt-0.5 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.report.byCategoryHint') }}</p>
          </div>
          <div class="flex gap-1">
            <button
              v-for="b in (['combined', ...platformKeys] as Basis[])"
              :key="b"
              type="button"
              :class="[
                'rounded-full px-2 py-0.5 text-2xs font-medium transition-colors',
                basis === b
                  ? 'bg-slate-800 text-white dark:bg-slate-200 dark:text-slate-900'
                  : 'bg-slate-100 text-slate-500 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-400 dark:hover:bg-slate-700',
              ]"
              @click="basis = b"
            >{{ b === 'combined' ? $t('testrun.report.combined') : platformLabel(b) }}</button>
          </div>
        </div>
        <div class="mt-4 space-y-3">
          <div v-for="b in byCategory" :key="b.label" class="grid grid-cols-[7rem_1fr_3.5rem] items-center gap-3">
            <span class="truncate text-xs text-slate-600 dark:text-slate-300" :title="b.label">{{ b.label }}</span>
            <div class="flex h-4 gap-0.5" :style="{ width: `${(b.total / categoryMax) * 100}%` }">
              <AppTooltip
                v-for="p in b.parts"
                :key="p.key"
                :text="$t('testrun.report.segmentTip', { label: resultLabel(p.key), n: p.n, pct: pct(p.n, b.total) })"
                class="h-full"
                :style="{ width: `${(p.n / b.total) * 100}%` }"
              >
                <span :class="['h-full w-full rounded-sm', p.cls]" />
              </AppTooltip>
            </div>
            <span class="text-right text-xs tabular-nums text-slate-500 dark:text-slate-400">{{ $t('testrun.report.count', { n: b.total }) }}</span>
          </div>
        </div>
      </section>
    </div>

    <!-- 3. 시나리오별 집계 -->
    <section class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <h2 class="px-5 pt-5 text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.report.byScenario') }}</h2>
      <p v-if="scenarioRows.length === 0" class="px-5 py-10 text-center text-sm text-slate-400 dark:text-slate-500">{{ $t('testrun.report.noScenario') }}</p>
      <div v-else class="mt-3 overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-y border-slate-100 bg-slate-50 text-slate-500 dark:border-slate-800 dark:bg-slate-800/50 dark:text-slate-400">
            <tr>
              <th class="whitespace-nowrap px-4 py-2.5 font-medium">{{ $t('testrun.report.colScenario') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.report.colCategory') }}</th>
              <th v-for="k in (['total', 'pass', 'fail', 'blocked', 'other'] as const)" :key="k" class="whitespace-nowrap px-3 py-2.5 text-right font-medium">{{ $t(`testrun.suite.metric.${k}`) }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.suite.metric.tcRate') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.suite.resultLabel') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.suite.statusLabel') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.suite.completedAt') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.suite.ownerMainId') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.suite.ownerSubId') }}</th>
              <th class="whitespace-nowrap px-4 py-2.5 font-medium">{{ $t('testrun.suite.reviewerId') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="{ suite: s, m } in scenarioRows"
              :key="s.id"
              class="cursor-pointer border-b border-slate-50 hover:bg-slate-50 dark:border-slate-800 dark:hover:bg-slate-800/60"
              @click="emit('selectSuite', s.id)"
            >
              <td class="max-w-xs px-4 py-2.5">
                <span v-if="s.code" class="mr-1 tabular-nums text-slate-400 dark:text-slate-500">{{ s.code }}</span>
                <span class="font-medium text-slate-700 dark:text-slate-200">{{ s.name }}</span>
              </td>
              <td class="whitespace-nowrap px-3 py-2.5 text-slate-500 dark:text-slate-400">{{ s.category || '—' }}</td>
              <td class="px-3 py-2.5 text-right tabular-nums text-slate-600 dark:text-slate-300">{{ m.total }}</td>
              <td class="px-3 py-2.5 text-right tabular-nums text-slate-600 dark:text-slate-300">{{ m.pass }}</td>
              <td :class="['px-3 py-2.5 text-right tabular-nums', m.fail ? 'font-semibold text-slate-800 dark:text-slate-100' : 'text-slate-600 dark:text-slate-300']">{{ m.fail }}</td>
              <td class="px-3 py-2.5 text-right tabular-nums text-slate-600 dark:text-slate-300">{{ m.blocked }}</td>
              <td class="px-3 py-2.5 text-right tabular-nums text-slate-600 dark:text-slate-300">{{ m.other }}</td>
              <td class="px-3 py-2.5">
                <div class="flex items-center gap-2">
                  <div class="h-1.5 w-16 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
                    <div class="h-full rounded-full bg-emerald-700 dark:bg-emerald-500" :style="{ width: `${m.tcRate}%` }" />
                  </div>
                  <span class="tabular-nums text-slate-600 dark:text-slate-300">{{ m.tcRate }}%</span>
                </div>
              </td>
              <td class="px-3 py-2.5"><TestResultBadge :result="s.result" /></td>
              <td class="whitespace-nowrap px-3 py-2.5 text-slate-500 dark:text-slate-400">{{ $t(`testrun.suite.status.${s.status}`) }}</td>
              <td class="whitespace-nowrap px-3 py-2.5 tabular-nums text-slate-500 dark:text-slate-400">{{ s.completedAt ? formatDate(s.completedAt) : '—' }}</td>
              <td class="whitespace-nowrap px-3 py-2.5"><TestOwnerName :member-id="s.ownerMainId" :members="members" /></td>
              <td class="whitespace-nowrap px-3 py-2.5 text-slate-500 dark:text-slate-400">{{ memberName(s.ownerSubId) }}</td>
              <td class="whitespace-nowrap px-4 py-2.5 text-slate-500 dark:text-slate-400">{{ memberName(s.reviewerId) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
