<script setup lang="ts">
import { Handle, MarkerType, Position, useVueFlow, VueFlow } from '@vue-flow/core'
import type { Connection, Edge, Node, NodeChange, NodeDragEvent } from '@vue-flow/core'
import { Background } from '@vue-flow/background'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'
import { CircleAlert, GitFork, Maximize, Minus, Play, Plus, X } from '@lucide/vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import { autoLayout, isAutoLayout } from '~/utils/runFlow'
import type { FlowPort } from '~/utils/runFlow'
import type { RunFlow, RunFlowNode, TestRunCaseResult } from '~/types/api'

/**
 * 테스트 런의 시나리오 흐름 그림 — 새 런의 편집 화면과 실행 화면(읽기 전용)이 함께 쓴다.
 * 흐름은 바꾸지 않고 사용자가 한 일만 알린다. 손으로 옮긴 카드가 없으면 잰 카드 높이로 자동 배치한다.
 */
export interface FlowCardLine {
  label: string
  text: string
  tone?: 'warn' | 'muted'
  /** 실행 화면: 누르면 열 런 시나리오 */
  rowId?: number
  result?: TestRunCaseResult
}
export interface FlowCard { name: string; count: string; lines: FlowCardLine[] }

const props = withDefaults(defineProps<{
  flow: RunFlow
  /** 시나리오 id → 카드 내용 */
  cards: Map<number, FlowCard>
  selectedId?: string | null
  readonly?: boolean
  /** 고쳐야 할 카드 id */
  problems?: string[]
}>(), { selectedId: null, readonly: false, problems: () => [] })
const emit = defineEmits<{
  select: [id: string | null]
  connect: [from: FlowPort, to: string]
  disconnect: [edgeId: string]
  /** 카드를 옮긴 뒤 모든 카드의 자리 */
  move: [flow: RunFlow]
  remove: [suiteId: number]
  open: [rowId: number]
}>()

const { fitView, zoomIn, zoomOut, setCenter, setViewport, viewport, getNodes, dimensions, getSelectedEdges, removeSelectedEdges, onNodesInitialized } = useVueFlow()

const heights = ref(new Map<string, number>())
const shown = computed(() => (isAutoLayout(props.flow) ? autoLayout(props.flow, heights.value) : props.flow))

// ref<Node[]> 처럼 vue-flow 제네릭이 깊어 TS2589 가 나므로 캐스팅한다
const nodes = computed(() => shown.value.nodes.map((n) => ({
  id: n.id, type: n.type, position: { ...n.position }, data: n,
}))) as unknown as Ref<Node[]>
const edges = computed(() => shown.value.edges.map((e) => ({
  id: e.id, source: e.source, target: e.target, sourceHandle: e.branchId ?? null, type: 'smoothstep', markerEnd: MarkerType.ArrowClosed,
}))) as unknown as Ref<Edge[]>

function onNodesChange(changes: NodeChange[]) {
  let next: Map<string, number> | null = null
  for (const c of changes) {
    if (c.type !== 'dimensions' || !c.dimensions) continue
    const height = Math.round(c.dimensions.height)
    if (height > 0 && heights.value.get(c.id) !== height) (next ??= new Map(heights.value)).set(c.id, height)
  }
  if (next) heights.value = next
}

const FIT = { maxZoom: 1, padding: 0.05 }
/** 처음 열 때 글자를 읽을 수 있는 가장 작은 배율. 다 안 들어오면 시작 쪽부터 보인다 */
const READABLE = 0.75
const MARGIN = 24
/** 흐름이 들어오면 가운데, 넘치면 읽을 수 있는 크기로 시작 쪽에 맞춘다 */
function showStart() {
  const all = getNodes.value
  if (all.length === 0) return
  const left = Math.min(...all.map((n) => n.position.x))
  const top = Math.min(...all.map((n) => n.position.y))
  const width = Math.max(...all.map((n) => n.position.x + n.dimensions.width)) - left
  const height = Math.max(...all.map((n) => n.position.y + n.dimensions.height)) - top
  const view = dimensions.value
  const zoom = Math.min(1, Math.max(READABLE, Math.min((view.width - MARGIN * 2) / width, (view.height - MARGIN * 2) / height)))
  const place = (size: number, room: number) => Math.max(MARGIN, (room - size * zoom) / 2)
  void setViewport({ x: place(width, view.width) - left * zoom, y: place(height, view.height) - top * zoom, zoom })
}

