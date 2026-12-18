<script setup lang="ts">
import { ArrowDown, ArrowUp, GitFork, Plus, Trash2 } from '@lucide/vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { basisOptions, BRANCH_LABEL_MAX, FORK_NAME_MAX, linkTargets, nodeVariants } from '~/utils/runFlow'
import type { FlowPort } from '~/utils/runFlow'
import type { PlatformKey } from '~/utils/testRunMetrics'
import type { RunFlow, RunFlowFork, RunFlowNode, RunFlowScenario } from '~/types/api'

/** 흐름에서 고른 카드의 설정 — 끌지 않고도 잇고, 분기를 넣고, 케이스별로 나눈다. */
const props = defineProps<{
  flow: RunFlow
  node: RunFlowNode
  nameOf: (n: RunFlowNode) => string
  /** 고른 시나리오를 실행할 OS */
  platforms: PlatformKey[]
  ownerOf: (suiteId: number, branchKey: string, key: PlatformKey) => number
  memberOptions: { value: number; label: string }[]
}>()
const emit = defineEmits<{
  next: [from: FlowPort, to: string | null]
  addFork: [from: FlowPort]
  scenario: [patch: Partial<Pick<RunFlowScenario, 'basis' | 'skip'>>]
  fork: [patch: Partial<Pick<RunFlowFork, 'name' | 'branches'>>]
  addBranch: []
  removeFork: []
  remove: [suiteId: number]
  owner: [suiteId: number, branchKey: string, key: PlatformKey, memberId: number]
}>()

const { t } = useI18n()
const platformLabel = usePlatformLabel()

const scenario = computed(() => (props.node.type === 'scenario' ? props.node : null))
const fork = computed(() => (props.node.type === 'fork' ? props.node : null))

/* ─── 다음 ─── */
const nextOptions = computed(() => {
  const ids = new Set(linkTargets(props.flow, props.node.id))
  return [
    { value: null as string | null, label: t('testrun.flow.panel.end') },
    ...props.flow.nodes.filter((n) => ids.has(n.id)).map((n) => ({ value: n.id as string | null, label: props.nameOf(n) })),
  ]
})
const nextOf = (branchId?: string) =>
  props.flow.edges.find((e) => e.source === props.node.id && (e.branchId ?? '') === (branchId ?? ''))?.target ?? null

/* ─── 케이스별 수행 ─── */
const options = computed(() => {
  const ids = scenario.value ? basisOptions(props.flow, props.node.id) : []
  return ids.map((id) => props.flow.nodes.find((n): n is RunFlowFork => n.id === id)!)
})
/** 지금도 갈라지는 기준만 */
const basis = computed(() => options.value.filter((f) => scenario.value?.basis.includes(f.id)).map((f) => f.id))
const setPerCase = (on: boolean) => emit('scenario', { basis: on ? [options.value[0]!.id] : [], skip: [] })
function toggleBasis(id: string) {
  const next = basis.value.includes(id) ? basis.value.filter((x) => x !== id) : [...basis.value, id]
  emit('scenario', { basis: next, skip: [] })
}
const variants = computed(() => (basis.value.length > 0 ? nodeVariants(props.flow, props.node.id, (name) => t('testrun.flow.na', { name })) : []))
function toggleVariant(key: string) {
  const skip = scenario.value!.skip
  emit('scenario', { skip: skip.includes(key) ? skip.filter((k) => k !== key) : [...skip, key] })
}

/* ─── 분기 ─── */
function patchBranch(id: string, label: string) {
  emit('fork', { branches: fork.value!.branches.map((b) => (b.id === id ? { ...b, label } : b)) })
}
function moveBranch(index: number, by: -1 | 1) {
  const branches = [...fork.value!.branches]
  const [b] = branches.splice(index, 1)
  branches.splice(index + by, 0, b!)
  emit('fork', { branches })
}
const text = (e: Event) => (e.target as HTMLInputElement).value.trim()
/** 런 만들기 양식 안이라 Enter 는 값만 확정한다 */
const commit = (e: KeyboardEvent) => (e.target as HTMLInputElement).blur()

