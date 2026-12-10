<script setup lang="ts">
import { AlertTriangle, ChevronDown, ChevronUp, ExternalLink, ImagePlus, LoaderCircle, Plus, Trash2, X } from '@lucide/vue'
import AppSelect from '~/components/base/AppSelect.vue'
import ImageLightbox from '~/components/base/ImageLightbox.vue'
import TestResultBadge from '~/components/feature/testing/TestResultBadge.vue'
import { useSelectOptions, type SelectOption } from '~/composables/useSelectOptions'
import { formatDate, formatDateTime } from '~/utils/format'
import { combineResults } from '~/utils/testRunMetrics'
import type { Member, TestCase, TestCasePriority, TestCaseRunHistory, TestStep, TestSuite } from '~/types/api'

/**
 * 테스트 케이스 상세 — 오른쪽 사이드 패널(노션 미리보기 방식). 목록은 그대로 쓸 수 있고,
 * 고친 내용은 오른쪽 위 [저장] 으로 반영한다. 「수행 이력」 탭은 이 케이스가 들어간 런별 결과.
 */
const props = defineProps<{
  mode: 'create' | 'edit'
  projectId: number
  suites: TestSuite[]
  testCase?: TestCase | null
  defaultSuiteId?: number | null
}>()
const emit = defineEmits<{ close: []; saved: [testCase: TestCase]; delete: [testCase: TestCase] }>()

const testing = useTesting()
const { t } = useI18n()
const { confirmDialog } = useAppDialog()
const { testPriority: priorityOptions } = useSelectOptions()
const suiteOptions = computed<SelectOption<number | null>[]>(() => [
  { value: null, label: t('testcase.suite.unsorted') },
  ...props.suites.map((s) => ({ value: s.id, label: s.name })),
])

/* ─── 폼 ─── */
const DETAIL_KEYS = ['code', 'categoryMid', 'categorySub', 'screenId', 'requirementId', 'testData'] as const
type DetailKey = typeof DETAIL_KEYS[number]

const form = reactive<{
  title: string
  suiteId: number | null
  priority: TestCasePriority
  precondition: string
  steps: TestStep[]
} & Record<DetailKey, string>>({
  title: '',
  suiteId: null,
  priority: 'P1',
  precondition: '',
  steps: [{ action: '', expected: '' }],
  code: '', categoryMid: '', categorySub: '', screenId: '', requirementId: '', testData: '',
})

/** 마지막으로 불러오거나 저장한 폼 — 달라지면 저장 버튼이 켜진다 */
const savedSnapshot = ref('')
const snapshot = () => JSON.stringify(form)
const dirty = computed(() => snapshot() !== savedSnapshot.value)

const error = ref<string | null>(null)
const tab = ref<'content' | 'history'>('content')

function fill() {
  error.value = null
  const c = props.mode === 'edit' ? props.testCase : null
  form.title = c?.title ?? ''
  form.suiteId = c ? c.suiteId : props.defaultSuiteId ?? null
  form.priority = c?.priority ?? 'P1'
  form.precondition = c?.precondition ?? ''
  for (const k of DETAIL_KEYS) form[k] = c?.[k] ?? ''
  form.steps = c && c.steps.length > 0
    ? c.steps.map((s) => ({ action: s.action, expected: s.expected, image: s.image ?? null }))
    : [{ action: '', expected: '' }]
  savedSnapshot.value = snapshot()
}

/** 고친 내용이 있으면 버릴지 묻는다. 부모가 다른 케이스로 바꾸거나 닫기 전에 부른다. */
async function confirmLeave(): Promise<boolean> {
  if (!dirty.value) return true
  return confirmDialog({ message: t('testcase.panel.discardConfirm') })
}
defineExpose({ confirmLeave })

async function close() {
  if (await confirmLeave()) emit('close')
}

