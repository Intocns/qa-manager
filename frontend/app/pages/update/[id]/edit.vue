<script setup lang="ts">
import FormPage from '~/components/base/FormPage.vue'
import UpdateFormFields from '~/components/feature/UpdateFormFields.vue'
import { UPDATE_CONTENT_MAX, type ProjectUpdate, type UpdateCreateRequest } from '~/types/api'

/** 업데이트 수정 — /update/1/edit */
definePageMeta({ wide: true, key: (route) => route.fullPath })

const { t } = useI18n()
const updateId = Number(useRoute().params.id)
const updatesApi = useUpdates()
const sidebar = useSidebarStore()

const update = ref<ProjectUpdate | null>(null)
const name = computed(() => (update.value ? `${update.value.version} ${update.value.title}` : ''))
useHead({ title: computed(() => (name.value ? `${t('project.updateModal.editTitle')} · ${name.value}` : '')) })

const loading = ref(true)
const loadError = ref<string | null>(null)
const submitting = ref(false)
const error = ref<string | null>(null)

const form = reactive<{ version: string; title: string; description: string; status: UpdateCreateRequest['status'] }>({
  version: '', title: '', description: '', status: 'IN_PROGRESS',
})
const initial = ref(JSON.stringify(form))

const projectPath = () => (update.value ? `/project/${update.value.projectId}?update=${update.value.id}` : '/')
const { release, goBack, left } = useLeaveGuard({
  dirty: () => JSON.stringify(form) !== initial.value,
  message: () => t('common.form.leaveEditConfirm'),
  fallback: projectPath,
})

onMounted(async () => {
  try {
    const u = await updatesApi.get(updateId)
    form.version = u.version
    form.title = u.title
    form.description = u.description ?? ''
    form.status = u.status.toUpperCase() as UpdateCreateRequest['status']
    initial.value = JSON.stringify(form)
    update.value = u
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
    // 빈 내용도 보낸다 — 내용을 모두 지운 수정이 반영되게
    await updatesApi.update(updateId, { ...form })
    if (left.value) return // 저장하는 사이 다른 화면으로 옮겼으면 끌고 오지 않는다
    release()
    goBack()
  } catch (e: any) {
    error.value = e?.data?.message ?? t('project.updateModal.updateFailed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <FormPage
    :title="$t('project.updateModal.editTitle')"
    :subtitle="name"
    :loading="loading"
    :load-error="loadError"
    :error="error"
    :submitting="submitting"
    :disabled="form.description.length > UPDATE_CONTENT_MAX"
    :submit-label="$t('common.actions.save')"
    :submitting-label="$t('common.state.saving')"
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
