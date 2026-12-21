<script setup lang="ts">
import { FileText } from '@lucide/vue'
import AppSelect from '~/components/base/AppSelect.vue'
import FormPage from '~/components/base/FormPage.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import { attachmentFileName, isPdfUrl } from '~/utils/attachments'
import { escapeMarkdown } from '~/utils/markdownText'
import { queryId } from '~/utils/queryState'
import { PLATFORM_LABELS, slotResult } from '~/utils/testRunMetrics'
import { QA_DESCRIPTION_MAX, type Member, type Project, type ProjectUpdate, type QaCreateRequest, type TestRunCase } from '~/types/api'

// 편집기 라이브러리는 이 화면을 열 때만 내려받는다
const RichTextEditor = defineAsyncComponent(() => import('~/components/base/RichTextEditor.vue'))

/**
 * 새 QA — /qa/new
 * - project, update: 기본 선택. 업데이트를 주면 프로젝트는 그 업데이트의 것으로 정해진다
 * - run, case: 테스트 런의 실패 케이스에서 만드는 경우. 제목·설명을 채우고, 만든 뒤 그 케이스에 연결한다
 */
definePageMeta({ wide: true, key: (route) => route.fullPath })

const route = useRoute()
const queryProjectId = queryId(route.query, 'project')
const queryUpdateId = queryId(route.query, 'update')
const runId = queryId(route.query, 'run')
const runCaseId = queryId(route.query, 'case')

const qa = useQa()
const projectsApi = useProjects()
const updatesApi = useUpdates()
const membersApi = useMembers()
const testingApi = useTesting()
const auth = useAuthStore()
const { t } = useI18n()
const { alertDialog } = useAppDialog()
const { qaStatus, priority } = useSelectOptions()
const statusOptions = computed(() => upperOptions(qaStatus.value))
const priorityOptions = computed(() => upperOptions(priority.value))

const projects = ref<Project[]>([])
const updates = ref<ProjectUpdate[]>([])
const members = ref<Member[]>([])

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
  testerId: auth.user?.id ?? null,
  assignee1Id: null,
  assignee2Id: null,
  images: [],
  createGithubIssue: true,
  githubRepo: '',
})

const loading = ref(true)
const loadError = ref<string | null>(null)
const submitting = ref(false)
const error = ref<string | null>(null)
const descriptionLabelId = useId()
const { uploading, onPickFile, onPaste } = useAttachmentUpload((url) => form.images.push(url), (message) => { error.value = message })

const project = computed(() => projects.value.find((p) => p.id === form.projectId) ?? null)
useHead({ title: computed(() => (loading.value || loadError.value ? '' : [t('qa.modal.title'), project.value?.name].filter(Boolean).join(' · '))) })

const filteredUpdates = computed(() => updates.value.filter((u) => u.projectId === form.projectId))

/** 선택된 프로젝트에 연결된 GitHub repo 목록 (없으면 빈 배열 → 체크박스 숨김). */
const githubRepos = computed(() => (project.value?.githubRepos ?? []).map((r) => ({ ...r, fullName: `${r.repoOwner}/${r.repoName}` })))
/** 실제 이슈가 생성될 repo. 선택값이 목록에 없으면 첫 번째 연결 repo 로 폴백. */
const selectedGithubRepo = computed(() =>
  githubRepos.value.find((r) => r.fullName === form.githubRepo) ?? githubRepos.value[0] ?? null,
)

/** 프로젝트를 정하면 그 프로젝트의 첫 업데이트와 첫 repo 를 고른다 */
function selectProject(id: number | null, updateId?: number) {
  form.projectId = id
  form.updateId = updateId ?? filteredUpdates.value[0]?.id ?? null
  form.githubRepo = githubRepos.value[0]?.fullName ?? ''
}

/* ─── 나가기: 손댄 내용이 있으면 확인 ─── */
/** 화면을 열었을 때의 값 (런에서 채워 준 제목·설명 포함) */
const initial = ref('')
const { release, goBack, left } = useLeaveGuard({
  dirty: () => uploading.value || (initial.value !== '' && JSON.stringify(form) !== initial.value),
  message: () => t('common.form.leaveConfirm'),
  fallback: () => (runId != null ? `/run/${runId}${runCaseId != null ? `?case=${runCaseId}` : ''}` : queryProjectId != null ? `/project/${queryProjectId}` : '/'),
})

/* ─── 테스트 런의 실패 케이스 → 제목·설명 ─── */
const runCase = ref<TestRunCase | null>(null)
function prefillFrom(c: TestRunCase, branchLabel?: string | null) {
  const platform = c.platform ? `·${PLATFORM_LABELS[c.platform] ?? c.platform}` : ''
  form.title = `[TC${platform}] ${c.title}`.slice(0, 200)
  const lines = c.steps.map((s, i) => `${i + 1}. ${escapeMarkdown(`${s.action} — ${s.expected}`).replace(/\n+/g, '\n   ')}`)
  if (branchLabel) lines.unshift(`${t('testrun.qa.branchLabel')}: ${escapeMarkdown(branchLabel)}`, '')
  // 정·부 중 Fail 을 적은 사람의 메모만. 둘 다 Fail 이 아니면 정의 메모
  const failNotes = (['MAIN', 'SUB'] as const).filter((s) => slotResult(c, s) === 'FAIL').map((s) => (s === 'SUB' ? c.sub.note : c.note))
  for (const note of failNotes.length > 0 ? failNotes : [c.note]) {
    if (note) lines.push('', `${t('testrun.qa.noteLabel')}: ${escapeMarkdown(note)}`)
  }
  form.description = lines.join('\n')
}

