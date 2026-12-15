<script setup lang="ts">
import FormPage from '~/components/base/FormPage.vue'
import UpdateFormFields from '~/components/feature/UpdateFormFields.vue'
import { UPDATE_CONTENT_MAX, type Project, type UpdateCreateRequest } from '~/types/api'
import { queryId } from '~/utils/queryState'

/** 새 업데이트 — /update/new?project=1 */
definePageMeta({ wide: true, key: (route) => route.fullPath })

const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const projectId = queryId(route.query, 'project')
const projectsApi = useProjects()
const updatesApi = useUpdates()

const project = ref<Project | null>(null)
useHead({ title: computed(() => (project.value ? `${t('project.updateModal.createTitle')} · ${project.value.name}` : '')) })

const loading = ref(true)
const loadError = ref<string | null>(null)
const submitting = ref(false)
const error = ref<string | null>(null)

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
    <UpdateFormFields
      v-model:version="form.version"
      v-model:title="form.title"
      v-model:description="form.description"
      v-model:status="form.status"
    />
  </FormPage>
</template>
