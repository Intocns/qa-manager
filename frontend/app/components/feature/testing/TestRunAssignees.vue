<script setup lang="ts">
import { Info, Lock } from '@lucide/vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { suiteTitle } from '~/utils/caseRows'
import { PLATFORM_KEYS, platformKey, platformOf, suiteOwner } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'
import type { Member, TestAssigneesRequest, TestRunCase, TestRunSuite } from '~/types/api'

/** 런 상세 「담당자」 탭 — 시나리오별 담당자(정은 OS마다, 부)·확인자를 한눈에 보고, 칸마다 또는 한 번에 지정한다. */
const props = defineProps<{ runId: number; suites: TestRunSuite[]; cases: TestRunCase[]; members: Member[]; readonly: boolean }>()
const emit = defineEmits<{ saved: [suites: TestRunSuite[]]; selectSuite: [id: number] }>()

const testing = useTesting()
const { t } = useI18n()

const platformLabel = usePlatformLabel()

const ROLES = ['ownerSubId', 'reviewerId'] as const
type Role = (typeof ROLES)[number]
/** 일괄 지정의 "그대로" — 요청에 넣지 않는다 */
const KEEP = -1
/** API 에서 0 = 지정 해제 */
const NONE = 0

/** 이 런에 있는 OS — 담당자(정) 칸을 하나씩 둔다 */
const keysOf = (s: TestRunSuite) => s.owners.map((o) => platformKey(o.platform))
const ownerKeys = computed(() => {
  const set = new Set(props.suites.flatMap(keysOf))
  return PLATFORM_KEYS.filter((k) => set.has(k))
})
const ownerLabel = (k: PlatformKey) =>
  (ownerKeys.value.length === 1 && k === 'COMMON' ? t('testrun.suite.ownerMainId') : `${t('testrun.suite.ownerMainId')} · ${platformLabel(k)}`)

const memberOptions = computed(() => [
  { value: NONE, label: t('testrun.owner.none') },
  ...props.members.map((m) => ({ value: m.id, label: m.name })),
])
const bulkOptions = computed(() => [{ value: KEEP, label: t('testrun.assignees.keep') }, ...memberOptions.value])

const rows = computed(() => props.suites.map((suite) => {
  const items = props.cases.filter((c) => c.runSuiteId === suite.id)
  return { suite, total: items.length, executed: items.filter((c) => c.result !== 'PENDING').length }
}))
const unsortedCount = computed(() => new Set(props.cases.filter((c) => c.runSuiteId == null).map((c) => c.caseId ?? `r${c.id}`)).size)

const saving = ref(false)
const error = ref<string | null>(null)
async function assign(body: TestAssigneesRequest) {
  saving.value = true
  error.value = null
  try {
    emit('saved', await testing.assignRunSuites(props.runId, body))
    return true
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.detail.saveFailed')
    return false
  } finally {
    saving.value = false
  }
}
function setOne(suite: TestRunSuite, role: Role, value: number) {
  if ((suite[role] ?? NONE) !== value) void assign({ runSuiteIds: [suite.id], [role]: value })
}
function setOwner(suite: TestRunSuite, k: PlatformKey, value: number) {
  if ((suiteOwner(suite, k) ?? NONE) !== value) {
    void assign({ runSuiteIds: [suite.id], owners: [{ platform: platformOf(k), memberId: value }] })
  }
}

/* ─── 일괄 지정 ─── */
const checked = ref<number[]>([])
const allChecked = computed(() => props.suites.length > 0 && checked.value.length === props.suites.length)
function toggleAll() {
  checked.value = allChecked.value ? [] : props.suites.map((s) => s.id)
}
const bulk = reactive<Record<Role, number>>({ ownerSubId: KEEP, reviewerId: KEEP })
const bulkOwners = reactive<Record<PlatformKey, number>>({ PC: KEEP, ANDROID: KEEP, IOS: KEEP, COMMON: KEEP })
/** 선택한 시나리오에 있는 OS만 고를 수 있다 */
const bulkKeys = computed(() => {
  const set = new Set(props.suites.filter((s) => checked.value.includes(s.id)).flatMap(keysOf))
  return ownerKeys.value.filter((k) => set.has(k))
})
const bulkOwnerValues = computed(() => bulkKeys.value.filter((k) => bulkOwners[k] !== KEEP)
  .map((k) => ({ platform: platformOf(k), memberId: bulkOwners[k] })))
const canApply = computed(() => checked.value.length > 0 && (bulkOwnerValues.value.length > 0 || ROLES.some((r) => bulk[r] !== KEEP)))
async function applyBulk() {
  if (!canApply.value || saving.value) return
  const body: TestAssigneesRequest = { runSuiteIds: checked.value }
  for (const r of ROLES) if (bulk[r] !== KEEP) body[r] = bulk[r]
  if (bulkOwnerValues.value.length > 0) body.owners = bulkOwnerValues.value
  if (!(await assign(body))) return
  checked.value = []
  for (const r of ROLES) bulk[r] = KEEP
  for (const k of PLATFORM_KEYS) bulkOwners[k] = KEEP
}

const checkboxCls = 'h-3.5 w-3.5 rounded border-slate-300 text-emerald-600 focus:ring-emerald-500 dark:border-slate-600 dark:bg-slate-900'
</script>

