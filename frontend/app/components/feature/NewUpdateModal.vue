<script setup lang="ts">
import AppDialog from '~/components/base/AppDialog.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import { UPDATE_CONTENT_MAX, type ProjectUpdate, type UpdateCreateRequest } from '~/types/api'

// 편집기 라이브러리는 모달을 열 때만 내려받는다
const RichTextEditor = defineAsyncComponent(() => import('~/components/base/RichTextEditor.vue'))

const props = defineProps<{
  open: boolean
  projectId: number
  mode?: 'create' | 'edit'
  update?: ProjectUpdate | null
}>()
const emit = defineEmits<{
  close: []
  created: [update: ProjectUpdate]
  updated: [update: ProjectUpdate]
}>()

const updates = useUpdates()
const { confirmDialog } = useAppDialog()
const { t } = useI18n()
const { updateStatus } = useSelectOptions()
const statusOptions = computed(() => upperOptions(updateStatus.value))

const mode = computed<'create' | 'edit'>(() => props.mode ?? 'create')

const form = reactive<{ version: string; title: string; description: string; status: UpdateCreateRequest['status'] }>({
  version: '',
  title: '',
  description: '',
  status: 'IN_PROGRESS',
})
const submitting = ref(false)
const error = ref<string | null>(null)
const contentLabelId = useId()

watch(() => props.open, (v) => {
  if (!v) return
  error.value = null
  if (mode.value === 'edit' && props.update) {
    form.version = props.update.version
    form.title = props.update.title
    form.description = props.update.description ?? ''
    form.status = (props.update.status.toUpperCase()) as UpdateCreateRequest['status']
  } else {
    form.version = ''
    form.title = ''
    form.description = ''
    form.status = 'IN_PROGRESS'
  }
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
  error.value = null
  submitting.value = true
  try {
    if (mode.value === 'edit' && props.update) {
      const updated = await updates.update(props.update.id, {
        version: form.version,
        title: form.title,
        // 빈 값도 보낸다 — 내용을 모두 지운 수정이 반영되게
        description: form.description,
        status: form.status,
      })
      emit('updated', updated)
    } else {
      const created = await updates.create(props.projectId, {
        version: form.version,
        title: form.title,
        description: form.description || undefined,
        status: form.status,
      })
      emit('created', created)
    }
    emit('close')
  } catch (e: any) {
    error.value = e?.data?.message ?? (mode.value === 'edit' ? t('project.updateModal.updateFailed') : t('project.updateModal.createFailed'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AppDialog :open="open" :title="mode === 'edit' ? $t('project.updateModal.editTitle') : $t('project.updateModal.createTitle')" max-width="max-w-3xl" @close="requestClose">
    <form id="new-update-form" class="space-y-4" @submit.prevent="onSubmit">
      <div class="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.updateModal.version') }}</span>
          <input
            v-model="form.version"
            type="text"
            required
            maxlength="50"
            placeholder="v1.2.0"
            class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
          />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.updateModal.status') }}</span>
          <AppSelect v-model="form.status" class="mt-1" size="md" :options="statusOptions" />
        </label>
      </div>
      <label class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('project.updateModal.title') }}</span>
        <input
          v-model="form.title"
          type="text"
          required
          maxlength="200"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
        />
      </label>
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
      <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">{{ error }}</p>
    </form>
    <template #footer>
      <button type="button" class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60" @click="requestClose">{{ $t('common.actions.cancel') }}</button>
      <button type="submit" form="new-update-form" :disabled="submitting || form.description.length > UPDATE_CONTENT_MAX" class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60">
        {{ submitting ? (mode === 'edit' ? $t('common.state.saving') : $t('project.form.creating')) : (mode === 'edit' ? $t('common.actions.save') : $t('project.form.create')) }}
      </button>
    </template>
  </AppDialog>
</template>
