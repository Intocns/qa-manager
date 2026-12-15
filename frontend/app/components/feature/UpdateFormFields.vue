<script setup lang="ts">
import AppSelect from '~/components/base/AppSelect.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import { UPDATE_CONTENT_MAX, type UpdateCreateRequest } from '~/types/api'

// 편집기 라이브러리는 이 칸을 보일 때만 내려받는다
const RichTextEditor = defineAsyncComponent(() => import('~/components/base/RichTextEditor.vue'))

/** 업데이트의 버전·상태·제목·내용 입력 — 새로 만들기, 수정, 복제 화면 공용 */
defineProps<{
  versionLabel?: string
  /** 복제본은 항상 진행중으로 시작하므로 상태를 고르지 않는다 */
  hideStatus?: boolean
}>()
const version = defineModel<string>('version', { required: true })
const title = defineModel<string>('title', { required: true })
const description = defineModel<string>('description', { required: true })
const status = defineModel<UpdateCreateRequest['status']>('status')

const { updateStatus } = useSelectOptions()
const statusOptions = computed(() => upperOptions(updateStatus.value))
const contentLabelId = useId()
</script>

<template>
  <div class="space-y-4 rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
    <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
      <label class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ versionLabel ?? $t('project.updateModal.version') }}</span>
        <input
          v-model="version"
          type="text"
          required
          maxlength="50"
          placeholder="v1.2.0"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
        />
      </label>
      <label v-if="!hideStatus" class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.updateModal.status') }}</span>
        <AppSelect v-model="status" class="mt-1" size="md" :options="statusOptions" />
      </label>
      <label :class="['block', hideStatus ? 'lg:col-span-3' : 'sm:col-span-2']">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.updateModal.title') }}</span>
        <input
          v-model="title"
          type="text"
          required
          maxlength="200"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
        />
      </label>
    </div>
    <div>
      <span :id="contentLabelId" class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.updateModal.content') }}</span>
      <RichTextEditor
        v-model="description"
        class="mt-1"
        grow
        :max-length="UPDATE_CONTENT_MAX"
        :placeholder="$t('project.updateModal.contentPlaceholder')"
        :labelledby="contentLabelId"
      />
    </div>
  </div>
</template>
