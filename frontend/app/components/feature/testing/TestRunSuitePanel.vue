<script setup lang="ts">
import { ChevronLeft, ChevronRight } from '@lucide/vue'
import AppSelect from '~/components/base/AppSelect.vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import type { Member, TestRunCase, TestRunSuite, TestRunSuiteResult, TestRunSuiteStatus } from '~/types/api'
import { suiteTitle } from '~/utils/caseRows'
import { platformKey, platformOf, runMetrics, slotsDiffer, suggestSuiteResult } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'

/** 회차(런)별 시나리오 수행 정보 — 담당자·확인자·상태·결과·날짜와 소속 TC 집계. */
const props = defineProps<{
  suite: TestRunSuite
  cases: TestRunCase[]
  members: Member[]
  readonly: boolean
  /** 흐름에서 앞·뒤 시나리오 */
  prev: TestRunSuite[]
  next: TestRunSuite[]
}>()
const emit = defineEmits<{ saved: [suite: TestRunSuite]; navigate: [id: number] }>()
const platformLabel = usePlatformLabel()

const testing = useTesting()
const { t } = useI18n()

const STATUSES: TestRunSuiteStatus[] = ['NOT_STARTED', 'IN_PROGRESS', 'RETEST', 'DONE']
const RESULTS: TestRunSuiteResult[] = ['PENDING', 'PASS', 'FAIL', 'BLOCKED', 'NT']
const statusOptions = computed(() => STATUSES.map((s) => ({ value: s, label: t(`testrun.suite.status.${s}`) })))
const resultOptions = computed(() => RESULTS.map((r) => ({ value: r, label: t(`testrun.suite.result.${r}`) })))
const memberOptions = computed(() => [
  { value: null as number | null, label: t('testrun.suite.unassigned') },
  ...props.members.map((m) => ({ value: m.id as number | null, label: m.name })),
])

const form = reactive({
  ownerSubId: null as number | null,
  reviewerId: null as number | null,
  status: 'NOT_STARTED' as TestRunSuiteStatus,
  result: 'PENDING' as TestRunSuiteResult,
  note: '',
  startedAt: '',
  completedAt: '',
  reviewedAt: '',
})
const formOf = (s: TestRunSuite): typeof form => ({
  ownerSubId: s.ownerSubId ?? null, reviewerId: s.reviewerId ?? null,
  status: s.status, result: s.result, note: s.note ?? '',
  startedAt: s.startedAt ?? '', completedAt: s.completedAt ?? '', reviewedAt: s.reviewedAt ?? '',
})
/** 실행 항목이 있는 OS마다 담당자(정) 하나 */
type OwnerForm = Partial<Record<PlatformKey, number | null>>
const owners = ref<OwnerForm>({})
const ownersOf = (s: TestRunSuite): OwnerForm => Object.fromEntries(s.owners.map((o) => [platformKey(o.platform), o.memberId ?? null]))
const ownerKeys = computed(() => props.suite.owners.map((o) => platformKey(o.platform)))
const ownerLabel = (k: PlatformKey) =>
  (ownerKeys.value.length === 1 && k === 'COMMON' ? t('testrun.suite.ownerMainId') : `${t('testrun.suite.ownerMainId')} · ${platformLabel(k)}`)
watch(() => props.suite, (s) => {
  Object.assign(form, formOf(s))
  owners.value = ownersOf(s)
}, { immediate: true })
/** 저장하지 않은 내용이 있는지 — 다른 항목으로 옮기기 전에 런 화면이 확인한다 */
const dirty = computed(() => {
  const saved = formOf(props.suite)
  const savedOwners = ownersOf(props.suite)
  return !props.readonly && ((Object.keys(saved) as (keyof typeof form)[]).some((k) => form[k] !== saved[k])
    || ownerKeys.value.some((k) => owners.value[k] !== savedOwners[k]))
})
defineExpose({ dirty })

