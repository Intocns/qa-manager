<script setup lang="ts">
import { ChevronDown, ChevronRight } from '@lucide/vue'
import AppTooltip from '~/components/base/AppTooltip.vue'
import RunBranchReport from '~/components/feature/testing/RunBranchReport.vue'
import TestOwnerName from '~/components/feature/testing/TestOwnerName.vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import TestSuiteOwners from '~/components/feature/testing/TestSuiteOwners.vue'
import { formatDate } from '~/utils/format'
import { suiteTitle } from '~/utils/caseRows'
import {
  combinedByCase, executedCount, executedPercent, itemStats, needsSub, ownerStats, platformKey, platformKeysOf, resultStats, runMetrics, slotsDiffer,
  suggestSuiteResult, suiteOwner,
} from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'
import type { Member, RunFlow, TestRunCase, TestRunCaseResult, TestRunStats, TestRunSuite } from '~/types/api'

/**
 * 런 결과 보고 (노션 통합테스트 「회차별 결과 보고」 대체).
 * OS별 요약 → 담당자별 결과 → 정·부 불일치 → 결과 분포(TC 합산·플랫폼별) → 대분류별 결과 → 시나리오별 집계 순서.
 */
const props = defineProps<{ cases: TestRunCase[]; suites: TestRunSuite[]; members: Member[]; flow?: RunFlow | null }>()
const emit = defineEmits<{ selectSuite: [id: number]; selectCase: [id: number] }>()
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

/** OS 구분이 없는 런이면 빈 배열. OS 항목과 섞인 런에서만 "공통" 이 들어간다 */
const platformKeys = computed<PlatformKey[]>(() => {
  const keys = platformKeysOf(props.cases)
  return keys.every((k) => k === 'COMMON') ? [] : keys
})
const platformLabel = usePlatformLabel()

/* 0. OS별 요약 — OS 줄은 실행 항목 수, 마지막 줄은 TC 합산 */
interface SummaryRow { label: string; total: number; pass: number; fail: number; blocked: number; other: number; pending: number; progress: number }
function summaryRow(label: string, s: TestRunStats): SummaryRow {
  return { label, total: s.total, pass: s.pass, fail: s.fail, blocked: s.blocked, other: s.skip + s.nt + s.na, pending: s.pending, progress: executedPercent(s) }
}
const ofPlatform = (cs: TestRunCase[], k: PlatformKey) => cs.filter((c) => platformKey(c.platform) === k)
const summaryRows = computed(() => platformKeys.value.map((k) => summaryRow(platformLabel(k), itemStats(ofPlatform(props.cases, k)))))
const combinedRow = computed(() => {
  const m = runMetrics(props.cases)
  return { ...m, label: t('testrun.report.combined'), progress: pct(m.total - m.pending, m.total) }
})
const SUMMARY_COLS = ['total', 'pass', 'fail', 'blocked', 'other', 'pending'] as const
const summaryColLabel = (k: (typeof SUMMARY_COLS)[number]) =>
  (['total', 'other', 'pending'].includes(k) ? t(`testrun.report.${k}`) : t(`testrun.suite.metric.${k}`))

/* 담당자별 — 사람 × 역할 × OS. 맡은 칸의 실행 항목 수 */
const ownerRows = computed(() => {
  const rows = ownerStats(props.cases, props.suites, props.members)
  // 아무도 지정하지 않은 런에서는 「미지정」 줄만 남으므로 보이지 않는다
  return rows.some((r) => r.memberId != null) ? rows.map((r) => ({ ...r, ...summaryRow(platformLabel(r.platform), r.stats) })) : []
})

/* 정·부가 모두 기록했는데 결과가 다른 항목 */
const differing = computed(() => props.cases.filter(slotsDiffer))
/** 케이스 이름이 있는 시나리오만 — 같은 TC 가 케이스마다 있어 제목만으로는 구분되지 않는다 */
function branchTitle(c: TestRunCase) {
  const s = props.suites.find((x) => x.id === c.runSuiteId)
  return s?.branchLabel ? suiteTitle(s) : null
}

