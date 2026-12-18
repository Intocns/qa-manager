<script setup lang="ts">
import FormPage from '~/components/base/FormPage.vue'
import UpdateFormFields from '~/components/feature/UpdateFormFields.vue'
import { UPDATE_CONTENT_MAX, type ProjectUpdate } from '~/types/api'

/** 업데이트 복제 — /update/1/duplicate */
definePageMeta({ wide: true, key: (route) => route.fullPath })

const router = useRouter()
const { t } = useI18n()
const updateId = Number(useRoute().params.id)
const updatesApi = useUpdates()
const qaApi = useQa()
const testingApi = useTesting()
const sidebar = useSidebarStore()

/** 복제할 원본 */
const source = ref<ProjectUpdate | null>(null)
/** 원본의 QA·테스트 런 수 — 옵션 옆에 무엇이 복제되는지 보여 준다 */
const qaCount = ref(0)
/** 그중 확인완료 상태 — 제외 옵션 옆에 보여 준다 */
const confirmedQaCount = ref(0)
const runCount = ref(0)
useHead({ title: computed(() => (source.value ? `${t('project.duplicateModal.title')} · ${source.value.version} ${source.value.title}` : '')) })

const loading = ref(true)
const loadError = ref<string | null>(null)
const submitting = ref(false)
const error = ref<string | null>(null)

const form = reactive({ version: '', title: '', description: '', copyQaItems: false, excludeConfirmedQa: false, copyTestResults: false })
// QA 를 복제하지 않으면 제외 옵션도 꺼 둔다
watch(() => form.copyQaItems, (on) => { if (!on) form.excludeConfirmedQa = false })
const initial = ref(JSON.stringify(form))

const { release, goBack, left } = useLeaveGuard({
  dirty: () => JSON.stringify(form) !== initial.value,
  message: () => t('common.form.leaveConfirm'),
  fallback: () => (source.value ? `/project/${source.value.projectId}?update=${source.value.id}` : '/'),
})

onMounted(async () => {
  try {
    const [u, qas, runs] = await Promise.all([
      updatesApi.get(updateId),
      qaApi.list({ updateId }),
      testingApi.listRunsByUpdate(updateId),
    ])
    // 버전은 새로 정해야 하므로 비워 두고, 나머지는 원본에서 시작한다
    form.title = u.title
    form.description = u.description ?? ''
    initial.value = JSON.stringify(form)
    qaCount.value = qas.length
    confirmedQaCount.value = qas.filter((q) => q.status === 'confirmed').length
    runCount.value = runs.length
    source.value = u
    if (!left.value) sidebar.activeProjectId = u.projectId
  } catch (e: any) {
    loadError.value = e?.data?.message ?? t('project.updateModal.loadFailed')
  } finally {
    loading.value = false
  }
})
onBeforeUnmount(() => { sidebar.activeProjectId = null })

async function onSubmit() {
  if (submitting.value) return
  submitting.value = true
  error.value = null
  try {
    const created = await updatesApi.duplicate(updateId, { ...form, version: form.version.trim(), title: form.title.trim() })
    void sidebar.reload()
    if (left.value) return // 복제하는 사이 다른 화면으로 옮겼으면 끌고 오지 않는다
    release()
    await router.replace({ path: `/project/${created.projectId}`, query: { update: String(created.id) } })
  } catch (e: any) {
    error.value = e?.data?.message ?? t('project.duplicateModal.failed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <FormPage
    :title="$t('project.duplicateModal.title')"
    :subtitle="source ? $t('project.duplicateModal.source', { version: source.version, title: source.title }) : undefined"
    :loading="loading"
    :load-error="loadError"
    :error="error"
    :submitting="submitting"
    :disabled="form.description.length > UPDATE_CONTENT_MAX"
    :submit-label="$t('project.duplicateModal.submit')"
    :submitting-label="$t('project.duplicateModal.submitting')"
    @back="goBack()"
    @submit="onSubmit"
  >
    <fieldset class="rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
      <legend class="sr-only">{{ $t('project.duplicateModal.scope') }}</legend>
      <p class="text-xs font-medium text-slate-600 dark:text-slate-300" aria-hidden="true">{{ $t('project.duplicateModal.scope') }}</p>
      <p class="mt-1 text-xs text-slate-500 dark:text-slate-400">{{ $t('project.duplicateModal.runsAlways', runCount) }}</p>
      <div class="mt-3 grid gap-3 md:grid-cols-2">
        <label class="flex cursor-pointer items-start gap-2 rounded-lg border border-slate-200 p-3 dark:border-slate-800">
          <input v-model="form.copyTestResults" type="checkbox" class="mt-0.5 h-3.5 w-3.5 accent-emerald-600" />
          <span>
            <span class="block text-sm text-slate-700 dark:text-slate-200">{{ $t('project.duplicateModal.copyTestResults') }}</span>
            <span class="mt-0.5 block text-xs text-slate-400 dark:text-slate-500">{{ $t('project.duplicateModal.copyTestResultsHint') }}</span>
          </span>
        </label>
        <div class="rounded-lg border border-slate-200 p-3 dark:border-slate-800">
          <label class="flex cursor-pointer items-start gap-2">
            <input v-model="form.copyQaItems" type="checkbox" class="mt-0.5 h-3.5 w-3.5 accent-emerald-600" />
            <span>
              <span class="block text-sm text-slate-700 dark:text-slate-200">{{ $t('project.duplicateModal.copyQaItems', qaCount) }}</span>
              <span class="mt-0.5 block text-xs text-slate-400 dark:text-slate-500">{{ $t('project.duplicateModal.copyQaItemsHint') }}</span>
            </span>
          </label>
          <!-- QA 복제의 하위 옵션 -->
          <label :class="['ml-5.75 mt-3 flex items-start gap-2 border-t border-slate-100 pt-3 dark:border-slate-800', form.copyQaItems ? 'cursor-pointer' : 'cursor-not-allowed opacity-50']">
            <input v-model="form.excludeConfirmedQa" type="checkbox" :disabled="!form.copyQaItems" class="mt-0.5 h-3.5 w-3.5 accent-emerald-600" />
            <span>
              <span class="block text-sm text-slate-700 dark:text-slate-200">{{ $t('project.duplicateModal.excludeConfirmedQa', confirmedQaCount) }}</span>
              <span class="mt-0.5 block text-xs text-slate-400 dark:text-slate-500">{{ $t('project.duplicateModal.excludeConfirmedQaHint') }}</span>
            </span>
          </label>
        </div>
      </div>
    </fieldset>
    <UpdateFormFields
      v-model:version="form.version"
      v-model:title="form.title"
      v-model:description="form.description"
      :version-label="$t('project.duplicateModal.newVersion')"
      hide-status
    />
  </FormPage>
</template>
