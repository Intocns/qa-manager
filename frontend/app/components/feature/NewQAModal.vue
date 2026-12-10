<script setup lang="ts">
import { FileText } from '@lucide/vue'
import AppDialog from '~/components/base/AppDialog.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import QaTagTextarea from '~/components/base/QaTagTextarea.vue'
import { attachmentFileName, isPdfUrl } from '~/utils/attachments'
import type { Member, Project, ProjectUpdate, QaCreateRequest, QaItem } from '~/types/api'

const props = defineProps<{
  open: boolean
  projects: Project[]
  updates: ProjectUpdate[]
  members: Member[]
  defaultUpdateId?: number
  defaultProjectId?: number
  /** 테스트 런 FAIL → QA 생성 시 프리필. open 시점에 폼 초기값으로 사용된다. */
  defaultTitle?: string
  defaultDescription?: string
}>()
const emit = defineEmits<{ close: []; created: [item: QaItem] }>()

const qa = useQa()
const upload = useUpload()

const auth = useAuthStore()
const { t } = useI18n()
const { qaStatus, priority } = useSelectOptions()
const statusOptions = computed(() => upperOptions(qaStatus.value))
const priorityOptions = computed(() => upperOptions(priority.value))
const { confirmDialog } = useAppDialog()

const form = reactive<{
  projectId: number | null
  updateId: number | null
  title: string
  description: string
  category: string
  status: QaCreateRequest['status']
  priority: QaCreateRequest['priority']
  testerId: number | null
  assignee1Id: number | null
  assignee2Id: number | null
  images: string[]
  createGithubIssue: boolean
  /** 이슈를 생성할 repo fullName (프로젝트에 여러 repo 연결 시 선택). */
  githubRepo: string
}>({
  projectId: null,
  updateId: null,
  title: '',
  description: '',
  category: '',
  status: 'NEEDS_FIX',
  priority: 'MEDIUM',
  testerId: null,
  assignee1Id: null,
  assignee2Id: null,
  images: [],
  createGithubIssue: true,
  githubRepo: '',
})

const submitting = ref(false)
const uploading = ref(false)
const error = ref<string | null>(null)

const filteredUpdates = computed(() => {
  if (form.projectId == null) return [] as ProjectUpdate[]
  return props.updates.filter((u) => u.projectId === form.projectId)
})

/** 선택된 프로젝트에 연결된 GitHub repo 목록 (없으면 빈 배열 → 체크박스 숨김). */
const githubRepos = computed(() => {
  const p = props.projects.find((x) => x.id === form.projectId)
  return (p?.githubRepos ?? []).map((r) => ({ ...r, fullName: `${r.repoOwner}/${r.repoName}` }))
})
/** 실제 이슈가 생성될 repo. 선택값이 목록에 없으면 첫 번째 연결 repo 로 폴백. */
const selectedGithubRepo = computed(() =>
  githubRepos.value.find((r) => r.fullName === form.githubRepo) ?? githubRepos.value[0] ?? null,
)

watch(() => props.open, (v) => {
  if (!v) return
  form.projectId = null
  form.updateId = null
  form.title = props.defaultTitle ?? ''
  form.description = props.defaultDescription ?? ''
  form.category = ''
  form.status = 'NEEDS_FIX'
  form.priority = 'MEDIUM'
  // tester 기본값: 현재 로그인 사용자
  form.testerId = auth.user?.id ?? null
  form.assignee1Id = null
  form.assignee2Id = null
  form.images = []
  form.createGithubIssue = true
  form.githubRepo = ''
  error.value = null

  // 우선순위: defaultUpdateId > defaultProjectId
  if (props.defaultUpdateId != null) {
    const u = props.updates.find((x) => x.id === props.defaultUpdateId)
    if (u) {
      form.projectId = u.projectId
      form.updateId = u.id
      return
    }
  }
  if (props.defaultProjectId != null) {
    form.projectId = props.defaultProjectId
    // projectId watch 에서 filteredUpdates[0] 자동 선택됨 (최신 업데이트)
  }
})

watch(() => form.projectId, (pid) => {
  // 프로젝트 바뀌면 updateId 도 첫 번째로 자동 선택
  if (pid == null) {
    form.updateId = null
  } else if (!filteredUpdates.value.find((u) => u.id === form.updateId)) {
    form.updateId = filteredUpdates.value[0]?.id ?? null
  }
  // 이슈 대상 repo 도 첫 번째 연결 repo 로 초기화
  form.githubRepo = githubRepos.value[0]?.fullName ?? ''
})

function ensureNamed(f: File): File {
  if (f.name && f.name.length > 0) return f
  const ext = (f.type.split('/')[1] ?? 'png').replace(/[^a-z0-9]/gi, '')
  return new File([f], `clipboard-${Date.now()}.${ext}`, { type: f.type })
}