<template>
  <div class="space-y-3">
    <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>
    <p v-if="readonly" class="flex items-center gap-1.5 rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-600 dark:bg-amber-500/10 dark:text-amber-400">
      <Lock class="h-3.5 w-3.5 shrink-0" /> {{ $t('testrun.assignees.closedHint') }}
    </p>
    <p v-if="unsortedCount > 0" class="flex items-center gap-1.5 rounded-md bg-slate-100 px-3 py-2 text-xs text-slate-600 dark:bg-slate-800 dark:text-slate-300">
      <Info class="h-3.5 w-3.5 shrink-0" /> {{ $t('testrun.assignees.unsorted', { n: unsortedCount }) }}
    </p>

    <section class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <p v-if="suites.length === 0" class="px-5 py-10 text-center text-sm text-slate-400 dark:text-slate-500">{{ $t('testrun.assignees.empty') }}</p>
      <template v-else>
        <!-- 일괄 지정 -->
        <form v-if="!readonly" class="flex min-h-13 flex-wrap items-center gap-x-4 gap-y-2 border-b border-slate-100 px-4 py-2 text-xs dark:border-slate-800" @submit.prevent="applyBulk">
          <span v-if="checked.length === 0" class="text-slate-500 dark:text-slate-400">{{ $t('testrun.assignees.bulkHint') }}</span>
          <template v-else>
            <span class="font-semibold text-slate-700 dark:text-slate-200">{{ $t('testrun.assignees.selected', { n: checked.length }) }}</span>
            <label v-for="k in bulkKeys" :key="k" class="flex items-center gap-2">
              <span class="whitespace-nowrap text-slate-500 dark:text-slate-400">{{ ownerLabel(k) }}</span>
              <AppSelect v-model="bulkOwners[k]" class="w-36" :options="bulkOptions" searchable />
            </label>
            <label v-for="r in ROLES" :key="r" class="flex items-center gap-2">
              <span class="whitespace-nowrap text-slate-500 dark:text-slate-400">{{ $t(`testrun.suite.${r}`) }}</span>
              <AppSelect v-model="bulk[r]" class="w-36" :options="bulkOptions" searchable />
            </label>
            <button
              type="submit"
              :disabled="!canApply || saving"
              class="rounded-md bg-emerald-600 px-3 py-1.5 font-medium text-white hover:bg-emerald-700 disabled:cursor-not-allowed disabled:opacity-50"
            >{{ saving ? $t('testrun.assignees.applying') : $t('testrun.assignees.apply') }}</button>
          </template>
        </form>

        <div class="overflow-x-auto">
          <table class="w-full text-left text-xs">
            <thead class="border-b border-slate-100 bg-slate-50 text-slate-500 dark:border-slate-800 dark:bg-slate-800/50 dark:text-slate-400">
              <tr>
                <th v-if="!readonly" class="w-10 py-2.5 pl-4">
                  <input type="checkbox" :class="checkboxCls" :checked="allChecked" :indeterminate="checked.length > 0 && !allChecked" :aria-label="$t('testrun.assignees.selectAll')" @change="toggleAll" />
                </th>
                <th class="whitespace-nowrap px-4 py-2.5 font-medium">{{ $t('testrun.report.colScenario') }}</th>
                <th class="whitespace-nowrap px-3 py-2.5 text-right font-medium">{{ $t('testrun.assignees.items') }}</th>
                <th v-for="k in ownerKeys" :key="k" class="whitespace-nowrap px-3 py-2.5 font-medium">{{ ownerLabel(k) }}</th>
                <th v-for="r in ROLES" :key="r" class="whitespace-nowrap px-3 py-2.5 font-medium">{{ $t(`testrun.suite.${r}`) }}</th>
                <th class="whitespace-nowrap px-4 py-2.5 text-right font-medium">{{ $t('testrun.assignees.progress') }}</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-slate-100 dark:divide-slate-800">
              <tr v-for="{ suite, total, executed } in rows" :key="suite.id">
                <td v-if="!readonly" class="py-2 pl-4">
                  <input v-model="checked" type="checkbox" :value="suite.id" :class="checkboxCls" :aria-label="$t('testrun.assignees.selectRow', { name: suiteTitle(suite) })" />
                </td>
                <td class="min-w-40 px-4 py-2">
                  <button type="button" class="text-left hover:underline" @click="emit('selectSuite', suite.id)">
                    <span v-if="suite.code" class="mr-1 tabular-nums text-slate-400 dark:text-slate-500">{{ suite.code }}</span>
                    <span class="font-medium text-slate-700 dark:text-slate-200">{{ suiteTitle(suite) }}</span>
                  </button>
                </td>
                <td class="px-3 py-2 text-right tabular-nums text-slate-600 dark:text-slate-300">{{ total }}</td>
                <td v-for="k in ownerKeys" :key="k" class="w-44 min-w-36 px-3 py-2">
                  <AppSelect
                    v-if="keysOf(suite).includes(k)"
                    :label="`${suiteTitle(suite)} ${ownerLabel(k)}`"
                    :model-value="suiteOwner(suite, k) ?? NONE"
                    :options="memberOptions"
                    :placeholder="$t('common.state.unknown')"
                    :disabled="readonly || saving"
                    searchable
                    @update:model-value="setOwner(suite, k, $event)"
                  />
                  <span v-else class="px-2.5 text-slate-400 dark:text-slate-500">—</span>
                </td>
                <td v-for="r in ROLES" :key="r" class="w-44 min-w-36 px-3 py-2">
                  <AppSelect
                    :label="`${suiteTitle(suite)} ${$t(`testrun.suite.${r}`)}`"
                    :model-value="suite[r] ?? NONE"
                    :options="memberOptions"
                    :placeholder="$t('common.state.unknown')"
                    :disabled="readonly || saving"
                    searchable
                    @update:model-value="setOne(suite, r, $event)"
                  />
                </td>
                <td class="whitespace-nowrap px-4 py-2 text-right tabular-nums text-slate-600 dark:text-slate-300">{{ executed }}/{{ total }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </section>
  </div>
</template>