/* 처음 열 때 한 번 자리를 잡는다. 고치는 동안에는 보던 자리를 지킨다 */
let placed = false
onNodesInitialized(() => {
  if (placed) return
  placed = true
  // 잰 높이로 다시 놓인 다음에 맞춘다
  requestAnimationFrame(() => requestAnimationFrame(showStart))
})

function onDragStop({ nodes: dragged }: NodeDragEvent) {
  const at = new Map(dragged.map((n) => [n.id, { x: Math.round(n.position.x), y: Math.round(n.position.y) }]))
  const moved = shown.value.nodes.some((n) => {
    const p = at.get(n.id)
    return p && (p.x !== n.position.x || p.y !== n.position.y)
  })
  if (moved) emit('move', { ...shown.value, nodes: shown.value.nodes.map((n) => ({ ...n, position: at.get(n.id) ?? n.position })) })
}
function onConnect(c: Connection) {
  emit('connect', { nodeId: c.source, ...(c.sourceHandle ? { branchId: c.sourceHandle } : {}) }, c.target)
}
/** 화살표를 고르고 Delete 로 지운다. 마우스로 고르면 초점이 오지 않으므로 캔버스가 받는다 */
const frame = ref<HTMLElement | null>(null)
function onKeydown(e: KeyboardEvent) {
  if (props.readonly || (e.key !== 'Delete' && e.key !== 'Backspace')) return
  const chosen = getSelectedEdges.value.map((x) => x.id)
  if (chosen.length === 0) return
  e.preventDefault()
  removeSelectedEdges(getSelectedEdges.value)
  for (const id of chosen) emit('disconnect', id)
}

/** 카드를 화면 가운데로. 방금 넣은 카드는 높이를 재고 다시 놓일 때까지 기다린다 */
async function focus(id: string) {
  await new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done)))
  const node = shown.value.nodes.find((n) => n.id === id)
  if (node) void setCenter(node.position.x + 120, node.position.y + (heights.value.get(id) ?? 0) / 2, { zoom: Math.max(READABLE, viewport.value.zoom), duration: 200 })
}
defineExpose({ focus })

const hasNext = (nodeId: string, branchId: string) => props.flow.edges.some((e) => e.source === nodeId && e.branchId === branchId)
const card = (n: RunFlowNode) => (n.type === 'scenario' ? props.cards.get(n.suiteId) : undefined)
const frameCls = (id: string) => (props.problems.includes(id)
  ? 'border-amber-500 dark:border-amber-400'
  : 'border-slate-300 dark:border-slate-700')
const ringCls = (id: string) => (props.selectedId === id ? 'ring-2 ring-emerald-500 dark:ring-emerald-400' : '')
const TONE_CLS = { warn: 'text-amber-600 dark:text-amber-400', muted: 'text-slate-400 line-through dark:text-slate-500' }
const zoomCls = 'flex h-8 w-8 items-center justify-center text-slate-500 hover:bg-slate-100 hover:text-slate-800 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-slate-100'
</script>