async function uploadFiles(files: Iterable<File>) {
  uploading.value = true
  error.value = null
  try {
    for (const file of files) {
      const url = await upload.uploadFile(ensureNamed(file), 'qa_image')
      form.images.push(url)
    }
  } catch (e: any) {
    console.error('NewQAModal upload failed', e)
    error.value = e?.data?.message ?? e?.message ?? t('qa.upload.failed')
  } finally {
    uploading.value = false
  }
}

async function onPickFile(e: Event) {
  const input = e.target as HTMLInputElement
  if (!input.files || input.files.length === 0) return
  await uploadFiles(Array.from(input.files))
  input.value = ''
}

/** 클립보드 이미지 paste → 자동 업로드 */
async function onPaste(e: ClipboardEvent) {
  console.debug('[paste] NewQAModal', e.clipboardData?.types, e.clipboardData?.files?.length, e.clipboardData?.items?.length)
  const cd = e.clipboardData
  if (!cd) return
  const files: File[] = []
  if (cd.files && cd.files.length > 0) {
    for (const f of Array.from(cd.files)) {
      if (f.type.startsWith('image/')) files.push(f)
    }
  }
  if (files.length === 0 && cd.items) {
    for (const item of Array.from(cd.items)) {
      if (item.kind === 'file' && item.type.startsWith('image/')) {
        const f = item.getAsFile()
        if (f) files.push(f)
      }
    }
  }
  if (files.length === 0) return
  e.preventDefault()
  await uploadFiles(files)
}

function removeImage(idx: number) {
  form.images.splice(idx, 1)
}

/** 사용자가 직접 입력한 내용이 있는지 (백드롭 오클릭으로 내용 날아가는 것 방지용) */
const isDirty = computed(() =>
  form.title.trim() !== ''
  || form.description.trim() !== ''
  || form.category.trim() !== ''
  || form.images.length > 0
  || form.assignee1Id != null
  || form.assignee2Id != null,
)

async function requestClose() {
  // window.confirm 은 데스크톱(웹뷰)에서 동작하지 않는다 — 반드시 앱 내 다이얼로그 사용
  if (isDirty.value && !(await confirmDialog({ message: t('qa.modal.closeConfirm') }))) return
  emit('close')
}

