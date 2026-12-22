<script setup lang="ts">
import AppDialog from '~/components/base/AppDialog.vue'
import { isClosedQaStatus, QA_STATUS_KEYS } from '~/composables/useSelectOptions'
import type { QaItem, QaStatus } from '~/types/api'

/**
 * QA 로 런 만들기 — 넣을 QA 상태를 고르면 그 QA 들에 연결된 테스트 케이스를 모아 새 런 화면으로 넘긴다.
 * 기본은 확인완료를 뺀 상태 전부. 테스트 케이스가 없는 QA 는 런에 넣을 수 없어 항상 빠진다.
 */
const props = defineProps<{ items: QaItem[] | null }>()
const emit = defineEmits<{ close: []; confirm: [caseIds: number[]] }>()

/** 색상은 StatusBadge · 필터 칩과 같다 */
const STATUS_CLS: Record<QaStatus, string> = {
  needs_fix: 'border-rose-200 bg-rose-50 text-rose-600 dark:border-rose-500/30 dark:bg-rose-500/10 dark:text-rose-400',
  in_progress: 'border-blue-200 bg-blue-50 text-blue-600 dark:border-blue-500/30 dark:bg-blue-500/10 dark:text-blue-400',
  fix_done: 'border-amber-200 bg-amber-50 text-amber-600 dark:border-amber-500/30 dark:bg-amber-500/10 dark:text-amber-400',
  confirmed: 'border-emerald-200 bg-emerald-50 text-emerald-600 dark:border-emerald-500/30 dark:bg-emerald-500/10 dark:text-emerald-400',
  on_hold: 'border-slate-300 bg-slate-100 text-slate-700 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-200',
  needs_recheck: 'border-purple-200 bg-purple-50 text-purple-600 dark:border-purple-500/30 dark:bg-purple-500/10 dark:text-purple-400',
  not_applicable: 'border-zinc-200 bg-zinc-50 text-zinc-400 dark:border-zinc-700 dark:bg-zinc-800/60 dark:text-zinc-500',
}
const IDLE_CLS = 'border-slate-200 bg-white text-slate-500 hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-400 dark:hover:bg-slate-800/60'

const linked = computed(() => (props.items ?? []).filter((q) => q.testCaseId != null))
const noCase = computed(() => (props.items?.length ?? 0) - linked.value.length)
/** 테스트 케이스가 연결된 QA 가 있는 상태만 칩으로 보인다 */
const counts = computed(() => {
  const m = new Map<QaStatus, number>()
  for (const q of linked.value) m.set(q.status, (m.get(q.status) ?? 0) + 1)
  return m
})
const statuses = computed(() => QA_STATUS_KEYS.filter((s) => counts.value.has(s)))

const picked = ref(new Set<QaStatus>())
watch(() => props.items, (items) => {
  if (!items) return
  const open = statuses.value.filter((s) => !isClosedQaStatus(s))
  picked.value = new Set(open.length > 0 ? open : statuses.value)
}, { immediate: true })

function toggle(s: QaStatus) {
  const next = new Set(picked.value)
  if (!next.delete(s)) next.add(s)
  picked.value = next
}

const pickedQa = computed(() => linked.value.filter((q) => picked.value.has(q.status)))
const caseIds = computed(() => [...new Set(pickedQa.value.map((q) => q.testCaseId!))])
</script>

<template>
  <AppDialog :open="items != null" :title="$t('project.runFromQa.title')" max-width="max-w-md" @close="emit('close')">
    <div class="space-y-4">
      <div>
        <p class="text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.runFromQa.statusLabel') }}</p>
        <div class="mt-2 flex flex-wrap gap-1.5" role="group" :aria-label="$t('qa.fields.status')">
          <button
            v-for="s in statuses"
            :key="s"
            type="button"
            :aria-pressed="picked.has(s)"
            :class="['inline-flex items-center gap-1 whitespace-nowrap rounded-full border px-2.5 py-1 text-xs font-medium transition', picked.has(s) ? STATUS_CLS[s] : IDLE_CLS]"
            @click="toggle(s)"
          >
            {{ $t('common.qaStatus.' + s) }}
            <span class="tabular-nums opacity-70">{{ counts.get(s) }}</span>
          </button>
        </div>
      </div>
      <p class="text-sm text-slate-700 dark:text-slate-200">
        {{ caseIds.length > 0 ? $t('project.runFromQa.confirm', { qa: pickedQa.length, cases: caseIds.length }) : $t('project.runFromQa.empty') }}
      </p>
      <p v-if="noCase > 0" class="text-xs text-slate-400 dark:text-slate-500">{{ $t('project.runFromQa.skipped', { n: noCase }) }}</p>
    </div>
    <template #footer>
      <button
        type="button"
        class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
        @click="emit('close')"
      >{{ $t('common.actions.cancel') }}</button>
      <button
        type="button"
        :disabled="caseIds.length === 0"
        class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
        @click="emit('confirm', caseIds)"
      >{{ $t('project.runFromQa.submit') }}</button>
    </template>
  </AppDialog>
</template>
