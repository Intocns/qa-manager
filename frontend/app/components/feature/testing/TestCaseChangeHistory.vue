<script setup lang="ts">
import { ArrowRight, ChevronRight, ListRestart } from '@lucide/vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import { formatDateTime } from '~/utils/format'
import type { Member, TestCaseChange, TestCaseChangeField, TestCaseHistoryEntry, TestStep } from '~/types/api'

/**
 * 테스트 케이스 변경 이력 — 수정 한 번이 한 줄. 펼치면 바뀐 항목의 이전 → 새 값과,
 * 그 수정으로 결과를 초기화한 진행 중 런의 실행 항목(초기화 전 결과)이 보인다.
 */
const props = defineProps<{ entries: TestCaseHistoryEntry[]; members: Member[] }>()
const { t } = useI18n()

const PLATFORM_LABELS: Record<string, string> = { PC: 'PC', ANDROID: 'Android', IOS: 'iOS' }

/** 펼친 줄 — 가장 최근 수정은 처음부터 펼쳐 둔다 */
const opened = ref(new Set<number>())
watch(() => props.entries[0]?.id, (id) => { opened.value = new Set(id != null ? [id] : []) }, { immediate: true })
function toggle(id: number) {
  const next = new Set(opened.value)
  if (!next.delete(id)) next.add(id)
  opened.value = next
}

const memberName = (id: number | null) => props.members.find((m) => m.id === id)?.name ?? t('testcase.changes.unknownMember')

function fieldLabel(field: TestCaseChangeField): string {
  if (field === 'title') return t('testcase.modal.titleLabel')
  if (field === 'precondition') return t('testcase.modal.preconditionLabel')
  if (field === 'steps') return t('testcase.modal.stepsLabel')
  if (field === 'priority') return t('testcase.modal.priorityLabel')
  return t(`testcase.fields.${field}`)
}

const stepsOf = (v: TestCaseChange['before']): TestStep[] => (Array.isArray(v) ? v : [])
const textOf = (v: TestCaseChange['before']): string | null => (typeof v === 'string' && v !== '' ? v : null)
</script>