onMounted(async () => {
  try {
    const [p, u, m, run] = await Promise.all([
      projectsApi.list(),
      updatesApi.listAll(),
      membersApi.list(),
      runId != null ? testingApi.getRun(runId) : null,
    ])
    projects.value = p
    updates.value = u
    members.value = m
    const update = u.find((x) => x.id === (queryUpdateId ?? run?.run.updateId))
    selectProject(update?.projectId ?? p.find((x) => x.id === queryProjectId)?.id ?? null, update?.id)
    runCase.value = run?.cases.find((c) => c.id === runCaseId) ?? null
    if (runId != null && !runCase.value) loadError.value = t('qa.modal.noRunCase')
    if (runCase.value) prefillFrom(runCase.value, run?.suites?.find((s) => s.id === runCase.value!.runSuiteId)?.branchLabel)
    initial.value = JSON.stringify(form)
  } catch (e: any) {
    loadError.value = e?.data?.message ?? t('qa.modal.loadFailed')
  } finally {
    loading.value = false
  }
})

// 사이드바에서 고른 프로젝트를 펼쳐 보인다
const sidebar = useSidebarStore()
watch(() => form.projectId, (id) => { sidebar.activeProjectId = id })
onBeforeUnmount(() => { sidebar.activeProjectId = null })

async function onSubmit() {
  if (submitting.value || uploading.value) return
  error.value = null
  if (form.updateId == null) {
    error.value = t('qa.modal.selectUpdateError')
    return
  }
  submitting.value = true
  try {
    const repo = form.createGithubIssue ? selectedGithubRepo.value : null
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
      createGithubIssue: repo ? true : undefined,
      githubRepoOwner: repo?.repoOwner,
      githubRepoName: repo?.repoName,
      testCaseId: runCase.value?.caseId ?? undefined,
    })
    release()
    if (runCase.value) {
      try {
        await testingApi.updateRunCase(runCase.value.id, { qaItemId: created.id })
      } catch (e: any) {
        // QA 는 이미 만들어졌다 — 다시 만들지 않게 이 화면에 남기지 않고 알린 뒤 돌아간다
        await alertDialog({ message: t('qa.modal.linkFailed', { id: created.id, reason: e?.data?.message ?? t('common.state.error') }) })
      }
    }
    void sidebar.reload()
    if (left.value) return // 만드는 사이 다른 화면으로 옮겼으면 끌고 오지 않는다
    // 연 화면(목록·상세·런)으로 돌아간다. 주소로 바로 들어왔으면 런이나 만든 QA 로
    goBack(runCase.value ? undefined : `/qa/${created.id}`)
  } catch (e: any) {
    error.value = e?.data?.message ?? t('qa.modal.createFailed')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <FormPage
    :title="$t('qa.modal.title')"
    :subtitle="project?.name"
    :loading="loading"
    :load-error="loadError"
    :error="error"
    :submitting="submitting"
    :disabled="uploading || form.description.length > QA_DESCRIPTION_MAX"
    @back="goBack()"
    @submit="onSubmit"
  >
    <div class="grid items-start gap-4 lg:grid-cols-3">
      <!-- 내용 -->
      <div class="min-w-0 space-y-4 rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900 lg:col-span-2">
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

        <div>
          <span :id="descriptionLabelId" class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.description') }}</span>
          <RichTextEditor
            v-model="form.description"
            class="mt-1"
            grow
            qa-tags
            :max-length="QA_DESCRIPTION_MAX"
            :placeholder="$t('qa.modal.descriptionPlaceholder')"
            :labelledby="descriptionLabelId"
            @paste.capture="onPaste"
          />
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
                @click="form.images.splice(i, 1)"
              >×</button>
            </div>
            <label class="flex h-16 w-16 cursor-pointer items-center justify-center rounded border border-dashed border-slate-300 text-xs text-slate-400 hover:border-emerald-300 hover:text-emerald-500 dark:border-slate-700 dark:text-slate-500 dark:hover:text-emerald-400">
              <input type="file" accept="image/*,application/pdf" multiple class="hidden" @change="onPickFile" />
              {{ uploading ? $t('qa.upload.uploading') : $t('qa.upload.add') }}
            </label>
          </div>
        </div>
      </div>

      <!-- 속성 -->
      <div class="grid min-w-0 gap-4 rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-slate-900 sm:grid-cols-2 lg:grid-cols-1">
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.project') }}</span>
          <AppSelect
            :model-value="form.projectId"
            class="mt-1"
            size="md"
            :options="projects"
            :key-fn="(p: Project) => p.id"
            :label-fn="(p: Project) => p.name"
            :placeholder="$t('qa.modal.selectProject')"
            @update:model-value="(id: number | null) => selectProject(id)"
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
        <div v-if="githubRepos.length > 0" class="flex flex-wrap items-center gap-2 rounded-md bg-slate-50 px-3 py-2 dark:bg-slate-800/50 sm:col-span-2 lg:col-span-1">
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
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.status') }}</span>
          <AppSelect v-model="form.status" class="mt-1" size="md" :options="statusOptions" />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.priority') }}</span>
          <AppSelect v-model="form.priority" class="mt-1" size="md" :options="priorityOptions" />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('qa.fields.category') }}</span>
          <input
            v-model="form.category"
            type="text"
            maxlength="50"
            class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500"
          />
        </label>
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
    </div>
  </FormPage>
</template>
