<script setup lang="ts">
import AppDialog from '~/components/base/AppDialog.vue'
import type { TestRun, TestRunDetail } from '~/types/api'

/** 테스트 런 복제 — 이름과 현재 점검 상태를 유지할지 고른다 (프로젝트 개요 · 런 목록 · 런 상세 공용) */
const props = defineProps<{ run: TestRun | null }>()
const emit = defineEmits<{ close: []; duplicated: [copy: TestRunDetail] }>()

const testingApi = useTesting()
const { t } = useI18n()

const NAME_MAX = 150
const name = ref('')
const keepResults = ref(true)
const submitting = ref(false)
const error = ref<string | null>(null)

watch(() => props.run, (run) => {
  if (!run) return
  name.value = t('testrun.duplicate.defaultName', { name: run.name }).slice(0, NAME_MAX)
  keepResults.value = true
  error.value = null
}, { immediate: true })

function close() {
  if (!submitting.value) emit('close')
}
async function onSubmit() {
  if (!props.run || submitting.value) return
  submitting.value = true
  error.value = null
  try {
    const copy = await testingApi.duplicateRun(props.run.id, { name: name.value.trim(), keepResults: keepResults.value })
    emit('duplicated', copy)
    emit('close')
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.duplicate.failed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AppDialog :open="run != null" :title="$t('testrun.duplicate.title')" max-width="max-w-md" @close="close">
    <form id="duplicate-run-form" class="space-y-4" @submit.prevent="onSubmit">
      <p class="text-sm text-slate-600 dark:text-slate-300">{{ $t('testrun.duplicate.description') }}</p>
      <label class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.nameLabel') }}</span>
        <input
          v-model="name"
          type="text"
          required
          :maxlength="NAME_MAX"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100"
        />
      </label>
      <label class="flex cursor-pointer items-start gap-2 rounded-lg border border-slate-200 p-3 dark:border-slate-800">
        <input v-model="keepResults" type="checkbox" class="mt-0.5 h-3.5 w-3.5 accent-emerald-600" />
        <span>
          <span class="block text-sm text-slate-700 dark:text-slate-200">{{ $t('testrun.duplicate.keepResults') }}</span>
          <span class="mt-0.5 block text-xs text-slate-400 dark:text-slate-500">{{ $t(keepResults ? 'testrun.duplicate.keepResultsOn' : 'testrun.duplicate.keepResultsOff') }}</span>
        </span>
      </label>
      <p v-if="error" role="alert" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>
    </form>
    <template #footer>
      <button
        type="button"
        class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
        @click="close"
      >{{ $t('common.actions.cancel') }}</button>
      <button
        type="submit"
        form="duplicate-run-form"
        :disabled="submitting || name.trim() === ''"
        class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
      >{{ submitting ? $t('testrun.duplicate.submitting') : $t('testrun.duplicate.submit') }}</button>
    </template>
  </AppDialog>
</template>
