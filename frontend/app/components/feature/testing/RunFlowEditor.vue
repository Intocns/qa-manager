<script setup lang="ts">
import { CircleAlert, LayoutGrid, Redo2, Undo2 } from '@lucide/vue'
import RunFlowCanvas from '~/components/feature/testing/RunFlowCanvas.vue'
import type { FlowCard } from '~/components/feature/testing/RunFlowCanvas.vue'
import RunFlowNodePanel from '~/components/feature/testing/RunFlowNodePanel.vue'
import {
  addBranch, addForkAfter, clearLayout, connect, flowProblems, hasFork, isAutoLayout, keepLayout, MAX_VARIANTS, nodeVariants, removeFork, setNext, updateFork,
} from '~/utils/runFlow'
import type { FlowPort, ForkNames } from '~/utils/runFlow'
import { branchOwner, setBranchOwner } from '~/utils/testRunSetup'
import type { BranchOwnerPlan, OwnerPlan } from '~/utils/testRunSetup'
import type { PlatformKey } from '~/utils/testRunMetrics'
import type { RunFlow, RunFlowNode, RunFlowScenario } from '~/types/api'

/**
 * 새 런의 시나리오 흐름 편집 — 캔버스, 고른 카드의 설정, 실행 취소, 고칠 것 안내.
 * 시나리오를 넣고 빼는 일은 TC 선택과 함께 움직이므로 화면(pages/run/new.vue)에 맡긴다.
 */
const props = defineProps<{
  /** 런에 넣은 시나리오 */
  scenarios: Map<number, { name: string; cases: number; platforms: PlatformKey[] }>
  owners: OwnerPlan
  memberOptions: { value: number; label: string }[]
}>()
const flow = defineModel<RunFlow>('flow', { required: true })
const branchOwners = defineModel<BranchOwnerPlan>('branchOwners', { required: true })
const emit = defineEmits<{
  remove: [suiteId: number]
  /** 실행 취소로 돌아간 흐름 — 넣은 시나리오도 여기에 맞춘다 */
  restore: [flow: RunFlow]
}>()

const { t } = useI18n()
const platformLabel = usePlatformLabel()
const names: ForkNames = { fork: (n) => t('testrun.flow.forkName', { n }), branch: (n) => t('testrun.flow.branchName', { n }) }
const naLabel = (name: string) => t('testrun.flow.na', { name })

const nameOf = (n: RunFlowNode) =>
  (n.type === 'start' ? t('testrun.flow.start') : n.type === 'fork' ? n.name : props.scenarios.get(n.suiteId)?.name ?? '')

/* ─── 고른 카드 ─── */
const selectedId = ref<string | null>(hasFork(flow.value) ? null : flow.value.nodes.find((n) => n.type === 'scenario')?.id ?? null)
const selected = computed(() => flow.value.nodes.find((n) => n.id === selectedId.value) ?? null)
const canvas = ref<InstanceType<typeof RunFlowCanvas> | null>(null)
async function show(id: string) {
  selectedId.value = id
  await nextTick()
  canvas.value?.focus(id)
}

/* ─── 실행 취소 ───
 * 화면이 시나리오를 넣고 빼서 바뀐 흐름도 함께 쌓는다. 케이스 담당자와 TC 선택은 쌓지 않는다.
 */
const HISTORY_MAX = 50
const past = ref<RunFlow[]>([])
const future = ref<RunFlow[]>([])
let travelling = false
watch(flow, (_, before) => {
  notice.value = null
  if (travelling) {
    travelling = false
    return
  }
  past.value = [...past.value, before].slice(-HISTORY_MAX)
  future.value = []
}, { flush: 'sync' })
function travel(from: Ref<RunFlow[]>, to: Ref<RunFlow[]>) {
  const target = from.value[from.value.length - 1]
  if (!target) return
  from.value = from.value.slice(0, -1)
  to.value = [...to.value, flow.value]
  travelling = true
  emit('restore', target)
}
const undo = () => travel(past, future)
const redo = () => travel(future, past)
function onKeydown(e: KeyboardEvent) {
  if (!(e.metaKey || e.ctrlKey) || e.altKey) return
  const key = e.key.toLowerCase()
  if (key !== 'z' && key !== 'y') return
  const el = e.target as HTMLElement | null
  if (el && (['INPUT', 'TEXTAREA', 'SELECT'].includes(el.tagName) && !['checkbox', 'radio'].includes((el as HTMLInputElement).type) || el.isContentEditable)) return
  e.preventDefault()
  if (key === 'y' || e.shiftKey) redo()
  else undo()
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))