const metrics = computed(() => runMetrics(props.cases))
/** 케이스 결과를 합친 시나리오 결과 — 제안만 하고 확정은 사람이 한다 */
const suggested = computed(() => suggestSuiteResult(props.cases))
const differCount = computed(() => props.cases.filter(slotsDiffer).length)

const saving = ref(false)
const error = ref<string | null>(null)
async function save() {
  saving.value = true
  error.value = null
  try {
    const saved = await testing.updateRunSuite(props.suite.id, {
      ...form,
      owners: ownerKeys.value.map((k) => ({ platform: platformOf(k), memberId: owners.value[k] ?? null })),
      note: form.note.trim() || null,
      startedAt: form.startedAt || null,
      completedAt: form.completedAt || null,
      reviewedAt: form.reviewedAt || null,
    })
    emit('saved', saved)
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.detail.saveFailed')
  } finally {
    saving.value = false
  }
}

const labelCls = 'block text-xs font-medium text-slate-500 dark:text-slate-400'
const inputCls = 'mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100'
const neighborCls = 'inline-flex max-w-full items-center gap-1 text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100'
</script>

<template>
  <div class="rounded-xl border border-slate-200 bg-white p-5 dark:border-slate-800 dark:bg-slate-900">
    <!-- 흐름: 이전 · 다음 시나리오 -->
    <nav v-if="prev.length > 0 || next.length > 0" class="mb-3 flex items-start justify-between gap-3 text-xs">
      <div class="flex min-w-0 flex-col items-start gap-1">
        <button v-for="s in prev" :key="s.id" type="button" :aria-label="`${$t('testrun.flow.prevScenario')}: ${suiteTitle(s)}`" :class="neighborCls" @click="emit('navigate', s.id)">
          <ChevronLeft class="h-3.5 w-3.5 shrink-0" /><span class="truncate">{{ suiteTitle(s) }}</span>
        </button>
      </div>
      <div class="flex min-w-0 flex-col items-end gap-1">
        <button v-for="s in next" :key="s.id" type="button" :aria-label="`${$t('testrun.flow.nextScenario')}: ${suiteTitle(s)}`" :class="neighborCls" @click="emit('navigate', s.id)">
          <span class="truncate">{{ suiteTitle(s) }}</span><ChevronRight class="h-3.5 w-3.5 shrink-0" />
        </button>
      </div>
    </nav>
    <p v-if="suite.category" class="text-xs text-slate-400 dark:text-slate-500">{{ suite.category }}</p>
    <div class="flex flex-wrap items-center gap-2">
      <h2 class="min-w-0 flex-1 text-base font-semibold text-slate-800 dark:text-slate-100">
        <span v-if="suite.code" class="mr-1.5 text-sm font-normal tabular-nums text-slate-400 dark:text-slate-500">{{ suite.code }}</span>{{ suiteTitle(suite) }}
      </h2>
      <PriorityBadge v-if="suite.priority" :priority="suite.priority" />
    </div>

    <!-- 시나리오 사전조건·예상결과 (런 생성 시점 스냅샷) -->
    <div v-for="f in [
      { k: 'precondition', v: suite.precondition },
      { k: 'expectedResult', v: suite.expectedResult },
    ].filter((x) => x.v)" :key="f.k" class="mt-4">
      <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t(`testrun.suite.${f.k}`) }}</span>
      <p class="mt-1 whitespace-pre-wrap rounded-md bg-slate-50 px-3 py-2 text-sm text-slate-700 dark:bg-slate-800/50 dark:text-slate-200">{{ f.v }}</p>
    </div>

    <!-- 소속 TC 집계 (플랫폼 결과를 TC 단위로 합친 값) -->
    <dl class="mt-4 grid grid-cols-3 gap-2 text-center sm:grid-cols-6">
      <div v-for="m in [
        { k: 'total', v: metrics.total },
        { k: 'pass', v: metrics.pass },
        { k: 'fail', v: metrics.fail },
        { k: 'blocked', v: metrics.blocked },
        { k: 'other', v: metrics.other },
        { k: 'tcRate', v: `${metrics.tcRate}%` },
      ]" :key="m.k" class="rounded-lg bg-slate-50 px-2 py-2 dark:bg-slate-800/50">
        <dt class="text-2xs text-slate-400 dark:text-slate-500">{{ $t(`testrun.suite.metric.${m.k}`) }}</dt>
        <dd class="mt-0.5 text-sm font-semibold tabular-nums text-slate-700 dark:text-slate-200">{{ m.v }}</dd>
      </div>
    </dl>

    <form class="mt-5 space-y-3" @submit.prevent="save">
      <fieldset :disabled="readonly" class="space-y-3">
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-3">
          <label v-for="k in ownerKeys" :key="k" class="block">
            <span :class="labelCls">{{ ownerLabel(k) }}</span>
            <AppSelect v-model="owners[k]" class="mt-1" size="md" :options="memberOptions" />
          </label>
        </div>
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-3">
          <label v-for="k in (['ownerSubId', 'reviewerId'] as const)" :key="k" class="block">
            <span :class="labelCls">{{ $t(`testrun.suite.${k}`) }}</span>
            <AppSelect v-model="form[k]" class="mt-1" size="md" :options="memberOptions" />
          </label>
        </div>
        <!-- 종합 결과 제안 -->
        <div class="flex flex-wrap items-center gap-x-2 gap-y-1 rounded-md bg-slate-50 px-3 py-2 text-xs text-slate-500 dark:bg-slate-800/50 dark:text-slate-400">
          <span class="font-medium">{{ $t('testrun.suite.suggested') }}</span>
          <TestResultBadge :result="suggested" />
          <span v-if="metrics.fail > 0">{{ $t('testrun.suite.suggestedFail', { n: metrics.fail }) }}</span>
          <span v-if="differCount > 0" class="text-amber-600 dark:text-amber-400">{{ $t('testrun.suite.suggestedDiffer', { n: differCount }) }}</span>
          <span v-if="suggested === 'PENDING'">{{ $t('testrun.suite.suggestedPending') }}</span>
          <button
            v-else-if="!readonly && form.result !== suggested"
            type="button"
            class="ml-auto rounded-md border border-slate-200 bg-white px-2 py-1 font-medium text-slate-600 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-300 dark:hover:bg-slate-800"
            @click="form.result = suggested"
          >{{ $t('testrun.suite.apply') }}</button>
          <span v-if="form.result !== 'PENDING' && form.result !== suggested" class="basis-full text-amber-600 dark:text-amber-400">{{ $t('testrun.suite.resultMismatch') }}</span>
        </div>
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <label class="block">
            <span :class="labelCls">{{ $t('testrun.suite.statusLabel') }}</span>
            <AppSelect v-model="form.status" class="mt-1" size="md" :options="statusOptions" />
          </label>
          <label class="block">
            <span :class="labelCls">{{ $t('testrun.suite.resultLabel') }}</span>
            <AppSelect v-model="form.result" class="mt-1" size="md" :options="resultOptions" />
          </label>
        </div>
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-3">
          <label v-for="k in (['startedAt', 'completedAt', 'reviewedAt'] as const)" :key="k" class="block">
            <span :class="labelCls">{{ $t(`testrun.suite.${k}`) }}</span>
            <input v-model="form[k]" type="date" :class="inputCls" />
          </label>
        </div>
        <label class="block">
          <span :class="labelCls">{{ $t('testrun.suite.noteLabel') }}</span>
          <textarea v-model="form.note" rows="3" maxlength="2000" :placeholder="$t('testrun.suite.notePlaceholder')" :class="inputCls" />
        </label>
      </fieldset>
      <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>
      <div v-if="!readonly" class="flex justify-end">
        <button
          type="submit"
          :disabled="saving"
          class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
        >{{ saving ? $t('common.state.saving') : $t('common.actions.save') }}</button>
      </div>
    </form>
  </div>
</template>
