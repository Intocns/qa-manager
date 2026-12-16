<script setup lang="ts">
import { PencilLine, RotateCcw } from '@lucide/vue'
import TestOwnerName from '~/components/feature/testing/TestOwnerName.vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import { slotResult } from '~/utils/testRunMetrics'
import type { Member, TestResultSlot, TestRunCase, TestRunCaseResult } from '~/types/api'

/**
 * 실행 항목의 결과 칸 하나 — 담당자(정) 또는 담당자(부)의 결과와 메모.
 * framed 면 담당자 이름을 보이는 테두리 칸(정·부가 함께 나올 때), 아니면 결과 버튼과 메모만.
 * 항목이나 칸이 바뀌면 새로 그리도록 부모가 key 를 준다.
 */
const props = defineProps<{
  kind: TestResultSlot
  item: TestRunCase
  ownerId: number | null
  members: Member[]
  closed: boolean
  saving: boolean
  framed?: boolean
  /** 다른 사람의 칸 — 「대신 기록」을 눌러야 쓸 수 있다 */
  locked?: boolean
}>()
const emit = defineEmits<{ result: [result: TestRunCaseResult]; note: [note: string] }>()

const RESULT_BUTTONS: { key: Exclude<TestRunCaseResult, 'PENDING'>; active: string; idle: string }[] = [
  { key: 'PASS',    active: 'bg-emerald-600 text-white', idle: 'bg-emerald-50 text-emerald-600 hover:bg-emerald-100 dark:bg-emerald-500/10 dark:text-emerald-400 dark:hover:bg-emerald-500/20' },
  { key: 'FAIL',    active: 'bg-rose-600 text-white',    idle: 'bg-rose-50 text-rose-600 hover:bg-rose-100 dark:bg-rose-500/10 dark:text-rose-400 dark:hover:bg-rose-500/20' },
  { key: 'BLOCKED', active: 'bg-amber-500 text-white',   idle: 'bg-amber-50 text-amber-600 hover:bg-amber-100 dark:bg-amber-500/10 dark:text-amber-400 dark:hover:bg-amber-500/20' },
  { key: 'SKIP',    active: 'bg-slate-600 text-white',   idle: 'bg-slate-100 text-slate-600 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700' },
  { key: 'NT',      active: 'bg-orange-700 text-white',  idle: 'bg-orange-50 text-orange-700 hover:bg-orange-100 dark:bg-orange-500/10 dark:text-orange-400 dark:hover:bg-orange-500/20' },
  { key: 'NA',      active: 'bg-violet-600 text-white',  idle: 'bg-violet-50 text-violet-600 hover:bg-violet-100 dark:bg-violet-500/10 dark:text-violet-400 dark:hover:bg-violet-500/20' },
]

const result = computed(() => slotResult(props.item, props.kind))
const note = computed(() => (props.kind === 'SUB' ? props.item.sub.note : props.item.note) ?? '')
/** 담당자가 아닌 사람이 기록했으면 그 이름 */
const recordedBy = computed(() => {
  const id = props.kind === 'SUB' ? props.item.sub.executedBy : props.item.executedBy
  return id != null && id !== props.ownerId ? props.members.find((m) => m.id === id)?.name ?? null : null
})

const unlocked = ref(false)
const readonly = computed(() => !!props.framed && (props.closed || (!!props.locked && !unlocked.value)))

const draft = ref(note.value)
function saveNote() {
  if (!props.closed && draft.value !== note.value) emit('note', draft.value)
}
</script>

<template>
  <section :class="framed && 'rounded-lg border border-slate-200 p-4 dark:border-slate-800'">
    <header v-if="framed" class="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs">
      <span class="font-medium text-slate-500 dark:text-slate-400">{{ $t(kind === 'SUB' ? 'testrun.suite.ownerSubId' : 'testrun.suite.ownerMainId') }}</span>
      <TestOwnerName :member-id="ownerId" :members="members" />
      <TestResultBadge v-if="readonly" :result="result" />
      <span v-if="recordedBy" class="text-slate-400 dark:text-slate-500">{{ $t('testrun.detail.recordedBy', { name: recordedBy }) }}</span>
      <button
        v-if="readonly && !closed"
        type="button"
        class="ml-auto inline-flex items-center gap-1 text-slate-500 hover:text-slate-800 dark:text-slate-400 dark:hover:text-slate-100"
        @click="unlocked = true"
      >
        <PencilLine class="h-3 w-3" /> {{ $t('testrun.detail.recordFor') }}
      </button>
    </header>

    <p v-if="readonly" :class="['mt-2 whitespace-pre-wrap text-sm', note ? 'text-slate-700 dark:text-slate-200' : 'text-slate-400 dark:text-slate-500']">{{ note || $t('testrun.detail.noNote') }}</p>
    <template v-else>
      <div :class="['flex flex-wrap items-center gap-2', framed && 'mt-3']">
        <button
          v-for="b in RESULT_BUTTONS"
          :key="b.key"
          type="button"
          :aria-pressed="result === b.key"
          :disabled="closed || saving"
          :class="[
            'rounded-md px-3 py-1.5 text-sm font-medium transition disabled:cursor-not-allowed disabled:opacity-50',
            result === b.key ? b.active : b.idle,
          ]"
          @click="emit('result', b.key)"
        >
          {{ $t('testrun.result.' + b.key.toLowerCase()) }}
        </button>
        <button
          v-if="result !== 'PENDING'"
          type="button"
          :disabled="closed || saving"
          class="inline-flex items-center gap-1 text-xs text-slate-400 hover:text-slate-600 disabled:cursor-not-allowed disabled:opacity-50 dark:text-slate-500 dark:hover:text-slate-300"
          @click="emit('result', 'PENDING')"
        >
          <RotateCcw class="h-3 w-3" /> {{ $t('testrun.detail.resetToPending') }}
        </button>
        <slot name="actions" />
      </div>
      <label :class="['block', framed ? 'mt-3' : 'mt-5']">
        <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.note') }}</span>
        <textarea
          v-model="draft"
          :rows="framed ? 2 : 3"
          maxlength="4000"
          :disabled="closed"
          :placeholder="$t('testrun.detail.notePlaceholder')"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 disabled:bg-slate-100 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500 dark:disabled:bg-slate-800"
          @blur="saveNote"
        />
      </label>
    </template>
  </section>
</template>
