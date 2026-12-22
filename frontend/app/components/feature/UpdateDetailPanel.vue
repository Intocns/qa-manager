<script setup lang="ts">
import { Copy, Pencil, Pin, PinOff, Plus, Trash2 } from '@lucide/vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import { markdownToPlain } from '~/utils/markdownText'
import { emptyQaFilter, saveQaFilter } from '~/utils/qaFilter'
import TestRunSummary from '~/components/feature/testing/TestRunSummary.vue'
import QaPreviewCard from '~/components/feature/QaPreviewCard.vue'
import { formatDate } from '~/utils/format'
import type { ProjectUpdate, QaItem, QaStatus, QaStatusUpper, TestRun, UpdateStatus } from '~/types/api'

const RichTextView = defineAsyncComponent(() => import('~/components/base/RichTextView.vue'))

/** 프로젝트 개요 오른쪽 — 왼쪽 목록에서 고른 업데이트의 내용·테스트 런·QA */
const props = defineProps<{
  update: ProjectUpdate
  items: QaItem[]
  runs?: TestRun[]
  pinned: boolean
  /** 필터가 걸렸을 때: 이 업데이트의 전체 QA 수. items(일치 항목)와 다르면 '일치 n / 전체 m' 으로 보인다. */
  totalCount?: number
}>()
const emit = defineEmits<{
  changeStatus: [updateId: number, status: 'IN_PROGRESS' | 'TESTING' | 'RELEASED']
  addQa: [updateId: number]
  newRun: [updateId: number]
  duplicateRun: [run: TestRun]
  edit: [update: ProjectUpdate]
  duplicate: [update: ProjectUpdate]
  remove: [update: ProjectUpdate]
  togglePin: [updateId: number]
  changeQaStatus: [qaId: number, status: QaStatusUpper]
}>()

const preview = useHoverPreview<QaItem>()

/* 내용이 길면 접어서 테스트 런과 QA 가 바로 보이게 한다 (업데이트를 바꾸면 상위가 key 로 새로 만든다) */
const descriptionEl = ref<HTMLElement | null>(null)
const descriptionOpen = ref(false)
const descriptionOverflows = ref(false)
useResizeObserver(descriptionEl, () => {
  const el = descriptionEl.value
  if (el && !descriptionOpen.value) descriptionOverflows.value = el.scrollHeight - el.clientHeight > 1
})

const partial = computed(() => props.totalCount != null && props.totalCount !== props.items.length)