/* ─── 고치기 ─── */
const notice = ref<string | null>(null)
/** 고친 흐름을 알리고 돌려준다. 새 값은 화면이 다시 그려질 때 flow 로 들어온다 */
function apply(next: RunFlow | null): RunFlow | null {
  if (!next) {
    notice.value = t('testrun.flow.cannotLink')
    return null
  }
  notice.value = null
  if (next === flow.value) return next
  const kept = keepLayout(flow.value, next)
  branchOwners.value = dropReused(branchOwners.value, flow.value, kept)
  flow.value = kept
  return kept
}
/** 지운 분기의 id 를 새 분기가 다시 쓰면, 그 id 로 적어 둔 케이스 담당자는 버린다 */
function dropReused(plan: BranchOwnerPlan, before: RunFlow, next: RunFlow): BranchOwnerPlan {
  const pairs = (f: RunFlow) => f.nodes.flatMap((n) => (n.type === 'fork' ? n.branches.map((b) => `${n.id}:${b.id}`) : []))
  const had = new Set(pairs(before))
  const added = new Set(pairs(next).filter((p) => !had.has(p)))
  if (added.size === 0) return plan
  return new Map([...plan].filter(([key]) => !key.slice(key.indexOf('/') + 1).split('|').some((p) => added.has(p))))
}
/** 새로 생긴 분기를 골라 이름부터 정하게 한다 */
function selectNewFork(before: RunFlow, after: RunFlow | null) {
  const ids = new Set(before.nodes.map((n) => n.id))
  const added = after?.nodes.find((n) => n.type === 'fork' && !ids.has(n.id))
  if (added) void show(added.id)
}
function onConnect(from: FlowPort, to: string) {
  const before = flow.value
  selectNewFork(before, apply(connect(before, from, to, names)))
}
function onAddFork(from: FlowPort) {
  const before = flow.value
  selectNewFork(before, apply(addForkAfter(before, from, names)))
}
function disconnect(edgeId: string) {
  const e = flow.value.edges.find((x) => x.id === edgeId)
  if (e) apply(setNext(flow.value, { nodeId: e.source, branchId: e.branchId }, null))
}
function patchScenario(patch: Partial<Pick<RunFlowScenario, 'basis' | 'skip'>>) {
  apply({ ...flow.value, nodes: flow.value.nodes.map((n) => (n.id === selectedId.value && n.type === 'scenario' ? { ...n, ...patch } : n)) })
}
function onRemoveFork() {
  const id = selectedId.value!
  selectedId.value = null
  apply(removeFork(flow.value, id))
}

/* ─── 카드 ─── */
const ownerOf = (suiteId: number, branchKey: string, key: PlatformKey) => branchOwner(props.owners, branchOwners.value, suiteId, branchKey, key)
const memberName = (id: number) => (id === 0 ? null : props.memberOptions.find((m) => m.value === id)?.label ?? t('common.state.unknown'))
const cards = computed(() => new Map(flow.value.nodes.flatMap((n): [number, FlowCard][] => {
  if (n.type !== 'scenario') return []
  const s = props.scenarios.get(n.suiteId)
  if (!s) return []
  const variants = nodeVariants(flow.value, n.id, naLabel)
  const split = variants.length > 0 && variants[0]!.branchKey !== ''
  const unassigned = t('testrun.owner.none')
  const lines = split
    ? variants.map((v) => {
        if (n.skip.includes(v.branchKey)) return { label: v.branchLabel ?? '', text: t('testrun.flow.skipped'), tone: 'muted' as const }
        const who = [...new Set(s.platforms.map((k) => memberName(ownerOf(n.suiteId, v.branchKey, k)) ?? unassigned))]
        return { label: v.branchLabel ?? '', text: who.join(', '), tone: who.includes(unassigned) ? 'warn' as const : undefined }
      })
    : s.platforms.map((k) => {
        const who = memberName(ownerOf(n.suiteId, '', k))
        return { label: platformLabel(k), text: who ?? unassigned, tone: who ? undefined : 'warn' as const }
      })
  return [[n.suiteId, { name: s.name, count: t('testrun.flow.cases', s.cases), lines }]]
})))