<template>
  <ol class="space-y-2">
    <li v-for="e in entries" :key="e.id" class="rounded-lg border border-slate-100 dark:border-slate-800">
      <button
        type="button"
        class="flex w-full flex-wrap items-center gap-x-2 gap-y-1 px-4 py-3 text-left"
        :aria-expanded="opened.has(e.id)"
        @click="toggle(e.id)"
      >
        <ChevronRight :class="['h-3.5 w-3.5 shrink-0 text-slate-400 transition-transform dark:text-slate-500', opened.has(e.id) && 'rotate-90']" />
        <span class="text-sm font-medium text-slate-700 dark:text-slate-200">{{ memberName(e.memberId) }}</span>
        <span class="text-xs tabular-nums text-slate-400 dark:text-slate-500">{{ formatDateTime(e.createdAt) }}</span>
        <span class="ml-auto flex flex-wrap items-center justify-end gap-1">
          <span
            v-for="c in e.changes"
            :key="c.field"
            class="rounded bg-slate-100 px-1.5 py-0.5 text-2xs text-slate-600 dark:bg-slate-800 dark:text-slate-300"
          >{{ fieldLabel(c.field) }}</span>
          <span
            v-if="e.resets?.length"
            class="inline-flex items-center gap-0.5 rounded bg-amber-50 px-1.5 py-0.5 text-2xs font-medium text-amber-700 dark:bg-amber-500/10 dark:text-amber-400"
          >
            <ListRestart class="h-3 w-3" /> {{ $t('testcase.changes.resetCount', { n: e.resets.length }) }}
          </span>
        </span>
      </button>

      <div v-if="opened.has(e.id)" class="space-y-3 border-t border-slate-100 px-4 py-3 dark:border-slate-800">
        <div v-for="c in e.changes" :key="c.field">
          <p class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ fieldLabel(c.field) }}</p>
          <!-- 스텝: 이전·새 목록을 나란히 -->
          <div v-if="c.field === 'steps'" class="mt-1 grid gap-2 md:grid-cols-2">
            <div
              v-for="side in (['before', 'after'] as const)"
              :key="side"
              :class="[
                'rounded-md px-3 py-2',
                side === 'before' ? 'bg-slate-50 dark:bg-slate-800/50' : 'bg-emerald-50/60 dark:bg-emerald-500/10',
              ]"
            >
              <p class="text-2xs text-slate-400 dark:text-slate-500">{{ $t(`testcase.changes.${side}`) }}</p>
              <p v-if="stepsOf(c[side]).length === 0" class="mt-1 text-xs text-slate-400 dark:text-slate-500">{{ $t('testcase.panel.empty') }}</p>
              <ol v-else class="mt-1 space-y-1.5">
                <li v-for="(s, i) in stepsOf(c[side])" :key="i" class="flex gap-1.5 text-xs">
                  <span class="w-4 shrink-0 text-right tabular-nums text-slate-400 dark:text-slate-500">{{ i + 1 }}</span>
                  <span class="min-w-0">
                    <span :class="['block whitespace-pre-wrap break-words', side === 'before' ? 'text-slate-500 dark:text-slate-400' : 'text-slate-700 dark:text-slate-200']">{{ s.action }}</span>
                    <span v-if="s.expected" class="block whitespace-pre-wrap break-words text-slate-400 dark:text-slate-500">→ {{ s.expected }}</span>
                  </span>
                </li>
              </ol>
            </div>
          </div>
          <!-- 그 밖의 항목: 이전 → 새 값 -->
          <p v-else class="mt-1 flex flex-wrap items-start gap-x-2 gap-y-1 text-xs">
            <span class="min-w-0 whitespace-pre-wrap break-words text-slate-500 line-through decoration-slate-300 dark:text-slate-400 dark:decoration-slate-600">{{ textOf(c.before) ?? $t('testcase.panel.empty') }}</span>
            <ArrowRight class="mt-0.5 h-3 w-3 shrink-0 text-slate-400 dark:text-slate-500" />
            <span class="min-w-0 whitespace-pre-wrap break-words text-slate-700 dark:text-slate-200">{{ textOf(c.after) ?? $t('testcase.panel.empty') }}</span>
          </p>
        </div>

        <!-- 초기화한 런 결과 -->
        <div v-if="e.resets?.length">
          <p class="flex items-center gap-1 text-xs font-medium text-amber-700 dark:text-amber-400">
            <ListRestart class="h-3 w-3 shrink-0" /> {{ $t('testcase.changes.resetTitle') }}
          </p>
          <ul class="mt-1 space-y-1">
            <li v-for="(r, i) in e.resets" :key="i" class="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs">
              <NuxtLink :to="`/run/${r.runId}`" class="font-medium text-slate-700 hover:text-emerald-600 hover:underline dark:text-slate-200 dark:hover:text-emerald-400">{{ r.runName ?? `#${r.runId}` }}</NuxtLink>
              <span class="text-slate-500 dark:text-slate-400">{{ r.platform ? PLATFORM_LABELS[r.platform] ?? r.platform : $t('testrun.platform.common') }}</span>
              <span v-if="r.branchLabel" class="rounded bg-slate-100 px-1.5 py-0.5 text-2xs text-slate-600 dark:bg-slate-800 dark:text-slate-300">{{ r.branchLabel }}</span>
              <span class="text-slate-400 dark:text-slate-500">{{ $t('testrun.report.role.MAIN') }}</span>
              <TestResultBadge :result="r.mainResult" />
              <template v-if="r.subResult !== 'PENDING'">
                <span class="text-slate-400 dark:text-slate-500">{{ $t('testrun.report.role.SUB') }}</span>
                <TestResultBadge :result="r.subResult" />
              </template>
              <ArrowRight class="h-3 w-3 shrink-0 text-slate-400 dark:text-slate-500" />
              <TestResultBadge result="PENDING" />
            </li>
          </ul>
        </div>
      </div>
    </li>
  </ol>
</template>