/* ─── 패널 폭 조절 — 왼쪽 경계 핸들로 끌어서 최소 480px ~ 화면의 70% (브라우저에 기억) ─── */
const PANEL_MIN = 480
const PANEL_MAX_RATIO = 0.7
const panelWidth = useLocalStorage('qa-manager:case-panel-width', 672, { initOnMounted: true })
const { width: viewportWidth } = useWindowSize()
const resizable = computed(() => viewportWidth.value >= 768) // 좁은 화면은 전체 폭
const clampWidth = (w: number) => Math.round(Math.min(Math.max(w, PANEL_MIN), viewportWidth.value * PANEL_MAX_RATIO))
const effectiveWidth = computed(() => clampWidth(panelWidth.value))
const resizing = ref(false)
function startResize(e: PointerEvent) {
  const handle = e.currentTarget as HTMLElement
  handle.setPointerCapture(e.pointerId)
  resizing.value = true
  const move = (ev: PointerEvent) => { panelWidth.value = clampWidth(window.innerWidth - ev.clientX) }
  const up = () => {
    resizing.value = false
    handle.removeEventListener('pointermove', move)
    handle.removeEventListener('pointerup', up)
    handle.removeEventListener('pointercancel', up)
  }
  handle.addEventListener('pointermove', move)
  handle.addEventListener('pointerup', up)
  handle.addEventListener('pointercancel', up)
}
function resizeByKey(e: KeyboardEvent) {
  const step = e.shiftKey ? 64 : 16
  if (e.key === 'ArrowLeft') panelWidth.value = clampWidth(effectiveWidth.value + step)
  else if (e.key === 'ArrowRight') panelWidth.value = clampWidth(effectiveWidth.value - step)
  else return
  e.preventDefault()
}

/** 내용에 맞춰 늘어나는 textarea (field-sizing 미지원 웹뷰 대비). 숨은 탭에서는 건너뛴다. */
// height:auto 로 잠깐 접히는 순간 스크롤 영역이 짧아져 스크롤 위치가 위로 튄다 → 위치를 되돌린다.
// 컴포넌트가 다시 그려질 때마다 모든 칸을 다시 재지 않도록, 값이 바뀐 칸만 잰다.
function fitHeight(el: HTMLTextAreaElement & { _fitValue?: string }) {
  if (el._fitValue === el.value) return
  el._fitValue = el.value
  const scroller = el.closest('.overflow-y-auto')
  const top = scroller?.scrollTop ?? 0
  el.style.height = 'auto'
  if (el.scrollHeight > 0) {
    // data-max-rows 가 있으면 그 줄 수까지만 늘리고, 넘치면 칸 안에서 스크롤
    const maxRows = Number(el.dataset.maxRows) || 0
    const cs = getComputedStyle(el)
    const max = maxRows > 0
      ? parseFloat(cs.lineHeight) * maxRows + parseFloat(cs.paddingTop) + parseFloat(cs.paddingBottom) + parseFloat(cs.borderTopWidth) + parseFloat(cs.borderBottomWidth)
      : Infinity
    const h = el.scrollHeight + parseFloat(cs.borderTopWidth) + parseFloat(cs.borderBottomWidth)
    el.style.height = `${Math.min(h, max)}px`
    el.style.overflowY = h > max ? 'auto' : 'hidden'
  } else el._fitValue = undefined // 숨은 탭: 보일 때 다시 잰다
  if (scroller) scroller.scrollTop = top
}
const vAutosize = { mounted: fitHeight, updated: fitHeight }

/* ─── 스텝 편집 ─── */
function addStep() {
  form.steps.push({ action: '', expected: '' })
}
function removeStep(idx: number) {
  if (form.steps.length <= 1) return // 최소 1행 유지
  form.steps.splice(idx, 1)
}
function moveStep(idx: number, dir: -1 | 1) {
  const to = idx + dir
  if (to < 0 || to >= form.steps.length) return
  const [row] = form.steps.splice(idx, 1)
  form.steps.splice(to, 0, row!)
}

const upload = useUpload()
const stepImageInput = ref<HTMLInputElement | null>(null)
const uploadingStepIdx = ref<number | null>(null)
const lightboxSrc = ref<string | null>(null)
let pendingImageIdx = -1