async function onSubmit() {
  error.value = null
  if (form.updateId == null) {
    error.value = t('qa.modal.selectUpdateError')
    return
  }
  submitting.value = true
  try {
    const created = await qa.create({
      updateId: form.updateId,
      title: form.title,
      description: form.description || undefined,
      category: form.category || undefined,
      status: form.status,
      priority: form.priority,
      testerId: form.testerId ?? undefined,
      assignee1Id: form.assignee1Id ?? undefined,
      assignee2Id: form.assignee2Id ?? undefined,
      images: form.images,
      // repo 미연결 프로젝트면 필드 자체를 보내지 않는다.
      createGithubIssue: selectedGithubRepo.value && form.createGithubIssue ? true : undefined,
      githubRepoOwner: selectedGithubRepo.value && form.createGithubIssue ? selectedGithubRepo.value.repoOwner : undefined,
      githubRepoName: selectedGithubRepo.value && form.createGithubIssue ? selectedGithubRepo.value.repoName : undefined,
    })
    emit('created', created)
    emit('close')
  } catch (e: any) {
    error.value = e?.data?.message ?? t('qa.modal.createFailed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AppDialog :open="open" :title="$t('qa.modal.title')" max-width="max-w-2xl" @close="requestClose">
    <form id="new-qa-form" class="space-y-4" @submit.prevent="onSubmit">
      <div class="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.project') }}</span>
          <AppSelect
            v-model="form.projectId"
            class="mt-1"
            size="md"
            :options="projects"
            :key-fn="(p: Project) => p.id"
            :label-fn="(p: Project) => p.name"
            :placeholder="$t('qa.modal.selectProject')"
          />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.update') }}</span>
          <AppSelect
            v-model="form.updateId"
            class="mt-1"
            size="md"
            :disabled="filteredUpdates.length === 0"
            :options="filteredUpdates"
            :key-fn="(u: ProjectUpdate) => u.id"
            :label-fn="(u: ProjectUpdate) => `${u.version} – ${u.title}`"
            :placeholder="$t('qa.modal.selectUpdate')"
          />
        </label>
      </div>

      <div v-if="githubRepos.length > 0" class="flex flex-wrap items-center gap-2 rounded-md bg-slate-50 px-3 py-2 dark:bg-slate-800/50">
        <label class="flex cursor-pointer items-center gap-2">
          <input
            v-model="form.createGithubIssue"
            type="checkbox"
            class="h-4 w-4 rounded border-slate-300 text-emerald-600 accent-emerald-600 focus:ring-emerald-500 dark:border-slate-600 dark:bg-slate-900"
          />
          <span class="text-xs text-slate-600 dark:text-slate-300">{{ $t('qa.modal.createGithubIssue') }}</span>
        </label>
        <span v-if="githubRepos.length === 1" class="text-xs text-slate-400 dark:text-slate-500">({{ githubRepos[0]?.fullName }})</span>
        <AppSelect
          v-else
          v-model="form.githubRepo"
          class="min-w-0 flex-1"
          size="xs"
          :disabled="!form.createGithubIssue"
          :options="githubRepos"
          :key-fn="(r: { fullName: string }) => r.fullName"
          :label-fn="(r: { fullName: string }) => r.fullName"
        />
      </div>

      <label class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.title') }}</span>
        <input
          v-model="form.title"
          type="text"
          required
          maxlength="200"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
        />
      </label>

      <label class="block">
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.description') }}</span>
        <QaTagTextarea
          v-model="form.description"
          rows="3"
          maxlength="4000"
          :placeholder="$t('qa.modal.descriptionPlaceholder')"
          class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
          @paste="onPaste"
        />
      </label>

      <div class="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <label class="block sm:col-span-2">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.category') }}</span>
          <input
            v-model="form.category"
            type="text"
            maxlength="50"
            class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
          />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.status') }}</span>
          <AppSelect v-model="form.status" class="mt-1" size="md" :options="statusOptions" />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.priority') }}</span>
          <AppSelect v-model="form.priority" class="mt-1" size="md" :options="priorityOptions" />
        </label>
      </div>

      <div class="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <div>
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.testerAuthor') }}</span>
          <AppSelect
            v-model="form.testerId"
            class="mt-1"
            size="md"
            searchable
            clearable
            :options="members"
            :key-fn="(m: Member) => m.id"
            :label-fn="(m: Member) => m.name"
            :search-fn="(m: Member) => m.role ?? ''"
            :search-placeholder="$t('qa.common.memberSearchPlaceholder')"
            :placeholder="$t('qa.common.unassigned')"
          />
        </div>
        <div>
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('common.roles.assignee1') }}</span>
          <AppSelect
            v-model="form.assignee1Id"
            class="mt-1"
            size="md"
            searchable
            clearable
            :options="members"
            :key-fn="(m: Member) => m.id"
            :label-fn="(m: Member) => m.name"
            :search-fn="(m: Member) => m.role ?? ''"
            :search-placeholder="$t('qa.common.memberSearchPlaceholder')"
            :placeholder="$t('qa.common.unassigned')"
          />
        </div>
        <div>
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('common.roles.assignee2') }}</span>
          <AppSelect
            v-model="form.assignee2Id"
            class="mt-1"
            size="md"
            searchable
            clearable
            :options="members"
            :key-fn="(m: Member) => m.id"
            :label-fn="(m: Member) => m.name"
            :search-fn="(m: Member) => m.role ?? ''"
            :search-placeholder="$t('qa.common.memberSearchPlaceholder')"
            :placeholder="$t('qa.common.unassigned')"
          />
        </div>
      </div>

      <div>
        <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.attachments') }}</span>
        <div class="mt-2 flex flex-wrap gap-2">
          <div
            v-for="(img, i) in form.images"
            :key="img"
            class="relative h-16 w-16 overflow-hidden rounded border border-slate-200 dark:border-slate-800"
          >
            <div
              v-if="isPdfUrl(img)"
              :title="attachmentFileName(img)"
              class="flex h-full w-full flex-col items-center justify-center gap-0.5 bg-slate-50 px-1 dark:bg-slate-800/50"
            >
              <FileText class="h-5 w-5 shrink-0 text-rose-500 dark:text-rose-400" />
              <span class="w-full truncate text-center text-4xs leading-tight text-slate-500 dark:text-slate-400">{{ attachmentFileName(img) }}</span>
            </div>
            <img v-else :src="img" :alt="`image-${i}`" class="h-full w-full object-cover" />
            <button
              type="button"
              class="absolute right-0 top-0 m-0.5 rounded bg-black/60 px-1 text-3xs text-white"
              @click="removeImage(i)"
            >×</button>
          </div>
          <label class="flex h-16 w-16 cursor-pointer items-center justify-center rounded border border-dashed border-slate-300 text-xs text-slate-400 hover:border-emerald-300 hover:text-emerald-500 dark:border-slate-700 dark:text-slate-500 dark:hover:text-emerald-400">
            <input type="file" accept="image/*,application/pdf" multiple class="hidden" @change="onPickFile" />
            {{ uploading ? $t('qa.upload.uploading') : $t('qa.upload.add') }}
          </label>
        </div>
      </div>

      <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>
    </form>

    <template #footer>
      <button type="button" class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60" @click="requestClose">{{ $t('common.actions.cancel') }}</button>
      <button
        type="submit"
        form="new-qa-form"
        :disabled="submitting || uploading"
        class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
      >
        {{ submitting ? $t('qa.modal.creating') : $t('qa.modal.create') }}
      </button>
    </template>
  </AppDialog>
</template>