/** 헤더에 표시할 상태별 QA 개수 (0건인 상태는 생략). 색상은 StatusBadge 와 동일. */
const STATUS_META: { key: QaStatus; cls: string }[] = [
  { key: 'needs_fix',     cls: 'bg-rose-50 text-rose-600 dark:bg-rose-500/10 dark:text-rose-400' },
  { key: 'in_progress',   cls: 'bg-blue-50 text-blue-600 dark:bg-blue-500/10 dark:text-blue-400' },
  { key: 'fix_done',      cls: 'bg-amber-50 text-amber-600 dark:bg-amber-500/10 dark:text-amber-400' },
  { key: 'confirmed',     cls: 'bg-emerald-50 text-emerald-600 dark:bg-emerald-500/10 dark:text-emerald-400' },
  { key: 'on_hold',       cls: 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300' },
  { key: 'needs_recheck', cls: 'bg-purple-50 text-purple-600 dark:bg-purple-500/10 dark:text-purple-400' },
  { key: 'not_applicable', cls: 'bg-zinc-50 text-zinc-400 dark:bg-zinc-800/60 dark:text-zinc-500' },
]
const statusCounts = computed(() =>
  STATUS_META
    .map((m) => ({ ...m, count: props.items.filter((q) => q.status === m.key).length }))
    .filter((m) => m.count > 0),
)

const upperStatus = computed<'IN_PROGRESS' | 'TESTING' | 'RELEASED'>(() => {
  switch (props.update.status) {
    case 'in_progress': return 'IN_PROGRESS'
    case 'testing':     return 'TESTING'
    case 'released':    return 'RELEASED'
  }
})

const { t } = useI18n()
const { updateStatus, qaStatus } = useSelectOptions()
/** "상태: 진행중" 꼴 라벨, 값은 API enum */
const statusOptions = computed(() => upperOptions(updateStatus.value)
  .map((o) => ({ value: o.value, label: t('project.accordion.statusOption', { status: o.label }) })))
const qaStatusOptions = computed(() => upperOptions(qaStatus.value))

function onChangeStatus(v: 'IN_PROGRESS' | 'TESTING' | 'RELEASED') {
  emit('changeStatus', props.update.id, v)
}

function onChangeQaStatus(qaId: number, v: QaStatusUpper) {
  emit('changeQaStatus', qaId, v)
}

/** QA 행 클릭 시 상세 사이드바가 이 프로젝트·업데이트로 스코프되도록 필터를 저장. */
function rememberFilter() {
  saveQaFilter({
    ...emptyQaFilter(),
    projectId: String(props.update.projectId),
    updateId: String(props.update.id),
  })
}
</script>

<template>
  <div class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
    <div class="flex flex-wrap items-center gap-x-3 gap-y-2 px-5 py-3">
      <h3 class="flex min-w-0 items-center gap-3 text-sm font-semibold text-slate-800 dark:text-slate-100">
        <span class="shrink-0 rounded bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-600 dark:bg-slate-800 dark:text-slate-300">
          {{ update.version }}
        </span>
        <span class="break-words">{{ update.title }}</span>
      </h3>
      <div class="ml-auto flex flex-wrap items-center justify-end gap-1.5 text-xs">
        <span
          v-for="sc in statusCounts"
          :key="sc.key"
          :class="['inline-flex items-center whitespace-nowrap rounded-full px-2 py-0.5 font-medium', sc.cls]"
        >
          {{ $t('common.qaStatus.' + sc.key) }} {{ sc.count }}
        </span>
      </div>
    </div>

    <div class="space-y-4 border-t border-slate-200 bg-slate-50 px-5 py-4 dark:border-slate-800 dark:bg-slate-950">
      <!-- 도구 줄: 업데이트 상태·QA 추가·수정·복제·삭제 -->
      <div class="flex flex-wrap items-center gap-2 border-b border-slate-200 pb-3 dark:border-slate-800">
        <AppSelect
          size="xs"
          :model-value="upperStatus"
          :options="statusOptions"
          @update:model-value="onChangeStatus"
        />
        <button
          type="button"
          class="ml-auto inline-flex items-center gap-1 rounded-md bg-blue-500 px-2.5 py-1 text-xs font-medium text-white hover:bg-blue-600"
          @click="emit('addQa', update.id)"
        >
          <Plus class="h-3.5 w-3.5" /> {{ $t('project.accordion.addQa') }}
        </button>
        <button
          type="button"
          :aria-pressed="pinned"
          :class="[
            'inline-flex h-7 w-7 items-center justify-center rounded-md border hover:bg-slate-50 dark:hover:bg-slate-800/60',
            pinned
              ? 'border-emerald-300 text-emerald-600 dark:border-emerald-500/40 dark:text-emerald-400'
              : 'border-slate-200 text-slate-500 hover:text-emerald-600 dark:border-slate-800 dark:text-slate-400 dark:hover:text-emerald-400',
          ]"
          :title="$t(pinned ? 'project.header.unpin' : 'project.header.pin')"
          :aria-label="$t(pinned ? 'project.header.unpin' : 'project.header.pin')"
          @click="emit('togglePin', update.id)"
        >
          <component :is="pinned ? Pin : PinOff" class="h-3.5 w-3.5" />
        </button>
        <button
          type="button"
          class="inline-flex h-7 w-7 items-center justify-center rounded-md border border-slate-200 text-slate-500 hover:bg-slate-50 hover:text-emerald-600 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-slate-800/60 dark:hover:text-emerald-400"
          :title="$t('project.accordion.editUpdate')"
          @click="emit('edit', update)"
        >
          <Pencil class="h-3.5 w-3.5" />
        </button>
        <button
          type="button"
          class="inline-flex h-7 w-7 items-center justify-center rounded-md border border-slate-200 text-slate-500 hover:bg-slate-50 hover:text-emerald-600 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-slate-800/60 dark:hover:text-emerald-400"
          :title="$t('project.accordion.duplicateUpdate')"
          :aria-label="$t('project.accordion.duplicateUpdate')"
          @click="emit('duplicate', update)"
        >
          <Copy class="h-3.5 w-3.5" />
        </button>
        <button
          type="button"
          class="inline-flex h-7 w-7 items-center justify-center rounded-md border border-slate-200 text-slate-500 hover:bg-red-50 hover:text-red-600 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-red-500/10 dark:hover:text-red-400"
          :title="$t('project.accordion.deleteUpdate')"
          @click="emit('remove', update)"
        >
          <Trash2 class="h-3.5 w-3.5" />
        </button>
      </div>

      <div v-if="update.description">
        <div ref="descriptionEl" :class="descriptionOpen ? '' : 'max-h-48 overflow-hidden'">
          <RichTextView :text="update.description" />
        </div>
        <button
          v-if="descriptionOverflows"
          type="button"
          :aria-expanded="descriptionOpen"
          class="mt-1 text-xs font-medium text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300"
          @click="descriptionOpen = !descriptionOpen"
        >{{ descriptionOpen ? $t('qa.expandable.less') : $t('qa.expandable.more') }}</button>
      </div>

      <!-- 테스트 런 (카드 머리에 제목·새 런 버튼이 있다) -->
      <TestRunSummary class="bg-white dark:bg-slate-900" :runs="runs ?? []" @new-run="emit('newRun', update.id)" @duplicate="(run) => emit('duplicateRun', run)" />

      <!-- QA 항목 -->
      <section>
        <h4 class="mb-1.5 flex items-center gap-1.5 text-xs font-semibold text-slate-500 dark:text-slate-400">
          {{ $t('project.accordion.qaSection') }}
          <span class="tabular-nums font-normal text-slate-400 dark:text-slate-500">{{ partial ? `${items.length}/${totalCount}` : items.length }}</span>
        </h4>

      <ul v-if="items.length > 0" class="divide-y divide-slate-100 overflow-hidden rounded-lg border border-slate-200 bg-white dark:divide-slate-800 dark:border-slate-800 dark:bg-slate-900">
        <li
          v-for="q in items"
          :key="q.id"
          class="cursor-pointer px-4 py-3 transition hover:bg-slate-50 dark:hover:bg-slate-800/60"
          @click="rememberFilter(); $router.push(`/qa/${q.id}`)"
          @mouseenter="preview.show(q, $event)"
          @mouseleave="preview.hide()"
        >
          <div class="flex items-start justify-between gap-3">
            <div class="min-w-0">
              <p class="line-clamp-1 text-sm font-medium text-slate-800 dark:text-slate-100"><span class="mr-1.5 font-normal tabular-nums text-slate-400 dark:text-slate-500">#{{ q.id }}</span>{{ q.title }}</p>
              <p v-if="q.description" class="mt-0.5 line-clamp-1 text-xs text-slate-400 dark:text-slate-500">{{ markdownToPlain(q.description) }}</p>
            </div>
            <div class="flex shrink-0 items-center gap-2">
              <span
                v-if="q.updatedAt"
                class="hidden whitespace-nowrap text-xs tabular-nums text-slate-400 sm:inline dark:text-slate-500"
                :title="$t('qa.list.colUpdatedAt')"
              >{{ formatDate(q.updatedAt) }}</span>
              <AppSelect
                size="xs"
                :model-value="(q.status.toUpperCase() as QaStatusUpper)"
                :options="qaStatusOptions"
                @update:model-value="(v) => onChangeQaStatus(q.id, v)"
                @click.stop
              />
              <PriorityBadge :priority="q.priority" />
            </div>
          </div>
        </li>
      </ul>
      <div v-else class="rounded-lg border border-dashed border-slate-300 bg-white px-4 py-6 text-center text-xs text-slate-400 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-500">
        {{ partial ? $t('qa.filter.noMatch') : $t('project.accordion.emptyQa') }}
      </div>
      </section>
    </div>
    <QaPreviewCard :item="preview.item.value" :anchor="preview.anchor.value" />
  </div>
</template>