function pickStepImage(idx: number) {
  pendingImageIdx = idx
  stepImageInput.value?.click()
}
async function onStepImagePick(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  const idx = pendingImageIdx
  pendingImageIdx = -1
  if (!file || idx < 0 || !form.steps[idx]) return
  uploadingStepIdx.value = idx
  try {
    form.steps[idx]!.image = await upload.uploadFile(file, 'qa_image')
  } catch (err: any) {
    error.value = err?.data?.message ?? err?.message ?? t('testcase.modal.imageUploadFailed')
  } finally {
    uploadingStepIdx.value = null
  }
}

/* ─── 저장 ─── */
const saving = ref(false)
const justSaved = ref(false)
let savedTimer: ReturnType<typeof setTimeout> | undefined

async function save() {
  error.value = null
  if (form.title.trim() === '') {
    error.value = t('testcase.panel.titleRequired')
    return
  }
  const steps: TestStep[] = form.steps
    .filter((s) => s.action.trim() !== '')
    .map((s) => ({ action: s.action.trim(), expected: s.expected.trim(), ...(s.image ? { image: s.image } : {}) }))
  if (steps.length === 0) {
    error.value = t('testcase.modal.stepsRequired')
    tab.value = 'content'
    return
  }
  const details = Object.fromEntries(DETAIL_KEYS.map((k) => [k, form[k].trim()])) as Record<DetailKey, string>
  saving.value = true
  try {
    const saved = props.mode === 'edit' && props.testCase
      ? await testing.updateCase(props.testCase.id, {
        suiteId: form.suiteId ?? 0, // 0 = 미분류(스위트 해제)
        title: form.title.trim(),
        precondition: form.precondition.trim(),
        steps,
        priority: form.priority,
        ...details,
      })
      : await testing.createCase(props.projectId, {
        suiteId: form.suiteId,
        title: form.title.trim(),
        precondition: form.precondition.trim() || null,
        steps,
        priority: form.priority,
        ...details,
      })
    savedSnapshot.value = snapshot() // 부모가 saved 로 케이스를 바꿔 다시 채우기 전에 깨끗한 상태로
    emit('saved', saved)
    justSaved.value = true
    clearTimeout(savedTimer)
    savedTimer = setTimeout(() => { justSaved.value = false }, 2000)
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testcase.modal.saveFailed')
  } finally {
    saving.value = false
  }
}

/* ─── 수행 이력 ─── */
const history = ref<TestCaseRunHistory[]>([])
const historyLoading = ref(false)
const historyError = ref(false)
const members = ref<Member[]>([])
const membersApi = useMembers()
const memberName = (id: number | null) => members.value.find((m) => m.id === id)?.name ?? null
const PLATFORM_LABELS: Record<string, string> = { PC: 'PC', ANDROID: 'Android', IOS: 'iOS' }

async function loadHistory() {
  history.value = []
  historyError.value = false
  if (props.mode !== 'edit' || !props.testCase) return
  const id = props.testCase.id
  historyLoading.value = true
  try {
    const [h] = await Promise.all([
      testing.caseRuns(id),
      members.value.length ? null : membersApi.list().then((ms) => { members.value = ms }).catch(() => {}),
    ])
    if (props.testCase?.id === id) history.value = h
  } catch {
    historyError.value = true
  } finally {
    historyLoading.value = false
  }
}

// 케이스가 바뀌면 폼과 이력을 다시 채운다. immediate 라서 history 등 위의 ref 가 모두 만들어진 뒤에 둬야 한다
// (앞에 두면 처음 열 때 loadHistory 가 아직 없는 ref 를 건드려 조용히 실패하고 이력이 비어 보인다)
watch(() => [props.mode, props.testCase?.id] as const, () => {
  fill()
  tab.value = 'content'
  loadHistory()
}, { immediate: true })

const latest = computed(() => history.value[0] ?? null)
const latestDate = computed(() => {
  const dates = history.value.flatMap((h) => h.items.map((i) => i.executedAt)).filter((d): d is string => !!d)
  return dates.sort().at(-1) ?? null
})

