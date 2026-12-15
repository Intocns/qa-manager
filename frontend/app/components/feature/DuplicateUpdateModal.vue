<script setup lang="ts">
import AppDialog from '~/components/base/AppDialog.vue'
import { UPDATE_CONTENT_MAX, type ProjectUpdate } from '~/types/api'

// 편집기 라이브러리는 모달을 열 때만 내려받는다
const RichTextEditor = defineAsyncComponent(() => import('~/components/base/RichTextEditor.vue'))

const props = defineProps<{
  open: boolean
  /** 복제할 원본 업데이트 */
  update: ProjectUpdate | null
  /** 원본의 QA·테스트 런 수 — 옵션 옆에 무엇이 복제되는지 보여 준다 */
  qaCount: number
  runCount: number
}>()
const emit = defineEmits<{ close: []; duplicated: [update: ProjectUpdate] }>()

const updates = useUpdates()
const { confirmDialog } = useAppDialog()
const { t } = useI18n()

const form = reactive({ version: '', title: '', description: '', copyQaItems: false, copyTestResults: false })
const submitting = ref(false)
const error = ref<string | null>(null)
const contentLabelId = useId()

watch(() => props.open, (v) => {
  if (!v || !props.update) return
  error.value = null
  // 버전은 새로 정해야 하므로 비워 두고, 나머지는 원본에서 시작한다.
  form.version = ''
  form.title = props.update.title
  form.description = props.update.description ?? ''
  form.copyQaItems = false
  form.copyTestResults = false
  initial.value = JSON.stringify(form)
})

/** 열었을 때 값에서 바뀌었는지 — 에디터 내용을 실수로 날리지 않게 닫기 전에 확인한다 */
const initial = ref('')
const isDirty = computed(() => JSON.stringify(form) !== initial.value)

async function requestClose() {
  if (submitting.value) return
  if (isDirty.value && !(await confirmDialog({ message: t('qa.modal.closeConfirm') }))) return
  emit('close')
}

async function onSubmit() {
  if (!props.update || submitting.value) return
  error.value = null
  submitting.value = true
  try {
    const created = await updates.duplicate(props.update.id, {
      version: form.version.trim(),
      title: form.title.trim(),
      description: form.description,
      copyQaItems: form.copyQaItems,
      copyTestResults: form.copyTestResults,
    })
    emit('duplicated', created)
    emit('close')
  } catch (e: any) {
    error.value = e?.data?.message ?? t('project.duplicateModal.failed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AppDialog :open="open" :title="$t('project.duplicateModal.title')" max-width="max-w-3xl" @close="requestClose">
    <form id="duplicate-update-form" class="space-y-4" @submit.prevent="onSubmit">
      <p v-if="update" class="rounded-md bg-slate-50 px-3 py-2 text-xs text-slate-500 dark:bg-slate-800/50 dark:text-slate-400">
        {{ $t('project.duplicateModal.source', { version: update.version, title: update.title }) }}
      </p>
      <div class="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.duplicateModal.newVersion') }}</span>
          <input
            v-model="form.version"
            type="text"
            required
            maxlength="50"
            placeholder="v1.2.0"
            class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
          />
        </label>
        <label class="block sm:col-span-2">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.updateModal.title') }}</span>
          <input
            v-model="form.title"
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
          v-model="form.description"
          class="mt-1"
          :max-length="UPDATE_CONTENT_MAX"
          :placeholder="$t('project.updateModal.contentPlaceholder')"
          :labelledby="contentLabelId"
        />
      </div>

      <fieldset class="space-y-2.5 rounded-lg border border-slate-200 p-3 dark:border-slate-800">
        <legend class="px-1 text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.duplicateModal.scope') }}</legend>
        <p class="text-xs text-slate-500 dark:text-slate-400">{{ $t('project.duplicateModal.runsAlways', runCount) }}</p>
        <label class="flex cursor-pointer items-start gap-2">
          <input v-model="form.copyTestResults" type="checkbox" class="mt-0.5 h-3.5 w-3.5 accent-emerald-600" />
          <span>
            <span class="block text-sm text-slate-700 dark:text-slate-200">{{ $t('project.duplicateModal.copyTestResults') }}</span>
            <span class="block text-xs text-slate-400 dark:text-slate-500">{{ $t('project.duplicateModal.copyTestResultsHint') }}</span>
          </span>
        </label>
        <label class="flex cursor-pointer items-start gap-2">
          <input v-model="form.copyQaItems" type="checkbox" class="mt-0.5 h-3.5 w-3.5 accent-emerald-600" />
          <span>
            <span class="block text-sm text-slate-700 dark:text-slate-200">{{ $t('project.duplicateModal.copyQaItems', qaCount) }}</span>
            <span class="block text-xs text-slate-400 dark:text-slate-500">{{ $t('project.duplicateModal.copyQaItemsHint') }}</span>
          </span>
        </label>
      </fieldset>

      <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">{{ error }}</p>
    </form>
    <template #footer>
      <button type="button" class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60" @click="requestClose">{{ $t('common.actions.cancel') }}</button>
      <button type="submit" form="duplicate-update-form" :disabled="submitting || form.description.length > UPDATE_CONTENT_MAX" class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60">
        {{ submitting ? $t('project.duplicateModal.submitting') : $t('project.duplicateModal.submit') }}
      </button>
    </template>
  </AppDialog>
</template>
