<script setup lang="ts">
import draggable from 'vuedraggable'
import { ArrowRight, ChevronLeft, ChevronRight, X } from '@lucide/vue'
import { sortableOptions } from '~/utils/sortable'

/** 시나리오 흐름도 — 수행 순서대로 놓인 카드. 끌거나 앞·뒤 버튼으로 이전·다음 시나리오를 정하고, × 로 런에서 뺀다. */
export interface FlowStep {
  id: number
  name: string
  cases: number
  /** OS별 담당자(정). name 이 없으면 미지정 */
  owners: { label: string; name: string | null }[]
}

const props = defineProps<{ steps: FlowStep[] }>()
const emit = defineEmits<{ reorder: [ids: number[]]; select: [id: number]; remove: [id: number] }>()

/** 끄는 동안 카드가 바로 움직이도록 vuedraggable 이 다룰 목록 */
const list = computed({
  get: () => props.steps,
  set: (next) => emit('reorder', next.map((s) => s.id)),
})
function move(index: number, by: -1 | 1) {
  const ids = props.steps.map((s) => s.id)
  const [id] = ids.splice(index, 1)
  ids.splice(index + by, 0, id!)
  emit('reorder', ids)
}

/** 끌어 놓을 때 생기는 click 은 카드 선택으로 보지 않는다 */
let dragging = false
function onStart() { dragging = true }
function onEnd() { setTimeout(() => { dragging = false }) }
function onSelect(id: number) {
  if (!dragging) emit('select', id)
}
</script>

<template>
  <!-- 터치에서는 길게 눌러야 끌린다 — 카드 위에서도 화면을 스크롤할 수 있게 -->
  <draggable
    v-model="list"
    item-key="id"
    tag="ol"
    class="flex flex-wrap gap-y-3"
    v-bind="sortableOptions"
    :delay="200"
    :delay-on-touch-only="true"
    @start="onStart"
    @end="onEnd"
  >
    <template #item="{ element: s, index }: { element: FlowStep; index: number }">
      <li class="group/step flex w-full items-center sm:w-auto">
        <div class="relative flex min-w-0 flex-1 flex-col self-stretch rounded-lg border border-slate-200 bg-white dark:border-slate-700 dark:bg-slate-900 sm:w-48 sm:flex-none">
          <button
            type="button"
            class="drag-handle flex min-w-0 flex-1 cursor-grab select-none flex-col rounded-t-lg px-3 pt-2 text-left hover:bg-slate-50 active:cursor-grabbing dark:hover:bg-slate-800/60"
            :aria-label="$t('testrun.flow.card', { n: index + 1, name: s.name })"
            @click="onSelect(s.id)"
          >
            <span class="flex w-full items-center gap-2 pr-5">
              <span class="flex h-4.5 min-w-4.5 shrink-0 items-center justify-center rounded-full bg-emerald-600 px-1 text-3xs font-semibold tabular-nums text-white">{{ index + 1 }}</span>
              <span class="min-w-0 flex-1 truncate text-xs font-semibold text-slate-700 dark:text-slate-200" :title="s.name">{{ s.name }}</span>
            </span>
            <span
              v-for="o in s.owners"
              :key="o.label"
              class="mt-1 flex w-full items-baseline gap-1.5 text-2xs"
            >
              <span class="w-12 shrink-0 text-slate-400 dark:text-slate-500">{{ o.label }}</span>
              <span :class="['min-w-0 truncate', o.name ? 'text-slate-600 dark:text-slate-300' : 'text-amber-600 dark:text-amber-400']">{{ o.name ?? $t('testrun.owner.none') }}</span>
            </span>
          </button>
          <button
            type="button"
            :aria-label="$t('testrun.flow.removeScenario', { name: s.name })"
            :title="$t('testrun.flow.remove')"
            class="absolute right-1 top-1 flex h-6 w-6 items-center justify-center rounded text-slate-400 hover:bg-rose-50 hover:text-rose-600 dark:text-slate-500 dark:hover:bg-rose-500/10 dark:hover:text-rose-400"
            @click="emit('remove', s.id)"
          ><X class="h-3.5 w-3.5" /></button>
          <div class="flex items-center gap-1 px-3 pb-1.5 pt-1">
            <span class="mr-auto text-2xs tabular-nums text-slate-400 dark:text-slate-500">{{ $t('testrun.flow.cases', s.cases) }}</span>
            <button
              type="button"
              :disabled="index === 0"
              :aria-label="$t('testrun.flow.moveBefore', { name: s.name })"
              :title="$t('testrun.flow.before')"
              class="rounded p-0.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700 disabled:opacity-30 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200"
              @click="move(index, -1)"
            ><ChevronLeft class="h-3.5 w-3.5" /></button>
            <button
              type="button"
              :disabled="index === steps.length - 1"
              :aria-label="$t('testrun.flow.moveAfter', { name: s.name })"
              :title="$t('testrun.flow.after')"
              class="rounded p-0.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700 disabled:opacity-30 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200"
              @click="move(index, 1)"
            ><ChevronRight class="h-3.5 w-3.5" /></button>
          </div>
        </div>
        <ArrowRight :class="['mx-1.5 h-4 w-4 shrink-0 text-slate-400 dark:text-slate-500', index === steps.length - 1 && 'invisible']" aria-hidden="true" />
      </li>
    </template>
  </draggable>
</template>