/* ─── 키보드: Esc 로 닫기 (이미지 확대 중이면 확대만 닫힘) ─── */
function onKeydown(e: KeyboardEvent) {
  if (e.key !== 'Escape' || lightboxSrc.value) return
  close()
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  clearTimeout(savedTimer)
})

const labelCls = 'w-24 shrink-0 pt-1.5 text-xs text-slate-400 dark:text-slate-500'
const fieldCls = 'w-full rounded-md border border-transparent bg-transparent px-2 py-1 text-sm text-slate-700 hover:border-slate-200 focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:text-slate-200 dark:placeholder-slate-600 dark:hover:border-slate-700'
const boxCls = 'w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500'
</script>

<template>
  <aside
    :class="['fixed inset-y-0 right-0 z-40 flex w-full flex-col overflow-hidden rounded-l-2xl', resizable ? 'max-w-none' : 'max-w-panel', resizing && 'select-none']"
    :style="resizable ? { width: `${effectiveWidth}px` } : undefined"
    class="border-l-2 border-slate-300 bg-white shadow-2xl ring-1 ring-slate-900/5 dark:border-slate-600 dark:bg-slate-900 dark:ring-black/40"
    :aria-label="mode === 'edit' ? $t('testcase.modal.editTitle') : $t('testcase.modal.createTitle')"
  >
    <!-- 폭 조절 핸들 (왼쪽 경계 가운데) -->
    <div
      v-if="resizable"
      role="separator"
      aria-orientation="vertical"
      tabindex="0"
      :aria-label="$t('testcase.panel.resize')"
      :aria-valuenow="effectiveWidth"
      :aria-valuemin="PANEL_MIN"
      :aria-valuemax="Math.round(viewportWidth * PANEL_MAX_RATIO)"
      class="group absolute inset-y-0 left-0 z-10 flex w-3 cursor-col-resize touch-none items-center justify-center focus:outline-none"
      @pointerdown.prevent="startResize"
      @keydown="resizeByKey"
      @dblclick="panelWidth = 672"
    >
      <span
        :class="[
          'h-12 w-1.5 rounded-full transition-colors',
          resizing ? 'bg-emerald-500' : 'bg-slate-300 group-hover:bg-slate-400 group-focus-visible:bg-emerald-500 dark:bg-slate-600 dark:group-hover:bg-slate-500',
        ]"
      />
    </div>

    <!-- 헤더: 닫기 · TC ID · 삭제 · 저장 -->
    <header class="flex h-header shrink-0 items-center gap-2 border-b border-slate-100 px-4 dark:border-slate-800">
      <button
        type="button"
        :title="$t('common.actions.close')"
        class="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200"
        @click="close"
      >
        <X class="h-4 w-4" />
      </button>
      <span class="text-xs text-slate-400 dark:text-slate-500">
        {{ mode === 'edit' ? (testCase?.code || `#${testCase?.id}`) : $t('testcase.modal.createTitle') }}
      </span>
      <div class="ml-auto flex items-center gap-2">
        <span v-if="justSaved && !dirty" class="text-xs text-emerald-600 dark:text-emerald-400">{{ $t('testcase.panel.saved') }}</span>
        <span v-else-if="dirty" class="text-xs text-amber-600 dark:text-amber-400">{{ $t('testcase.panel.unsaved') }}</span>
        <button
          v-if="mode === 'edit' && testCase"
          type="button"
          :title="$t('common.actions.delete')"
          class="rounded p-1.5 text-slate-400 hover:bg-red-50 hover:text-red-600 dark:text-slate-500 dark:hover:bg-red-500/10 dark:hover:text-red-400"
          @click="emit('delete', testCase)"
        >
          <Trash2 class="h-4 w-4" />
        </button>
        <button
          type="button"
          :disabled="saving || (mode === 'edit' && !dirty)"
          class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-50"
          @click="save"
        >{{ saving ? $t('common.state.saving') : mode === 'edit' ? $t('common.actions.save') : $t('common.actions.create') }}</button>
      </div>
    </header>

    <!-- 패널 안에서만 스크롤 — 끝에 닿아도 뒤 페이지로 넘어가지 않는다 -->
    <div class="min-h-0 flex-1 overflow-y-auto overscroll-contain px-6 pb-10 pt-5">
      <!-- 제목 -->
      <textarea
        v-model="form.title"
        v-autosize
        rows="1"
        maxlength="200"
        :placeholder="$t('testcase.panel.titlePlaceholder')"
        class="w-full resize-none overflow-hidden border-0 bg-transparent p-0 text-xl font-bold text-slate-800 placeholder-slate-300 focus:outline-none focus:ring-0 dark:text-slate-100 dark:placeholder-slate-600"
      />

      <!-- 속성 (노션 속성처럼 한 줄씩) -->
      <dl class="mt-4 space-y-1">
        <div class="flex items-start gap-2">
          <dt :class="labelCls">{{ $t('testcase.fields.code') }}</dt>
          <dd class="flex-1"><input v-model="form.code" type="text" maxlength="50" :placeholder="$t('testcase.panel.empty')" :class="fieldCls" /></dd>
        </div>
        <div class="flex items-start gap-2">
          <dt :class="labelCls">{{ $t('testcase.modal.suiteLabel') }}</dt>
          <dd class="flex-1"><AppSelect v-model="form.suiteId" size="sm" :options="suiteOptions" /></dd>
        </div>
        <div class="flex items-start gap-2">
          <dt :class="labelCls">{{ $t('testcase.modal.priorityLabel') }}</dt>
          <dd class="flex-1"><AppSelect v-model="form.priority" size="sm" :options="priorityOptions" /></dd>
        </div>
        <div v-for="k in (['categoryMid', 'categorySub', 'screenId', 'requirementId'] as const)" :key="k" class="flex items-start gap-2">
          <dt :class="labelCls">{{ $t(`testcase.fields.${k}`) }}</dt>
          <dd class="flex-1"><input v-model="form[k]" type="text" maxlength="100" :placeholder="$t('testcase.panel.empty')" :class="fieldCls" /></dd>
        </div>
      </dl>

      <p v-if="error" class="mt-4 rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>

      <!-- 탭 -->
      <nav class="mt-6 flex gap-4 border-b border-slate-100 text-sm dark:border-slate-800">
        <button
          v-for="tb in (mode === 'edit' ? ['content', 'history'] as const : ['content'] as const)"
          :key="tb"
          type="button"
          :class="[
            '-mb-px border-b-2 pb-2 font-medium transition-colors',
            tab === tb
              ? 'border-emerald-500 text-slate-800 dark:text-slate-100'
              : 'border-transparent text-slate-400 hover:text-slate-600 dark:text-slate-500 dark:hover:text-slate-300',
          ]"
          @click="tab = tb"
        >
          {{ $t(`testcase.panel.tab.${tb}`) }}
          <span v-if="tb === 'history' && history.length" class="ml-0.5 tabular-nums text-slate-400 dark:text-slate-500">{{ history.length }}</span>
        </button>
      </nav>

      <!-- 내용 -->
      <div v-show="tab === 'content'" class="mt-5 space-y-5">
        <label class="block">
          <span class="block text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.modal.preconditionLabel') }}</span>
          <textarea v-model="form.precondition" v-autosize data-max-rows="10" rows="2" maxlength="2000" :placeholder="$t('testcase.modal.preconditionPlaceholder')" :class="['mt-1 resize-none', boxCls]" />
        </label>
        <label class="block">
          <span class="block text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.fields.testData') }}</span>
          <textarea v-model="form.testData" v-autosize data-max-rows="10" rows="2" maxlength="2000" :placeholder="$t('testcase.modal.testDataPlaceholder')" :class="['mt-1 resize-none', boxCls]" />
        </label>

        <!-- 스텝 -->
        <div>
          <span class="block text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.modal.stepsLabel') }}</span>
          <div class="mt-1 space-y-3">
            <div v-for="(step, i) in form.steps" :key="i" class="flex items-start gap-2">
              <span class="mt-2 w-5 shrink-0 text-right text-xs tabular-nums text-slate-400 dark:text-slate-500">{{ i + 1 }}</span>
              <div class="min-w-0 flex-1 space-y-1.5">
                <textarea v-model="step.action" v-autosize rows="1" maxlength="500" :placeholder="$t('testcase.modal.actionPlaceholder')" :class="['resize-none overflow-hidden', boxCls]" />
                <textarea v-model="step.expected" v-autosize rows="1" maxlength="500" :placeholder="$t('testcase.modal.expectedPlaceholder')" :class="['resize-none overflow-hidden', boxCls]" />
                <div v-if="step.image" class="relative inline-block">
                  <img
                    :src="step.image"
                    :alt="step.action"
                    class="h-16 max-w-thumb cursor-zoom-in rounded-md border border-slate-200 object-cover dark:border-slate-700"
                    @click="lightboxSrc = step.image"
                  />
                  <button
                    type="button"
                    :title="$t('testflow.panel.removeImage')"
                    class="absolute -right-1.5 -top-1.5 rounded-full bg-black/60 p-0.5 text-white hover:bg-black/80"
                    @click="step.image = null"
                  >
                    <X class="h-3 w-3" />
                  </button>
                </div>
              </div>
              <div class="flex shrink-0 flex-col items-center gap-0.5 pt-1">
                <button
                  type="button"
                  :disabled="uploadingStepIdx != null"
                  :title="$t('testcase.modal.stepImage')"
                  :class="['rounded p-1 disabled:opacity-30', step.image ? 'text-sky-500 hover:bg-sky-50 dark:text-sky-400 dark:hover:bg-sky-500/10' : 'text-slate-400 hover:bg-slate-100 hover:text-slate-700 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-300']"
                  @click="pickStepImage(i)"
                >
                  <LoaderCircle v-if="uploadingStepIdx === i" class="h-4 w-4 animate-spin" />
                  <ImagePlus v-else class="h-4 w-4" />
                </button>
                <button type="button" :disabled="i === 0" :title="$t('testcase.modal.moveUp')" class="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700 disabled:opacity-30 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-300" @click="moveStep(i, -1)">
                  <ChevronUp class="h-4 w-4" />
                </button>
                <button type="button" :disabled="i === form.steps.length - 1" :title="$t('testcase.modal.moveDown')" class="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700 disabled:opacity-30 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-300" @click="moveStep(i, 1)">
                  <ChevronDown class="h-4 w-4" />
                </button>
                <button type="button" :disabled="form.steps.length <= 1" :title="$t('common.actions.delete')" class="rounded p-1 text-slate-400 hover:bg-red-50 hover:text-red-600 disabled:opacity-30 dark:text-slate-500 dark:hover:bg-red-500/10 dark:hover:text-red-400" @click="removeStep(i)">
                  <Trash2 class="h-4 w-4" />
                </button>
              </div>
            </div>
          </div>
          <input ref="stepImageInput" type="file" accept="image/*" class="hidden" @change="onStepImagePick" />
          <button
            type="button"
            class="mt-3 inline-flex items-center gap-1 rounded-md border border-dashed border-slate-300 px-2.5 py-1.5 text-xs font-medium text-slate-500 hover:border-emerald-300 hover:text-emerald-600 dark:border-slate-700 dark:text-slate-400 dark:hover:border-emerald-500/50 dark:hover:text-emerald-400"
            @click="addStep"
          >
            <Plus class="h-3.5 w-3.5" /> {{ $t('testcase.modal.addStep') }}
          </button>
        </div>
      </div>

      <!-- 수행 이력 -->
      <div v-if="tab === 'history'" class="mt-5">
        <p v-if="historyLoading" class="py-8 text-center text-sm text-slate-400 dark:text-slate-500">{{ $t('common.state.loading') }}</p>
        <p v-else-if="historyError" class="py-8 text-center text-sm text-slate-400 dark:text-slate-500">{{ $t('testcase.panel.historyFailed') }}</p>
        <p v-else-if="history.length === 0" class="py-8 text-center text-sm text-slate-400 dark:text-slate-500">{{ $t('testcase.panel.historyEmpty') }}</p>
        <template v-else>
          <!-- 요약 -->
          <div class="flex flex-wrap items-center gap-x-3 gap-y-1 rounded-lg bg-slate-50 px-4 py-3 text-sm dark:bg-slate-800/50">
            <span class="text-slate-500 dark:text-slate-400">{{ $t('testcase.panel.latestResult') }}</span>
            <TestResultBadge v-if="latest" :result="combineResults(latest.items.map((i) => i.result))" />
            <span class="text-xs text-slate-400 dark:text-slate-500">{{ latest?.runName }}<template v-if="latestDate"> · {{ formatDate(latestDate) }}</template></span>
            <span class="ml-auto text-xs text-slate-400 dark:text-slate-500">{{ $t('testcase.panel.runCount', { n: history.length }) }}</span>
          </div>

          <ol class="mt-3 space-y-2">
            <li v-for="h in history" :key="h.runId" class="rounded-lg border border-slate-100 px-4 py-3 dark:border-slate-800">
              <div class="flex flex-wrap items-center gap-2">
                <span v-if="h.updateVersion" class="text-xs tabular-nums text-slate-400 dark:text-slate-500">{{ h.updateVersion }}</span>
                <NuxtLink :to="`/run/${h.runId}`" class="text-sm font-medium text-slate-700 hover:text-emerald-600 hover:underline dark:text-slate-200 dark:hover:text-emerald-400">{{ h.runName }}</NuxtLink>
                <span v-if="h.closedAt" class="rounded-full bg-slate-100 px-1.5 py-0.5 text-2xs text-slate-500 dark:bg-slate-800 dark:text-slate-400">{{ $t('testrun.detail.closedBadge') }}</span>
                <TestResultBadge class="ml-auto" :result="combineResults(h.items.map((i) => i.result))" />
              </div>
              <p v-if="h.snapshotChanged" class="mt-1 flex items-center gap-1 text-xs text-amber-600 dark:text-amber-400">
                <AlertTriangle class="h-3 w-3 shrink-0" /> {{ $t('testcase.panel.snapshotChanged') }}
              </p>
              <ul class="mt-2 space-y-1">
                <li v-for="it in h.items" :key="it.runCaseId">
                  <NuxtLink
                    :to="`/run/${h.runId}?case=${it.runCaseId}`"
                    class="flex flex-wrap items-center gap-x-2 gap-y-0.5 rounded px-1 py-0.5 text-xs hover:bg-slate-50 dark:hover:bg-slate-800/60"
                  >
                    <span class="w-14 shrink-0 text-slate-500 dark:text-slate-400">{{ it.platform ? PLATFORM_LABELS[it.platform] ?? it.platform : $t('testrun.platform.common') }}</span>
                    <TestResultBadge :result="it.result" />
                    <span v-if="memberName(it.executedBy)" class="text-slate-500 dark:text-slate-400">{{ memberName(it.executedBy) }}</span>
                    <span v-if="it.executedAt" class="tabular-nums text-slate-400 dark:text-slate-500">{{ formatDateTime(it.executedAt) }}</span>
                    <span v-if="it.qaItemId" class="inline-flex items-center gap-0.5 text-blue-600 dark:text-blue-400">
                      <ExternalLink class="h-3 w-3" /> QA #{{ it.qaItemId }}
                    </span>
                    <span v-if="it.note" class="basis-full pl-16 text-slate-500 dark:text-slate-400">{{ it.note }}</span>
                  </NuxtLink>
                </li>
              </ul>
            </li>
          </ol>
        </template>
      </div>
    </div>

    <ImageLightbox :src="lightboxSrc" @close="lightboxSrc = null" />
  </aside>
</template>
