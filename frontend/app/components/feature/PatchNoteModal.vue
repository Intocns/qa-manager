<script setup lang="ts">
import AppDialog from '~/components/base/AppDialog.vue'

const RichTextEditor = defineAsyncComponent(() => import('~/components/base/RichTextEditor.vue'))
const CONTENT_MAX = 20000
import type { PatchNote } from '~/types/api'

/** 패치노트 작성·수정 (관리자). 새로 쓸 때 빌드 번호는 지금 빌드로 채워 둔다. */
const props = defineProps<{ open: boolean; note?: PatchNote | null; currentBuild?: number | null }>()
const emit = defineEmits<{ close: []; saved: [note: PatchNote] }>()

const patchNotes = usePatchNotes()
const { t } = useI18n()

const form = reactive({ title: '', content: '', buildNumber: '' as string | number })
const submitting = ref(false)
const error = ref<string | null>(null)

watch(() => props.open, (v) => {
  if (!v) return
  error.value = null
  form.title = props.note?.title ?? ''
  form.content = props.note?.content ?? ''
  form.buildNumber = props.note ? (props.note.buildNumber ?? '') : (props.currentBuild ?? '')
})

async function onSubmit() {
  error.value = null
  submitting.value = true
  const body = {
    title: form.title,
    content: form.content || undefined,
    buildNumber: form.buildNumber === '' ? null : Number(form.buildNumber),
  }
  try {
    const saved = props.note ? await patchNotes.update(props.note.id, body) : await patchNotes.create(body)
    emit('saved', saved)
    emit('close')
  } catch (e: any) {
    error.value = e?.data?.message ?? t('shell.patchNotes.saveFailed')
  } finally {
    submitting.value = false
  }
}

const inputClass = 'mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500'
</script>

<template>
  <AppDialog :open="open" :title="note ? $t('shell.patchNotes.editTitle') : $t('shell.patchNotes.createTitle')" @close="emit('close')">
    <form id="patch-note-form" class="space-y-4" @submit.prevent="onSubmit">
      <div class="grid grid-cols-1 gap-3 sm:grid-cols-4">
        <label class="block sm:col-span-3">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('shell.patchNotes.fieldTitle') }}</span>
          <input v-model="form.title" type="text" required maxlength="200" :class="inputClass" />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('shell.patchNotes.fieldBuild') }}</span>
          <input v-model="form.buildNumber" type="number" min="1" :class="inputClass" />
        </label>
      </div>
      <p class="-mt-2 text-xs text-slate-400 dark:text-slate-500">{{ $t('shell.patchNotes.fieldBuildHint') }}</p>
      <div>
        <span id="patch-note-content-label" class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('shell.patchNotes.fieldContent') }}</span>
        <RichTextEditor
          v-model="form.content"
          class="mt-1"
          :max-length="CONTENT_MAX"
          :placeholder="$t('shell.patchNotes.contentPlaceholder')"
          labelledby="patch-note-content-label"
        />
      </div>
      <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">{{ error }}</p>
    </form>
    <template #footer>
      <button type="button" class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60" @click="emit('close')">{{ $t('common.actions.cancel') }}</button>
      <button type="submit" form="patch-note-form" :disabled="submitting || form.content.length > CONTENT_MAX" class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60">
        {{ submitting ? $t('common.state.saving') : $t('common.actions.save') }}
      </button>
    </template>
  </AppDialog>
</template>