const problems = computed(() => flowProblems(flow.value).map((p) => {
  const node = flow.value.nodes.find((n) => n.id === p.nodeId)!
  return { ...p, text: t(`testrun.flow.problem.${p.kind}`, { name: nameOf(node) || t('testrun.flow.noName'), max: MAX_VARIANTS }) }
}))

const toolCls = 'inline-flex items-center gap-1 rounded-md border border-slate-200 px-2 py-1 text-xs font-medium text-slate-600 hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800/60'
</script>

<template>
  <div>
    <div class="mb-2 flex flex-wrap items-center gap-2">
      <button type="button" :class="toolCls" :disabled="past.length === 0" @click="undo"><Undo2 class="h-3.5 w-3.5" />{{ $t('testrun.flow.undo') }}</button>
      <button type="button" :class="toolCls" :disabled="future.length === 0" @click="redo"><Redo2 class="h-3.5 w-3.5" />{{ $t('testrun.flow.redo') }}</button>
      <button type="button" :class="toolCls" :disabled="isAutoLayout(flow)" @click="flow = clearLayout(flow)"><LayoutGrid class="h-3.5 w-3.5" />{{ $t('testrun.flow.arrange') }}</button>
    </div>
    <p v-if="notice" role="alert" class="mb-2 rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-700 dark:bg-amber-500/10 dark:text-amber-400">{{ notice }}</p>
    <div class="flex flex-col gap-3 lg:flex-row">
      <RunFlowCanvas
        ref="canvas"
        class="min-w-0 lg:flex-1"
        :flow="flow"
        :cards="cards"
        :selected-id="selectedId"
        :problems="problems.map((p) => p.nodeId)"
        @select="selectedId = $event"
        @connect="onConnect"
        @disconnect="disconnect"
        @move="flow = $event"
        @remove="emit('remove', $event)"
      />
      <aside class="rounded-lg border border-slate-200 p-4 dark:border-slate-800 lg:h-canvas lg:w-80 lg:shrink-0 lg:overflow-y-auto">
        <RunFlowNodePanel
          v-if="selected"
          :key="selected.id"
          :flow="flow"
          :node="selected"
          :name-of="nameOf"
          :platforms="selected.type === 'scenario' ? scenarios.get(selected.suiteId)?.platforms ?? [] : []"
          :owner-of="ownerOf"
          :member-options="memberOptions"
          @next="(from, to) => apply(setNext(flow, from, to))"
          @add-fork="onAddFork"
          @scenario="patchScenario"
          @fork="(patch) => apply(updateFork(flow, selectedId!, patch))"
          @add-branch="apply(addBranch(flow, selectedId!, names))"
          @remove-fork="onRemoveFork"
          @remove="emit('remove', $event)"
          @owner="(suiteId, key, os, id) => branchOwners = setBranchOwner(branchOwners, suiteId, key, os, id)"
        />
        <p v-else class="py-6 text-center text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.flow.panel.empty') }}</p>
      </aside>
    </div>
    <div v-if="problems.length > 0" class="mt-3 rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-700 dark:bg-amber-500/10 dark:text-amber-400">
      <p class="font-medium">{{ $t('testrun.flow.problem.title') }}</p>
      <ul class="mt-1 space-y-1">
        <li v-for="p in problems" :key="`${p.nodeId}-${p.kind}`">
          <button type="button" class="inline-flex items-start gap-1 text-left underline-offset-2 hover:underline" @click="show(p.nodeId)"><CircleAlert class="mt-0.5 h-3.5 w-3.5 shrink-0" />{{ p.text }}</button>
        </li>
      </ul>
    </div>
  </div>
</template>
