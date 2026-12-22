<script setup lang="ts">
import { History, Undo2 } from '@lucide/vue'
import type { QaHistoryEntry } from '~/types/api'
import { timeAgo } from '~/utils/format'
import { markdownToPlain } from '~/utils/markdownText'

/** 코멘트 타임라인 사이에 끼는 변경 이력 한 줄. 코멘트보다 눈에 덜 띄게 작게 그린다. */
defineProps<{
  entry: QaHistoryEntry
  /** 되돌리기 요청 중인 이력 id. 그동안 버튼을 막는다. */
  revertingId?: number | null
  /** 읽기 전용(다른 화면에 붙일 때) — 되돌리기 버튼을 숨긴다 */
  readonly?: boolean
}>()
defineEmits<{ revert: [entry: QaHistoryEntry] }>()

const { t } = useI18n()

const fieldLabelKeys: Record<string, string> = {
  status: 'qa.fields.status',
  priority: 'qa.fields.priority',
  tester: 'common.roles.tester',
  assignee1: 'common.roles.assignee1',
  assignee2: 'common.roles.assignee2',
  title: 'qa.fields.title',
  description: 'qa.fields.description',
  category: 'qa.fields.category',
  update: 'qa.fields.update',
}

function fieldLabel(field: string): string {
  const key = fieldLabelKeys[field]
  return key ? t(key) : field
}

// status / priority 의 oldValue·newValue 는 영어 code 로 저장되므로 표시 시 현재 언어로 변환.
const STATUS_VALUES = new Set(['needs_fix', 'in_progress', 'fix_done', 'confirmed', 'on_hold', 'needs_recheck', 'not_applicable'])
const PRIORITY_VALUES = new Set(['low', 'medium', 'high', 'critical'])

function displayValue(field: string, value: string | null | undefined): string {
  if (value == null || value === '') return '—'
  if (field === 'status' && STATUS_VALUES.has(value)) return t(`common.qaStatus.${value}`)
  if (field === 'priority' && PRIORITY_VALUES.has(value)) return t(`common.priority.${value}`)
  if (field === 'description') return markdownToPlain(value) || value
  return value
}
</script>

<template>
  <!-- 되돌린 이력은 지우지 않고 흐리게 남긴다 -->
  <div class="flex items-start gap-3 text-xs text-slate-500 dark:text-slate-400" :class="{ 'opacity-50': entry.revertedAt }">
    <!-- 코멘트 아바타(w-8) 열에 맞춘 아이콘 -->
    <div class="flex w-8 shrink-0 justify-center pt-0.5">
      <span class="flex h-5 w-5 items-center justify-center rounded-full bg-slate-100 text-slate-400 dark:bg-slate-800 dark:text-slate-500">
        <History class="h-3 w-3" />
      </span>
    </div>
    <div class="min-w-0 flex-1 leading-5">
      <template v-if="entry.field === 'image_added' || entry.field === 'image_removed'">
        <span class="font-medium text-slate-600 dark:text-slate-300">{{ entry.changedBy?.name ?? $t('qa.history.system') }}</span>
        {{ entry.field === 'image_added' ? $t('qa.history.addedImage') : $t('qa.history.removedImage') }}
        <a
          v-if="entry.field === 'image_added' ? entry.newValue : entry.oldValue"
          :href="(entry.field === 'image_added' ? entry.newValue : entry.oldValue) ?? undefined"
          target="_blank"
          rel="noopener noreferrer"
          class="ml-1 inline-block align-middle"
        >
          <img
            :src="(entry.field === 'image_added' ? entry.newValue : entry.oldValue) ?? undefined"
            :alt="entry.field === 'image_added' ? $t('qa.history.addedImageAlt') : $t('qa.history.removedImageAlt')"
            :class="['h-8 w-8 rounded border border-slate-200 object-cover dark:border-slate-800', entry.field === 'image_removed' && 'opacity-60 grayscale']"
          />
        </a>
      </template>
      <template v-else>
        <span class="font-medium text-slate-600 dark:text-slate-300">{{ entry.changedBy?.name ?? $t('qa.history.system') }}</span>
        {{ $t('qa.history.changedBy') }} <span class="font-medium text-slate-600 dark:text-slate-300">{{ fieldLabel(entry.field) }}</span>{{ $t('qa.history.fieldObjectParticle') }}
        <span class="mx-0.5 inline-block max-w-[16rem] truncate rounded bg-slate-100 px-1 align-bottom dark:bg-slate-800" :title="displayValue(entry.field, entry.oldValue)">{{ displayValue(entry.field, entry.oldValue) }}</span>
        <span class="text-slate-400 dark:text-slate-500">→</span>
        <span class="mx-0.5 inline-block max-w-[16rem] truncate rounded bg-emerald-50 px-1 align-bottom text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400" :title="displayValue(entry.field, entry.newValue)">{{ displayValue(entry.field, entry.newValue) }}</span>
        {{ $t('qa.history.changedTo') }}
      </template>
      <span class="ml-1.5 whitespace-nowrap text-slate-400 dark:text-slate-500">{{ timeAgo(entry.changedAt) }}</span>
      <span
        v-if="entry.revertedAt"
        class="ml-1.5 whitespace-nowrap rounded bg-slate-100 px-1 py-0.5 font-medium text-slate-500 dark:bg-slate-800 dark:text-slate-400"
        :title="timeAgo(entry.revertedAt)"
      >{{ $t('qa.history.reverted') }}</span>
      <button
        v-else-if="entry.canRevert && !readonly"
        type="button"
        :disabled="revertingId != null"
        class="ml-1 inline-flex items-center gap-0.5 whitespace-nowrap rounded px-1 py-0.5 align-bottom font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-700 disabled:opacity-40 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-slate-200"
        @click="$emit('revert', entry)"
      >
        <Undo2 class="h-3 w-3" :class="{ 'animate-pulse': revertingId === entry.id }" />
        {{ $t('qa.history.revert') }}
      </button>
    </div>
  </div>
</template>