const labelCls = 'block text-xs font-medium text-slate-600 dark:text-slate-300'
const inputCls = 'w-full min-w-0 rounded-md border border-slate-300 px-3 py-1.5 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100'
const buttonCls = 'inline-flex items-center gap-1 rounded-md border border-slate-200 px-2.5 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800/60'
const iconCls = 'flex h-7 w-7 shrink-0 items-center justify-center rounded text-slate-400 hover:bg-slate-100 hover:text-slate-700 disabled:opacity-30 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200'
const dangerCls = 'inline-flex items-center gap-1 rounded-md border border-slate-200 px-2.5 py-1.5 text-xs font-medium text-rose-600 hover:bg-rose-50 dark:border-slate-700 dark:text-rose-400 dark:hover:bg-rose-500/10'
const checkCls = 'h-3.5 w-3.5 shrink-0 rounded border-slate-300 accent-emerald-600 dark:border-slate-600 dark:bg-slate-900'
</script>

<template>
  <div class="space-y-4">
    <h3 class="truncate text-sm font-semibold text-slate-800 dark:text-slate-100">{{ nameOf(node) || $t('testrun.flow.noName') }}</h3>

    <template v-if="fork">
      <label class="block">
        <span :class="labelCls">{{ $t('testrun.flow.panel.forkName') }}</span>
        <input :value="fork.name" type="text" :maxlength="FORK_NAME_MAX" :class="['mt-1', inputCls]" @change="emit('fork', { name: text($event) })" @keydown.enter.prevent="commit" />
      </label>
      <div>
        <span :class="labelCls">{{ $t('testrun.flow.panel.branches') }}</span>
        <ul class="mt-1 space-y-2">
          <li v-for="(b, i) in fork.branches" :key="b.id" class="space-y-1.5 rounded-md border border-slate-200 p-2 dark:border-slate-700">
            <div class="flex items-center gap-0.5">
              <input :value="b.label" type="text" :maxlength="BRANCH_LABEL_MAX" :aria-label="$t('testrun.flow.panel.branchLabel', { n: i + 1 })" :class="inputCls" @change="patchBranch(b.id, text($event))" @keydown.enter.prevent="commit" />
              <button type="button" :class="iconCls" :disabled="i === 0" :aria-label="$t('testrun.flow.panel.moveUp', { name: b.label })" @click="moveBranch(i, -1)"><ArrowUp class="h-3.5 w-3.5" /></button>
              <button type="button" :class="iconCls" :disabled="i === fork.branches.length - 1" :aria-label="$t('testrun.flow.panel.moveDown', { name: b.label })" @click="moveBranch(i, 1)"><ArrowDown class="h-3.5 w-3.5" /></button>
              <button type="button" :class="iconCls" :disabled="fork.branches.length <= 2" :aria-label="$t('testrun.flow.panel.removeBranch', { name: b.label })" @click="emit('fork', { branches: fork.branches.filter((x) => x.id !== b.id) })"><Trash2 class="h-3.5 w-3.5" /></button>
            </div>
            <div class="flex items-center gap-2 text-xs">
              <span class="shrink-0 text-slate-500 dark:text-slate-400">{{ $t('testrun.flow.panel.next') }}</span>
              <AppSelect
                class="min-w-0 flex-1"
                size="sm"
                :label="$t('testrun.flow.panel.nextOf', { name: b.label })"
                :model-value="nextOf(b.id)"
                :options="nextOptions"
                @update:model-value="(to: string | null) => emit('next', { nodeId: node.id, branchId: b.id }, to)"
              />
              <button
                type="button"
                :class="iconCls"
                :aria-label="$t('testrun.flow.panel.forkInBranch', { name: b.label })"
                :title="$t('testrun.flow.panel.forkInBranch', { name: b.label })"
                @click="emit('addFork', { nodeId: node.id, branchId: b.id })"
              ><GitFork class="h-3.5 w-3.5" /></button>
            </div>
          </li>
        </ul>
      </div>
      <div class="flex flex-wrap gap-2">
        <button type="button" :class="buttonCls" @click="emit('addBranch')"><Plus class="h-3.5 w-3.5" />{{ $t('testrun.flow.panel.addBranch') }}</button>
        <button type="button" :class="dangerCls" @click="emit('removeFork')"><Trash2 class="h-3.5 w-3.5" />{{ $t('testrun.flow.panel.removeFork') }}</button>
      </div>
    </template>

    <template v-else>
      <template v-if="scenario">
        <fieldset>
          <legend :class="labelCls">{{ $t('testrun.flow.panel.run') }}</legend>
          <div class="mt-1 flex gap-4 text-sm text-slate-700 dark:text-slate-200">
            <label class="flex items-center gap-1.5">
              <input type="radio" name="run-flow-split" class="accent-emerald-600" :checked="basis.length === 0" @change="setPerCase(false)" />{{ $t('testrun.flow.panel.once') }}
            </label>
            <label :class="['flex items-center gap-1.5', options.length === 0 && 'opacity-50']">
              <input type="radio" name="run-flow-split" class="accent-emerald-600" :checked="basis.length > 0" :disabled="options.length === 0" @change="setPerCase(true)" />{{ $t('testrun.flow.panel.perCase') }}
            </label>
          </div>
          <p v-if="options.length === 0" class="mt-1 text-2xs text-slate-500 dark:text-slate-400">{{ $t('testrun.flow.panel.noBasis') }}</p>
        </fieldset>
        <template v-if="basis.length > 0">
          <fieldset>
            <legend :class="labelCls">{{ $t('testrun.flow.panel.basis') }}</legend>
            <div class="mt-1 flex flex-wrap gap-x-4 gap-y-1 text-sm text-slate-700 dark:text-slate-200">
              <label v-for="f in options" :key="f.id" class="flex min-w-0 items-center gap-1.5">
                <input type="checkbox" :class="checkCls" :checked="basis.includes(f.id)" @change="toggleBasis(f.id)" /><span class="truncate">{{ f.name || $t('testrun.flow.noName') }}</span>
              </label>
            </div>
          </fieldset>
          <div>
            <span :class="labelCls">{{ $t('testrun.flow.panel.cases') }}</span>
            <ul class="mt-1 divide-y divide-slate-100 dark:divide-slate-800">
              <li v-for="v in variants" :key="v.branchKey" class="py-2">
                <label class="flex items-center gap-2 text-sm text-slate-700 dark:text-slate-200">
                  <input type="checkbox" :class="checkCls" :checked="!scenario.skip.includes(v.branchKey)" :aria-label="$t('testrun.flow.panel.caseOn', { name: v.branchLabel ?? '' })" @change="toggleVariant(v.branchKey)" />
                  <span class="min-w-0 flex-1">{{ v.branchLabel }}</span>
                </label>
                <div v-if="!scenario.skip.includes(v.branchKey)" class="mt-1.5 space-y-1 pl-5.75">
                  <div v-for="k in platforms" :key="k" class="flex items-center gap-2 text-xs">
                    <span class="w-13 shrink-0 text-slate-500 dark:text-slate-400">{{ platformLabel(k) }}</span>
                    <AppSelect
                      class="min-w-0 flex-1"
                      size="xs"
                      searchable
                      :label="$t('testrun.flow.panel.caseOwner', { name: v.branchLabel ?? '', platform: platformLabel(k) })"
                      :model-value="ownerOf(scenario.suiteId, v.branchKey, k)"
                      :options="memberOptions"
                      :placeholder="$t('common.state.unknown')"
                      @update:model-value="(id: number) => emit('owner', scenario!.suiteId, v.branchKey, k, id)"
                    />
                  </div>
                </div>
              </li>
            </ul>
          </div>
        </template>
      </template>

      <div>
        <span :class="labelCls">{{ $t('testrun.flow.panel.next') }}</span>
        <AppSelect
          class="mt-1"
          size="md"
          :label="$t('testrun.flow.panel.nextOf', { name: nameOf(node) })"
          :model-value="nextOf()"
          :options="nextOptions"
          @update:model-value="(to: string | null) => emit('next', { nodeId: node.id }, to)"
        />
      </div>
      <div>
        <button type="button" :class="buttonCls" @click="emit('addFork', { nodeId: node.id })"><GitFork class="h-3.5 w-3.5" />{{ $t('testrun.flow.panel.addForkAfter') }}</button>
        <p class="mt-1 text-2xs text-slate-500 dark:text-slate-400">{{ $t('testrun.flow.panel.addForkHint') }}</p>
      </div>
      <button v-if="scenario" type="button" :class="dangerCls" @click="emit('remove', scenario.suiteId)"><Trash2 class="h-3.5 w-3.5" />{{ $t('testrun.flow.remove') }}</button>
    </template>
  </div>
</template>