<template>
  <div ref="frame" tabindex="-1" class="run-flow relative h-96 overflow-hidden rounded-lg border border-slate-200 bg-slate-50 dark:border-slate-800 dark:bg-slate-950 focus:outline-none lg:h-canvas" @keydown="onKeydown">
    <ClientOnly>
      <!-- 휠은 화면 스크롤에 두고, 확대는 버튼이나 두 손가락으로 한다 -->
      <VueFlow
        :nodes="nodes"
        :edges="edges"
        class="h-full w-full"
        :min-zoom="0.25"
        :max-zoom="1.5"
        :zoom-on-scroll="false"
        :zoom-on-double-click="false"
        :prevent-scrolling="false"
        :nodes-draggable="!readonly"
        :nodes-connectable="!readonly"
        :nodes-focusable="false"
        :edges-focusable="!readonly"
        :elements-selectable="!readonly"
        :edges-updatable="false"
        :delete-key-code="null"
        @nodes-change="onNodesChange"
        @node-drag-stop="onDragStop"
        @connect="onConnect"
        @edge-click="frame?.focus({ preventScroll: true })"
        @pane-click="emit('select', null)"
      >
        <Background :gap="20" :size="1.5" pattern-color="var(--run-flow-dot)" />

        <template #node-start="{ id }">
          <div :class="['rounded-full border bg-white dark:bg-slate-900', frameCls(id), ringCls(id)]">
            <component
              :is="readonly ? 'span' : 'button'"
              :type="readonly ? undefined : 'button'"
              class="flex items-center gap-1.5 px-4 py-2 text-xs font-semibold text-slate-600 dark:text-slate-300"
              @click="!readonly && emit('select', id)"
            ><Play class="h-3.5 w-3.5" />{{ $t('testrun.flow.start') }}</component>
            <Handle type="source" :position="Position.Right" />
          </div>
        </template>

        <template #node-scenario="{ id, data }: { id: string; data: RunFlowNode }">
          <div :class="['relative w-60 rounded-lg border bg-white text-left dark:bg-slate-900', frameCls(id), ringCls(id)]">
            <Handle type="target" :position="Position.Left" />
            <component
              :is="readonly ? 'div' : 'button'"
              :type="readonly ? undefined : 'button'"
              :aria-pressed="readonly ? undefined : selectedId === id"
              class="block w-full px-3 py-2 text-left"
              @click="!readonly && emit('select', id)"
            >
              <span class="flex items-center gap-1.5 pr-5">
                <CircleAlert v-if="problems.includes(id)" class="h-3.5 w-3.5 shrink-0 text-amber-600 dark:text-amber-400" />
                <span class="min-w-0 flex-1 truncate text-xs font-semibold text-slate-700 dark:text-slate-200" :title="card(data)?.name">{{ card(data)?.name }}</span>
              </span>
              <span class="block text-2xs tabular-nums text-slate-500 dark:text-slate-400">{{ card(data)?.count }}</span>
              <span v-if="!readonly" class="block">
                <span v-for="(l, i) in card(data)?.lines" :key="i" class="mt-1 flex items-baseline gap-1.5 text-2xs">
                  <span class="w-20 shrink-0 truncate text-slate-500 dark:text-slate-400" :title="l.label">{{ l.label }}</span>
                  <span :class="['min-w-0 truncate', l.tone ? TONE_CLS[l.tone] : 'text-slate-600 dark:text-slate-300']" :title="l.text">{{ l.text }}</span>
                </span>
              </span>
            </component>
            <!-- 실행 화면: 케이스마다 한 줄 -->
            <div v-if="readonly" class="divide-y divide-slate-100 border-t border-slate-100 dark:divide-slate-800 dark:border-slate-800">
              <button
                v-for="l in card(data)?.lines"
                :key="l.rowId"
                type="button"
                class="nodrag flex w-full items-center gap-2 px-3 py-1.5 text-left text-2xs last:rounded-b-lg hover:bg-slate-50 dark:hover:bg-slate-800/60"
                @click="l.rowId != null && emit('open', l.rowId)"
              >
                <span class="min-w-0 flex-1 truncate text-slate-600 dark:text-slate-300" :title="l.label">{{ l.label }}</span>
                <span class="shrink-0 tabular-nums text-slate-500 dark:text-slate-400">{{ l.text }}</span>
                <TestResultBadge v-if="l.result" :result="l.result" />
              </button>
            </div>
            <button
              v-else-if="data.type === 'scenario'"
              type="button"
              :aria-label="$t('testrun.flow.removeScenario', { name: card(data)?.name ?? '' })"
              :title="$t('testrun.flow.remove')"
              class="nodrag absolute right-1 top-1 flex h-6 w-6 items-center justify-center rounded text-slate-400 hover:bg-rose-50 hover:text-rose-600 dark:text-slate-500 dark:hover:bg-rose-500/10 dark:hover:text-rose-400"
              @click="emit('remove', data.suiteId)"
            ><X class="h-3.5 w-3.5" /></button>
            <Handle type="source" :position="Position.Right" />
          </div>
        </template>

        <template #node-fork="{ id, data }: { id: string; data: RunFlowNode }">
          <div :class="['relative w-52 rounded-lg border-2 border-dashed bg-white dark:bg-slate-900', problems.includes(id) ? frameCls(id) : 'border-emerald-500 dark:border-emerald-500/60', ringCls(id)]">
            <Handle type="target" :position="Position.Left" />
            <component
              :is="readonly ? 'div' : 'button'"
              :type="readonly ? undefined : 'button'"
              :aria-pressed="readonly ? undefined : selectedId === id"
              class="flex w-full items-center gap-1.5 px-3 py-2 text-left"
              @click="!readonly && emit('select', id)"
            >
              <component :is="problems.includes(id) ? CircleAlert : GitFork" :class="['h-3.5 w-3.5 shrink-0', problems.includes(id) ? 'text-amber-600 dark:text-amber-400' : 'text-emerald-600 dark:text-emerald-400']" />
              <span v-if="data.type === 'fork'" class="min-w-0 truncate text-xs font-semibold text-slate-700 dark:text-slate-200">{{ data.name || $t('testrun.flow.noName') }}</span>
            </component>
            <ul v-if="data.type === 'fork'" class="border-t border-slate-100 dark:border-slate-800">
              <li v-for="b in data.branches" :key="b.id" class="relative flex items-center gap-2 px-3 py-1.5 text-2xs">
                <span class="min-w-0 flex-1 truncate font-medium text-slate-600 dark:text-slate-300">{{ b.label || $t('testrun.flow.noName') }}</span>
                <span v-if="!hasNext(id, b.id)" class="shrink-0 text-slate-400 dark:text-slate-500">{{ $t('testrun.flow.endsHere') }}</span>
                <Handle :id="b.id" type="source" :position="Position.Right" />
              </li>
            </ul>
          </div>
        </template>
      </VueFlow>
      <template #fallback>
        <div class="flex h-full items-center justify-center text-xs text-slate-400 dark:text-slate-500">{{ $t('common.state.loading') }}</div>
      </template>
    </ClientOnly>

    <div class="absolute bottom-3 left-3 z-10 divide-y divide-slate-200 overflow-hidden rounded-md border border-slate-200 bg-white dark:divide-slate-700 dark:border-slate-700 dark:bg-slate-900">
      <button type="button" :class="zoomCls" :aria-label="$t('testrun.flow.zoomIn')" :title="$t('testrun.flow.zoomIn')" @click="zoomIn()"><Plus class="h-4 w-4" /></button>
      <button type="button" :class="zoomCls" :aria-label="$t('testrun.flow.zoomOut')" :title="$t('testrun.flow.zoomOut')" @click="zoomOut()"><Minus class="h-4 w-4" /></button>
      <button type="button" :class="zoomCls" :aria-label="$t('testrun.flow.fit')" :title="$t('testrun.flow.fit')" @click="fitView(FIT)"><Maximize class="h-4 w-4" /></button>
    </div>
  </div>
