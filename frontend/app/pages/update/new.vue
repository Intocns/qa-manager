<script setup lang="ts">
import AppSelect from '~/components/base/AppSelect.vue'
import FormPage from '~/components/base/FormPage.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import { UPDATE_CONTENT_MAX, type Project, type UpdateCreateRequest } from '~/types/api'
import { queryId } from '~/utils/queryState'

// 편집기 라이브러리는 이 화면을 열 때만 내려받는다
const RichTextEditor = defineAsyncComponent(() => import('~/components/base/RichTextEditor.vue'))

/** 새 업데이트 — /update/new?project=1 */
definePageMeta({ wide: true, key: (route) => route.fullPath })

const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const projectId = queryId(route.query, 'project')
const projectsApi = useProjects()
const updatesApi = useUpdates()
const { updateStatus } = useSelectOptions()
const statusOptions = computed(() => upperOptions(updateStatus.value))

const project = ref<Project | null>(null)
useHead({ title: computed(() => (project.value ? `${t('project.updateModal.createTitle')} · ${project.value.name}` : '')) })

const loading = ref(true)
const loadError = ref<string | null>(null)
const submitting = ref(false)
const error = ref<string | null>(null)
const contentLabelId = useId()

const form = reactive<{ version: string; title: string; description: string; status: UpdateCreateRequest['status'] }>({
  version: '', title: '', description: '', status: 'IN_PROGRESS',
})
const pristine = JSON.stringify(form)

const { release, goBack, left } = useLeaveGuard({
  dirty: () => JSON.stringify(form) !== pristine,
  message: () => t('common.form.leaveConfirm'),
  fallback: () => (projectId == null ? '/' : `/project/${projectId}`),
})

onMounted(async () => {
  try {
    if (projectId == null) loadError.value = t('common.form.noProject')
    else project.value = await projectsApi.get(projectId)
  } catch (e: any) {
    loadError.value = e?.data?.message ?? t('project.errors.loadFailed')
  } finally {
    loading.value = false
  }
})

// 사이드바에서 이 프로젝트를 펼쳐 보인다
const sidebar = useSidebarStore()
onMounted(() => { sidebar.activeProjectId = projectId })
onBeforeUnmount(() => { sidebar.activeProjectId = null })

async function onSubmit() {
  if (submitting.value || projectId == null) return
  submitting.value = true
  error.value = null
  try {
    const created = await updatesApi.create(projectId, { ...form, description: form.description || undefined })
    if (left.value) return // 만드는 사이 다른 화면으로 옮겼으면 끌고 오지 않는다
    release()
    await router.replace({ path: `/project/${projectId}`, query: { update: String(created.id) } })
  } catch (e: any) {
    error.value = e?.data?.message ?? t('project.updateModal.createFailed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <FormPage
    :title="$t('project.updateModal.createTitle')"
    :subtitle="project?.name"
    :loading="loading"
    :load-error="loadError"
    :error="error"
    :submitting="submitting"
    :disabled="form.description.length > UPDATE_CONTENT_MAX"
    @back="goBack()"
    @submit="onSubmit"
  >
    <div class="space-y-4 rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900">
      <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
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
          grow
          :max-length="UPDATE_CONTENT_MAX"
          :placeholder="$t('project.updateModal.contentPlaceholder')"
          :labelledby="contentLabelId"
        />
      </div>
    </div>
  </FormPage>
</template>
