<script setup lang="ts">
import { ChevronDown, Pencil, Pin, PinOff, Trash2 } from '@lucide/vue'
import StatusBadge from '~/components/base/StatusBadge.vue'
import ExpandableText from '~/components/base/ExpandableText.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import type { Project } from '~/types/api'

const props = defineProps<{
  project: Project
  totalQA: number
  resolvedCount: number
  updateCount: number
}>()
const emit = defineEmits<{
  changeStatus: [status: 'ACTIVE' | 'PAUSED' | 'COMPLETED']
  edit: []
  remove: []
  togglePin: []
}>()

const { t } = useI18n()
const { projectStatus } = useSelectOptions()
/** "상태: 진행중" 꼴 라벨, 값은 API enum */
const statusOptions = computed(() => upperOptions(projectStatus.value)
  .map((o) => ({ value: o.value, label: t('project.header.statusOption', { status: o.label }) })))

const progress = computed(() => (props.totalQA > 0
  ? Math.round((props.resolvedCount / props.totalQA) * 100)
  : 0))

/** 펼친 헤더(설명·생성일·QA 요약)를 볼지 — 기본은 접힘. 브라우저에 기억한다(서버 렌더와 어긋나지 않게 마운트 뒤에 읽음). */
const expanded = useLocalStorage('qa-manager:project-header-expanded', false, { initOnMounted: true })

function onSelectStatus(v: 'ACTIVE' | 'PAUSED' | 'COMPLETED') {
  emit('changeStatus', v)
}
</script>

<template>
  <header :class="['rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900', expanded ? 'p-5 md:p-6' : 'px-4 py-3']">
    <div :class="['flex flex-col gap-3 md:flex-row md:justify-between', expanded ? 'md:items-start' : 'md:items-center']">
      <div class="flex min-w-0 flex-1 items-start gap-3">
        <button
          type="button"
          :aria-expanded="expanded"
          :title="expanded ? $t('project.header.collapse') : $t('project.header.expand')"
          :class="['shrink-0 rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200', expanded ? 'mt-0.5 md:mt-1' : 'mt-0.5']"
          @click="expanded = !expanded"
        >
          <ChevronDown :class="['h-4 w-4 transition-transform', expanded ? '' : '-rotate-90']" />
        </button>
        <div class="min-w-0 flex-1">
          <h1 :class="['truncate font-bold text-slate-800 dark:text-slate-100', expanded ? 'text-xl md:text-2xl' : 'text-lg']">{{ project.name }}</h1>
          <template v-if="expanded">
            <ExpandableText v-if="project.description" :text="project.description" :lines="3" class="mt-2 max-w-3xl" />
            <div class="mt-3 flex items-center gap-2 text-xs text-slate-400 dark:text-slate-500">
              <span>{{ $t('project.header.createdAt', { date: project.createdAt?.slice(0, 10) }) }}</span>
              <span>·</span>
              <span>{{ $t('project.header.updateCount', updateCount) }}</span>
              <span>·</span>
              <span>{{ $t('project.header.qaSummary', { total: totalQA, resolved: resolvedCount }) }}</span>
            </div>
          </template>
        </div>
        <!-- 접힌 헤더: 진행률을 제목 옆에 작게 -->
        <div v-if="!expanded" class="hidden shrink-0 items-center gap-2 self-center sm:flex" :title="$t('project.header.qaSummary', { total: totalQA, resolved: resolvedCount })">
          <div class="h-1.5 w-24 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
            <div class="h-full rounded-full bg-emerald-400 transition-all" :style="{ width: `${progress}%` }" />
          </div>
          <span class="text-xs font-medium tabular-nums text-slate-500 dark:text-slate-400">{{ progress }}%</span>
        </div>
      </div>
      <div class="flex shrink-0 items-center gap-3">
        <button
          type="button"
          :class="[
            'inline-flex h-8 w-8 items-center justify-center rounded-md border transition',
            project.pinned
              ? 'border-emerald-200 bg-emerald-50 text-emerald-600 hover:bg-emerald-100 dark:border-emerald-500/30 dark:bg-emerald-500/10 dark:text-emerald-400 dark:hover:bg-emerald-500/20'
              : 'border-slate-200 text-slate-500 hover:bg-slate-50 hover:text-slate-700 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-slate-800/60 dark:hover:text-slate-200',
          ]"
          :title="project.pinned ? $t('project.header.unpin') : $t('project.header.pin')"
          @click="emit('togglePin')"
        >
          <component :is="project.pinned ? Pin : PinOff" class="h-4 w-4" />
        </button>
        <StatusBadge :status="project.status" />
        <AppSelect
          size="sm"
          :model-value="project.status === 'active' ? 'ACTIVE' : project.status === 'paused' ? 'PAUSED' : 'COMPLETED'"
          :options="statusOptions"
          @update:model-value="onSelectStatus"
        />
        <button
          type="button"
          class="inline-flex h-8 w-8 items-center justify-center rounded-md border border-slate-200 text-slate-500 hover:bg-slate-50 hover:text-emerald-600 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-slate-800/60 dark:hover:text-emerald-400"
          :title="$t('project.header.editProject')"
          @click="emit('edit')"
        >
          <Pencil class="h-4 w-4" />
        </button>
        <button
          type="button"
          class="inline-flex h-8 w-8 items-center justify-center rounded-md border border-slate-200 text-slate-500 hover:bg-red-50 hover:text-red-600 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-red-500/10 dark:hover:text-red-400"
          :title="$t('project.header.deleteProject')"
          @click="emit('remove')"
        >
          <Trash2 class="h-4 w-4" />
        </button>
      </div>
    </div>

    <div v-if="expanded" class="mt-4 flex items-center gap-3">
      <div class="h-1.5 flex-1 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
        <div class="h-full rounded-full bg-emerald-400 transition-all" :style="{ width: `${progress}%` }" />
      </div>
      <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ progress }}%</span>
    </div>
  </header>
</template>