</template>

<style>
/* VueFlow 화살표·점 색 — 내부 요소라 전역 선택자를 쓰고 .run-flow 안으로 한정한다 */
.run-flow {
  --run-flow-dot: theme('colors.slate.300');
  --run-flow-line: theme('colors.slate.400');
  --run-flow-chosen: theme('colors.emerald.500');
  --run-flow-surface: theme('colors.white');
}
.dark .run-flow {
  --run-flow-dot: theme('colors.slate.800');
  --run-flow-line: theme('colors.slate.500');
  --run-flow-chosen: theme('colors.emerald.400');
  --run-flow-surface: theme('colors.slate.900');
}
.run-flow .vue-flow__edge .vue-flow__edge-path {
  stroke: var(--run-flow-line);
  stroke-width: theme('borderWidth.2');
}
.run-flow .vue-flow__edge.selected .vue-flow__edge-path,
.run-flow .vue-flow__edge:focus-visible .vue-flow__edge-path {
  stroke: var(--run-flow-chosen);
}
.run-flow .vue-flow__arrowhead polyline {
  stroke: var(--run-flow-line);
  fill: var(--run-flow-line);
}
.run-flow .vue-flow__handle {
  width: theme('spacing.3');
  height: theme('spacing.3');
  background: var(--run-flow-line);
  border: theme('borderWidth.2') solid var(--run-flow-surface);
}
.run-flow .vue-flow__handle.connectable:hover {
  background: var(--run-flow-chosen);
}
</style>