/** 보는 기준: TC 합산(플랫폼 결과를 합친 TC 단위) 또는 플랫폼 하나 */
type Basis = 'combined' | PlatformKey
const basis = ref<Basis>('combined')
function results(cs: TestRunCase[], b: Basis): TestRunCaseResult[] {
  return b === 'combined' ? combinedByCase(cs) : ofPlatform(cs, b).map((c) => c.result)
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
const memberName = (id: number | null | undefined) => props.members.find((m) => m.id === id)?.name ?? '—'
/** 담당자(부)가 따로 확인할 항목의 수행 수. 맡은 항목이 없으면 null */
function subProgress(s: TestRunSuite, items: TestRunCase[]) {
  const own = items.filter((c) => needsSub(s, c))
  if (own.length === 0) return null
  const st = resultStats(own.map((c) => c.sub.result))
  return t('testrun.report.subProgress', { name: memberName(s.ownerSubId), executed: executedCount(st), total: st.total })
}
const scenarioRows = computed(() => props.suites.map((s) => {
  const items = props.cases.filter((c) => c.runSuiteId === s.id)
  return {
    suite: s,
    m: runMetrics(items),
    suggested: suggestSuiteResult(items),
    sub: subProgress(s, items),
    // OS 구분이 없는 런은 시나리오 줄과 같은 숫자라 나누지 않는다
    platforms: platformKeys.value.length === 0 ? [] : platformKeysOf(items).map((k) => {
      const st = itemStats(ofPlatform(items, k))
      return { key: k, sub: subProgress(s, ofPlatform(items, k)), st, other: st.skip + st.nt + st.na, tcRate: pct(st.pass + st.fail, st.total) }
    }),
  }
}))
/** 시나리오 아래 OS별 줄을 보일지 */
const showPlatforms = ref(true)
</script>

<template>
  <div class="space-y-4">
    <RunBranchReport v-if="flow" :flow="flow" :suites="suites" :cases="cases" />

    <!-- 0. OS별 요약 -->
    <section v-if="summaryRows.length > 0" class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <h2 class="px-5 pt-5 text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.report.byPlatform') }}</h2>
      <p class="mt-0.5 px-5 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.report.byPlatformHint') }}</p>
      <div class="mt-3 overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-y border-slate-100 bg-slate-50 text-slate-500 dark:border-slate-800 dark:bg-slate-800/50 dark:text-slate-400">
            <tr>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ $t('testrun.report.colPlatform') }}</th>
              <th v-for="k in SUMMARY_COLS" :key="k" class="whitespace-nowrap px-3 py-2.5 text-right font-medium">{{ summaryColLabel(k) }}</th>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ $t('testrun.report.progress') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="(r, i) in [...summaryRows, combinedRow]"
              :key="r.label"
              :class="i === summaryRows.length ? 'border-t border-slate-200 bg-slate-50 font-semibold dark:border-slate-700 dark:bg-slate-800/50' : 'border-b border-slate-50 dark:border-slate-800'"
            >
              <th scope="row" :class="['whitespace-nowrap px-5 py-2.5 text-left text-slate-700 dark:text-slate-200', i === summaryRows.length ? 'font-semibold' : 'font-medium']">{{ r.label }}</th>
              <td
                v-for="k in SUMMARY_COLS"
                :key="k"
                :class="['px-3 py-2.5 text-right tabular-nums', k === 'fail' && r.fail > 0 ? 'font-semibold text-rose-600 dark:text-rose-400' : 'text-slate-600 dark:text-slate-300']"
              >{{ r[k] }}</td>
              <td class="px-5 py-2.5">
                <div class="flex items-center gap-2">
                  <div class="h-1.5 w-24 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
                    <div class="h-full rounded-full bg-emerald-700 dark:bg-emerald-500" :style="{ width: `${r.progress}%` }" />
                  </div>
                  <span class="tabular-nums text-slate-600 dark:text-slate-300">{{ r.progress }}%</span>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- 담당자별 결과 -->
    <section v-if="ownerRows.length > 0" class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <h2 class="px-5 pt-5 text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.report.byOwner') }}</h2>
      <p class="mt-0.5 px-5 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.report.byOwnerHint') }}</p>
      <div class="mt-3 overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-y border-slate-100 bg-slate-50 text-slate-500 dark:border-slate-800 dark:bg-slate-800/50 dark:text-slate-400">
            <tr>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ $t('testrun.report.colOwner') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.report.colRole') }}</th>
              <th v-if="platformKeys.length > 0" class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.report.colPlatform') }}</th>
              <th v-for="k in SUMMARY_COLS" :key="k" class="whitespace-nowrap px-3 py-2.5 text-right font-medium">{{ summaryColLabel(k) }}</th>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ $t('testrun.report.progress') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in ownerRows" :key="`${r.memberId}-${r.slot}-${r.platform}`" class="border-b border-slate-50 last:border-b-0 dark:border-slate-800">
              <th scope="row" class="whitespace-nowrap px-5 py-2.5 text-left font-medium"><TestOwnerName :member-id="r.memberId" :members="members" /></th>
              <td class="whitespace-nowrap px-3 py-2.5 text-slate-500 dark:text-slate-400">{{ $t(`testrun.report.role.${r.slot}`) }}</td>
              <td v-if="platformKeys.length > 0" class="whitespace-nowrap px-3 py-2.5 text-slate-600 dark:text-slate-300">{{ r.label }}</td>
              <td
                v-for="k in SUMMARY_COLS"
                :key="k"
                :class="['px-3 py-2.5 text-right tabular-nums', k === 'fail' && r.fail > 0 ? 'font-semibold text-rose-600 dark:text-rose-400' : 'text-slate-600 dark:text-slate-300']"
              >{{ r[k] }}</td>
              <td class="px-5 py-2.5">
                <div class="flex items-center gap-2">
                  <div class="h-1.5 w-24 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
                    <div class="h-full rounded-full bg-emerald-700 dark:bg-emerald-500" :style="{ width: `${r.progress}%` }" />
                  </div>
                  <span class="tabular-nums text-slate-600 dark:text-slate-300">{{ r.progress }}%</span>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- 정·부 결과가 다른 케이스 -->
    <section v-if="differing.length > 0" class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <h2 class="px-5 pt-5 text-sm font-semibold text-slate-700 dark:text-slate-200">
        {{ $t('testrun.report.differ') }} <span class="tabular-nums text-amber-600 dark:text-amber-400">{{ differing.length }}</span>
      </h2>
      <p class="mt-0.5 px-5 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.report.differHint') }}</p>
      <div class="mt-3 overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-y border-slate-100 bg-slate-50 text-slate-500 dark:border-slate-800 dark:bg-slate-800/50 dark:text-slate-400">
            <tr>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ $t('testrun.report.colCase') }}</th>
              <th v-if="platformKeys.length > 0" class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.report.colPlatform') }}</th>
              <th class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t('testrun.suite.ownerMainId') }}</th>
              <th class="whitespace-nowrap px-5 py-2.5 font-medium">{{ $t('testrun.suite.ownerSubId') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="c in differing"
              :key="c.id"
              class="cursor-pointer border-b border-slate-50 last:border-b-0 hover:bg-slate-50 dark:border-slate-800 dark:hover:bg-slate-800/60"
              @click="emit('selectCase', c.id)"
            >
              <td class="min-w-40 px-5 py-2.5">
                <button type="button" class="text-left font-medium text-slate-700 dark:text-slate-200">{{ c.title }}</button>
                <p v-if="branchTitle(c)" class="mt-0.5 text-2xs text-slate-500 dark:text-slate-400">{{ branchTitle(c) }}</p>
              </td>
              <td v-if="platformKeys.length > 0" class="whitespace-nowrap px-3 py-2.5 text-slate-600 dark:text-slate-300">{{ platformLabel(platformKey(c.platform)) }}</td>
              <td class="px-3 py-2.5"><TestResultBadge :result="c.mainResult" /></td>
              <td class="px-5 py-2.5"><TestResultBadge :result="c.sub.result" /></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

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
      <div class="flex flex-wrap items-start gap-2 px-5 pt-5">
        <div class="min-w-0 flex-1">
          <h2 class="text-sm font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.report.byScenario') }}</h2>
          <p v-if="platformKeys.length > 0" class="mt-0.5 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.report.byScenarioHint') }}</p>
        </div>
        <button
          v-if="platformKeys.length > 0"
          type="button"
          :aria-expanded="showPlatforms"
          class="inline-flex items-center gap-1 rounded-md border border-slate-200 px-2 py-1 text-xs font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
          @click="showPlatforms = !showPlatforms"
        >
          <component :is="showPlatforms ? ChevronDown : ChevronRight" class="h-3.5 w-3.5" />
          {{ showPlatforms ? $t('testrun.report.collapsePlatforms') : $t('testrun.report.expandPlatforms') }}
        </button>
      </div>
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
            <template v-for="{ suite: s, m, suggested, sub, platforms } in scenarioRows" :key="s.id">
            <tr
              class="cursor-pointer border-b border-slate-50 hover:bg-slate-50 dark:border-slate-800 dark:hover:bg-slate-800/60"
              @click="emit('selectSuite', s.id)"
            >
              <td class="max-w-xs px-4 py-2.5">
                <span v-if="s.code" class="mr-1 tabular-nums text-slate-400 dark:text-slate-500">{{ s.code }}</span>
                <span class="font-medium text-slate-700 dark:text-slate-200">{{ suiteTitle(s) }}</span>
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
              <td class="whitespace-nowrap px-3 py-2.5">
                <!-- 아직 정하지 않았으면 케이스 결과를 합친 제안을 흐리게 -->
                <span v-if="s.result === 'PENDING' && suggested !== 'PENDING'" class="inline-flex items-center gap-1 text-slate-400 dark:text-slate-500">
                  {{ $t('testrun.report.suggestion') }} <TestResultBadge :result="suggested" class="opacity-60" />
                </span>
                <TestResultBadge v-else :result="s.result" />
              </td>
              <td class="whitespace-nowrap px-3 py-2.5 text-slate-500 dark:text-slate-400">{{ $t(`testrun.suite.status.${s.status}`) }}</td>
              <td class="whitespace-nowrap px-3 py-2.5 tabular-nums text-slate-500 dark:text-slate-400">{{ s.completedAt ? formatDate(s.completedAt) : '—' }}</td>
              <td class="whitespace-nowrap px-3 py-2.5"><TestSuiteOwners v-if="platforms.length === 0 || !showPlatforms" :suite="s" :members="members" /></td>
              <td class="whitespace-nowrap px-3 py-2.5 text-slate-500 dark:text-slate-400">{{ platforms.length === 0 || !showPlatforms ? sub ?? memberName(s.ownerSubId) : '' }}</td>
              <td class="whitespace-nowrap px-4 py-2.5 text-slate-500 dark:text-slate-400">{{ memberName(s.reviewerId) }}</td>
            </tr>
            <!-- OS별 줄: 실행 항목 수와 그 OS의 담당자(정) -->
            <template v-if="showPlatforms">
              <tr
                v-for="p in platforms"
                :key="p.key"
                class="border-b border-slate-50 bg-slate-50/60 text-slate-500 dark:border-slate-800 dark:bg-slate-800/30 dark:text-slate-400"
              >
                <th scope="row" colspan="2" class="whitespace-nowrap py-1.5 pl-8 pr-4 text-left font-normal">{{ platformLabel(p.key) }}</th>
                <td
                  v-for="(v, i) in [p.st.total, p.st.pass, p.st.fail, p.st.blocked, p.other]"
                  :key="i"
                  :class="['px-3 py-1.5 text-right tabular-nums', i === 2 && v > 0 && 'font-semibold text-rose-600 dark:text-rose-400']"
                >{{ v }}</td>
                <td class="px-3 py-1.5">
                  <div class="flex items-center gap-2">
                    <div class="h-1 w-16 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
                      <div class="h-full rounded-full bg-emerald-700 dark:bg-emerald-500" :style="{ width: `${p.tcRate}%` }" />
                    </div>
                    <span class="tabular-nums">{{ p.tcRate }}%</span>
                  </div>
                </td>
                <td colspan="3" />
                <td class="whitespace-nowrap px-3 py-1.5"><TestOwnerName :member-id="suiteOwner(s, p.key)" :members="members" /></td>
                <td class="whitespace-nowrap px-3 py-1.5 tabular-nums">{{ p.sub ?? '—' }}</td>
                <td />
              </tr>
            </template>
            </template>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
