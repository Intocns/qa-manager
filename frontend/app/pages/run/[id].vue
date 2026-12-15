<script setup lang="ts">
import { ArrowLeft, Ban, Bug, Circle, CircleCheck, CircleMinus, CircleSlash, CircleX, Copy, ExternalLink, ListRestart, Lock, LockOpen, OctagonAlert, RotateCcw } from '@lucide/vue'
import AppDialog from '~/components/base/AppDialog.vue'
import ImageLightbox from '~/components/base/ImageLightbox.vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import StatusBadge from '~/components/base/StatusBadge.vue'
import QAHistoryRow from '~/components/feature/QAHistoryRow.vue'
import NewQAModal from '~/components/feature/NewQAModal.vue'
import NewTestRunModal from '~/components/feature/testing/NewTestRunModal.vue'
import PlatformProgress from '~/components/feature/testing/PlatformProgress.vue'
import TestOwnerName from '~/components/feature/testing/TestOwnerName.vue'
import TestRunAssignees from '~/components/feature/testing/TestRunAssignees.vue'
import TestRunReport from '~/components/feature/testing/TestRunReport.vue'
import TestRunSuitePanel from '~/components/feature/testing/TestRunSuitePanel.vue'
import TestSuiteOwners from '~/components/feature/testing/TestSuiteOwners.vue'
import { groupCaseRows, itemStats, PLATFORM_LABELS, platformKey, platformKeysOf, platformStats, runMetrics, suiteOwner } from '~/utils/testRunMetrics'
import type { CaseRow, PlatformKey } from '~/utils/testRunMetrics'
import type {
  QaHistoryEntry,
  Member,
  Project,
  ProjectUpdate,
  QaItem,
  TestRunCase,
  TestRunCaseResult,
  TestRunDetail,
  TestRunSuite,
} from '~/types/api'

// QA 상세와 같은 넓은 화면 — 최대폭 없이 좌우 여백만 둔다 (default 레이아웃 meta.wide)
definePageMeta({ wide: true })

const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const runId = computed(() => Number(route.params.id))

const testingApi = useTesting()
const qaApi = useQa()
const updatesApi = useUpdates()
const projectsApi = useProjects()
const membersApi = useMembers()
const auth = useAuthStore()
const platformLabel = usePlatformLabel()

const detail = ref<TestRunDetail | null>(null)
useHead({ title: computed(() => detail.value?.run.name ?? '') })
const update = ref<ProjectUpdate | null>(null)
const loading = ref(true)
const error = ref<string | null>(null)
/** 결과/메모 저장 등 개별 액션 실패 메시지 */
const actionError = ref<string | null>(null)

const isClosed = computed(() => !!detail.value?.run.closedAt)

/* ─── 회차별 시나리오 (런 × 스위트) ─── */
const runSuites = computed(() => [...(detail.value?.suites ?? [])].sort((a, b) => a.sortOrder - b.sortOrder))
const suiteOrder = computed(() => new Map(runSuites.value.map((s, i) => [s.id, i])))
const suiteById = computed(() => new Map(runSuites.value.map((s) => [s.id, s])))
/** 시나리오가 있으면 시나리오 순서 → 케이스 순서. 시나리오 없는 케이스는 맨 뒤. */
const cases = computed(() => {
  if (!detail.value) return []
  const rank = (c: TestRunCase) => (c.runSuiteId != null ? suiteOrder.value.get(c.runSuiteId) ?? 1e9 : 1e9)
  return [...detail.value.cases].sort((a, b) => rank(a) - rank(b) || a.sortOrder - b.sortOrder)
})
const selectedId = ref<number | null>(null)
const selectedCase = computed(() => cases.value.find((c) => c.id === selectedId.value) ?? null)
/** 선택 케이스가 속한 런 시나리오 — 시나리오 사전조건을 TC 사전조건 앞에 보인다 */
const selectedCaseSuite = computed(() => {
  const id = selectedCase.value?.runSuiteId
  return id != null ? suiteById.value.get(id) ?? null : null
})
/** 시나리오 헤더를 누르면 가운데에 시나리오 패널. 케이스를 고르면 해제된다. */
const selectedSuiteId = ref<number | null>(null)
const selectedSuite = computed(() => runSuites.value.find((s) => s.id === selectedSuiteId.value) ?? null)
watch(selectedId, (id) => { if (id != null) selectedSuiteId.value = null })
async function selectSuite(id: number) {
  if (id === selectedSuiteId.value || !(await leaveSuitePanel())) return
  selectedSuiteId.value = id
  selectedId.value = null
}
async function selectCase(id: number) {
  if (!(await leaveSuitePanel())) return false
  selectedId.value = id
  return true
}
/** 시나리오 정보에 저장하지 않은 내용이 있으면 옮기기 전에 확인한다 */
const { confirmDialog } = useAppDialog()
const suitePanel = ref<InstanceType<typeof TestRunSuitePanel> | null>(null)
async function leaveSuitePanel() {
  return !suitePanel.value?.dirty || confirmDialog({
    message: t('testrun.suite.discardConfirm'), confirmLabel: t('testrun.suite.discard'), danger: true,
  })
}
onBeforeRouteLeave(leaveSuitePanel)
// 다른 런이나 다른 항목을 가리키는 링크로 옮길 때만 (보기·범위 전환은 아래에서 먼저 확인한다)
onBeforeRouteUpdate((to, from) =>
  to.params.id !== from.params.id || (to.query.case != null && to.query.case !== from.query.case) ? leaveSuitePanel() : true)

/** 보기: 케이스 수행(기본) / 담당자 / 리포트 — ?view= 로 남아 새로고침·공유에서 유지 */
const VIEWS = ['cases', 'assignees', 'report'] as const
type View = (typeof VIEWS)[number]
const view = computed<View>(() => VIEWS.find((v) => v === route.query.view) ?? 'cases')
async function setView(v: View) {
  if (v === view.value || !(await leaveSuitePanel())) return
  void router.replace({ query: { ...route.query, view: v === 'cases' ? undefined : v } })
}
/** 담당자 탭·리포트의 시나리오 줄을 누르면 케이스 보기로 돌아가 그 시나리오 패널을 연다 */
async function openSuitePanel(id: number) {
  await setView('cases')
  await selectSuite(id)
}

function applySuites(next: TestRunSuite[]) {
  if (!detail.value) return
  const byId = new Map(next.map((s) => [s.id, s]))
  detail.value = { ...detail.value, suites: (detail.value.suites ?? []).map((s) => byId.get(s.id) ?? s) }
}

/* ─── 보는 범위: 내 담당 / 전체 ───
 * 담당자(정)는 맡은 OS의 항목만, 담당자(부)·확인자는 시나리오의 모든 OS를 본다.
 * 내가 담당자(정·부)나 확인자인 시나리오가 있는 진행 중 런에서만 고를 수 있고, 처음에는 "내 담당" 으로 연다.
 * 처음 정한 범위는 담당자를 바꿔도 그대로 둔다 — 전체를 보던 중에 목록이 갑자기 줄지 않게.
 */
type Scope = 'mine' | 'all'
const me = computed(() => auth.user?.id ?? null)
const isMine = (s: TestRunSuite) => me.value != null
  && (s.ownerSubId === me.value || s.reviewerId === me.value || s.owners.some((o) => o.memberId === me.value))
const mySuiteIds = computed(() => new Set(runSuites.value.filter(isMine).map((s) => s.id)))
const suiteOf = (c: TestRunCase) => (c.runSuiteId != null ? suiteById.value.get(c.runSuiteId) : undefined)
/** 내가 수행할 항목 — 정으로 맡은 OS이거나 부담당자 */
function isOwnedCase(c: TestRunCase) {
  const s = suiteOf(c)
  return s != null && me.value != null && (s.ownerSubId === me.value || suiteOwner(s, platformKey(c.platform)) === me.value)
}
const isMyCase = (c: TestRunCase) => isOwnedCase(c) || (me.value != null && suiteOf(c)?.reviewerId === me.value)
const canScope = computed(() => !isClosed.value && mySuiteIds.value.size > 0)
const chosenScope = ref<Scope>('all')
const scope = computed<Scope>(() => (canScope.value ? chosenScope.value : 'all'))
const scopeCounts = computed(() => ({ mine: cases.value.filter(isMyCase).length, all: cases.value.length }))
const scopedCases = computed(() => (scope.value === 'mine' ? cases.value.filter(isMyCase) : cases.value))
const scopedExecuted = computed(() => scopedCases.value.filter((c) => c.result !== 'PENDING').length)
/** 특정 항목을 가리키던 case·suite 는 지운다 — 새로고침하면 그 항목 때문에 범위가 되돌아가므로 */
async function setScope(v: Scope) {
  if (v === scope.value || !(await leaveSuitePanel())) return
  chosenScope.value = v
  void router.replace({ query: { ...route.query, scope: v, case: undefined, suite: undefined } })
}
/** 내 담당이면 내가 수행할 첫 미수행 항목(확인만 맡았으면 첫 미수행 항목), 전체면 첫 항목 */
function firstCaseId(): number | null {
  const list = visibleCases.value
  if (scope.value === 'mine') {
    const pending = list.filter((c) => c.result === 'PENDING')
    const first = pending.find(isOwnedCase) ?? pending[0]
    if (first) return first.id
  }
  return list[0]?.id ?? null
}
watch(scope, () => {
  if (platformFilter.value !== 'all' && !platformsInRun.value.includes(platformFilter.value)) platformFilter.value = 'all'
  const outOfScope = selectedSuiteId.value != null
    ? scope.value === 'mine' && !mySuiteIds.value.has(selectedSuiteId.value)
    : !scopedCases.value.some((c) => c.id === selectedId.value)
  if (!outOfScope) return
  selectedSuiteId.value = null
  selectedId.value = firstCaseId()
})
const unassignedCount = computed(() => runSuites.value.filter((s) => s.owners.length === 0 || s.owners.some((o) => o.memberId == null)).length)

/** 테스터·담당자 이름 표시용 */
const members = ref<Member[]>([])
const memberName = (id: number | null | undefined) => members.value.find((m) => m.id === id)?.name ?? null

/** 스텝 참고 이미지 확대 보기 */
const stepLightboxSrc = ref<string | null>(null)

/* ─── 플랫폼 (실행 항목별 PC/Android/iOS, null=공통) ─── */
const platformsInRun = computed(() => {
  const keys = platformKeysOf(scopedCases.value)
  // OS 항목과 공통 항목이 섞였을 때만 "공통" 으로 거를 수 있다
  return keys.every((k) => k === 'COMMON') ? [] : keys
})
const platformFilter = ref<'all' | PlatformKey>('all')
const visibleCases = computed(() =>
  platformFilter.value === 'all' ? scopedCases.value : scopedCases.value.filter((c) => platformKey(c.platform) === platformFilter.value),
)

/* ─── 케이스 한 줄 = 같은 케이스의 OS별 실행 항목 ─── */
const allRows = computed(() => groupCaseRows(cases.value))
/** 보는 범위와 OS 필터에 남은 항목만 담은 줄 */
const visibleRows = computed<CaseRow[]>(() => {
  const ids = new Set(visibleCases.value.map((c) => c.id))
  return allRows.value
    .map((r) => ({ first: r.first, items: r.items.filter((c) => ids.has(c.id)) }))
    .filter((r) => r.items.length > 0)
})
const hasCase = (r: CaseRow, id: number | null) => r.items.some((c) => c.id === id)
const selectedRow = computed(() =>
  visibleRows.value.find((r) => hasCase(r, selectedId.value)) ?? allRows.value.find((r) => hasCase(r, selectedId.value)) ?? null)
/** 이어서 볼 OS — 케이스를 옮겨도 유지한다. 그 OS가 없는 케이스를 지나가도 바뀌지 않고, 칩·탭을 누르면 바뀐다 */
const lastPlatform = ref<PlatformKey | null>(null)
async function selectPlatformItem(c: TestRunCase) {
  if (await selectCase(c.id)) lastPlatform.value = platformKey(c.platform)
}
/** 줄을 골랐을 때 열 항목: 보던 OS → 내가 맡은 미수행 → 미수행 → 첫 항목 */
function itemToOpen(r: CaseRow): TestRunCase {
  const pending = r.items.filter((c) => c.result === 'PENDING')
  return r.items.find((c) => platformKey(c.platform) === lastPlatform.value)
    ?? pending.find(isOwnedCase) ?? pending[0] ?? r.items[0]!
}
function selectRow(r: CaseRow) {
  if (hasCase(r, selectedId.value)) return
  if (selectedCase.value) lastPlatform.value ??= platformKey(selectedCase.value.platform)
  void selectCase(itemToOpen(r).id)
}
// OS 필터를 바꾸면 보던 케이스의 그 OS 항목으로 옮긴다
watch(platformFilter, () => {
  if (selectedId.value == null || visibleCases.value.some((c) => c.id === selectedId.value)) return
  const full = allRows.value.find((r) => hasCase(r, selectedId.value))
  const row = full && visibleRows.value.find((r) => r.first.id === full.first.id)
  if (!row) return
  lastPlatform.value = null
  selectedId.value = row.items[0]!.id
})

/** 로컬 반영된 케이스 기준으로 재계산한 통계 (run.stats 는 로드 시점 값) */
const stats = computed(() => {
  const s = itemStats(cases.value)
  return { ...s, executed: s.total - s.pending }
})
const osStats = computed(() => platformStats(cases.value))
/** TC 단위(플랫폼 결과를 합친) 지표 — 통합테스트 양식과 같은 정의 */
const metrics = computed(() => runMetrics(cases.value))
/** 좌측 목록 그룹: 시나리오별. 시나리오가 없는 런은 그룹 하나(헤더 없음). */
const caseGroups = computed(() => {
  const groups: { suite: TestRunSuite | null; rows: CaseRow[] }[] = []
  for (const r of visibleRows.value) {
    const suite = suiteOf(r.first) ?? null
    const last = groups[groups.length - 1]
    if (last && last.suite?.id === suite?.id) last.rows.push(r)
    else groups.push({ suite, rows: [r] })
  }
  return groups
})
/** 시나리오 패널의 이전·다음 — 보는 범위 안에서 흐름 순서대로 */
const suiteNeighbors = computed(() => {
  const list = scope.value === 'mine' ? runSuites.value.filter(isMine) : runSuites.value
  const i = list.findIndex((s) => s.id === selectedSuiteId.value)
  return { prev: i > 0 ? list[i - 1]! : null, next: i >= 0 ? list[i + 1] ?? null : null }
})
/** 왼쪽 목록의 진행률 — 보는 범위 기준 (위쪽 통계는 항상 전체) */
const percent = computed(() =>
  scopedCases.value.length > 0 ? Math.round((scopedExecuted.value / scopedCases.value.length) * 100) : 0,
)

async function load() {
  loading.value = true
  error.value = null
  actionError.value = null
  try {
    const d = await testingApi.getRun(runId.value)
    detail.value = d
    platformFilter.value = 'all'
    lastPlatform.value = null
    // ?case=<실행 항목 id> / ?suite=<런 시나리오 id> 로 들어오면(수행 이력·내가 할 테스트 등) 그것을 고른다
    const wantedCase = cases.value.find((c) => c.id === Number(route.query.case))
    const wantedSuite = wantedCase ? undefined : runSuites.value.find((s) => s.id === Number(route.query.suite))
    // 내 담당이 아닌 것을 가리키는 링크면 전체로 연다
    const notMine = (wantedCase && !isMyCase(wantedCase)) || (wantedSuite && !isMine(wantedSuite))
    chosenScope.value = route.query.scope === 'all' || !canScope.value || notMine ? 'all' : 'mine'
    selectedSuiteId.value = wantedSuite?.id ?? null
    selectedId.value = wantedSuite ? null : wantedCase?.id ?? firstCaseId()
    membersApi.list().then((ms) => { members.value = ms }).catch(() => {})
    // 업데이트 정보(버전·제목/뒤로가기 경로)는 실패해도 페이지는 동작한다
    try {
      update.value = await updatesApi.get(d.run.updateId)
    } catch {
      update.value = null
    }
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testrun.detail.loadFailed')
  } finally {
    loading.value = false
  }
}
if (import.meta.client) onMounted(load)
watch(runId, () => { if (import.meta.client) load() })
// 같은 런 안에서 ?case 만 바뀌어도(수행 이력 링크 등) 그 항목을 고른다
watch(() => route.query.case, (raw) => {
  const c = cases.value.find((x) => x.id === Number(raw))
  if (!c) return
  if (!isMyCase(c)) chosenScope.value = 'all'
  lastPlatform.value = null
  selectedId.value = c.id
})
// 같은 런을 보던 중 담당 지정 알림 등으로 ?scope=mine 이 되면 따라간다. 방금 지정됐다면 담당 정보부터 다시 받는다
watch(() => route.query.scope, (raw) => {
  if (!detail.value || (raw !== 'mine' && raw !== 'all')) return
  if (raw === 'mine' && !canScope.value) void load()
  else chosenScope.value = raw
})
// 고른 항목이 목록 밖(스크롤 아래)에 있으면 보이게 한다 — 링크로 들어오거나 키보드로 옮길 때
watch(selectedId, (id) => {
  if (id == null || !import.meta.client) return
  nextTick(() => document.querySelector(`[data-run-row="${selectedRow.value?.first.id}"]`)?.scrollIntoView({ block: 'nearest' }))
})

function goBack() {
  if (update.value) router.push(`/project/${update.value.projectId}`)
  else router.back()
}

/* ─── 결과 아이콘/버튼 메타 ─── */
const RESULT_META: Record<TestRunCaseResult, { icon: any; cls: string }> = {
  PASS:    { icon: CircleCheck, cls: 'text-emerald-500 dark:text-emerald-400' },
  FAIL:    { icon: CircleX, cls: 'text-rose-500 dark:text-rose-400' },
  BLOCKED: { icon: OctagonAlert, cls: 'text-amber-500 dark:text-amber-400' },
  SKIP:    { icon: CircleMinus, cls: 'text-slate-400 dark:text-slate-500' },
  NT:      { icon: Ban, cls: 'text-orange-700 dark:text-orange-400' },
  NA:      { icon: CircleSlash, cls: 'text-violet-500 dark:text-violet-400' },
  PENDING: { icon: Circle, cls: 'text-slate-300 dark:text-slate-600' },
}
const RESULT_BUTTONS: { key: Exclude<TestRunCaseResult, 'PENDING'>; active: string; idle: string }[] = [
  { key: 'PASS',    active: 'bg-emerald-600 text-white', idle: 'bg-emerald-50 text-emerald-600 hover:bg-emerald-100 dark:bg-emerald-500/10 dark:text-emerald-400 dark:hover:bg-emerald-500/20' },
  { key: 'FAIL',    active: 'bg-rose-600 text-white',    idle: 'bg-rose-50 text-rose-600 hover:bg-rose-100 dark:bg-rose-500/10 dark:text-rose-400 dark:hover:bg-rose-500/20' },
  { key: 'BLOCKED', active: 'bg-amber-500 text-white',   idle: 'bg-amber-50 text-amber-600 hover:bg-amber-100 dark:bg-amber-500/10 dark:text-amber-400 dark:hover:bg-amber-500/20' },
  { key: 'SKIP',    active: 'bg-slate-600 text-white',   idle: 'bg-slate-100 text-slate-600 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700' },
  { key: 'NT',      active: 'bg-orange-700 text-white',  idle: 'bg-orange-50 text-orange-700 hover:bg-orange-100 dark:bg-orange-500/10 dark:text-orange-400 dark:hover:bg-orange-500/20' },
  { key: 'NA',      active: 'bg-violet-600 text-white',  idle: 'bg-violet-50 text-violet-600 hover:bg-violet-100 dark:bg-violet-500/10 dark:text-violet-400 dark:hover:bg-violet-500/20' },
]

function applyCase(next: TestRunCase) {
  if (!detail.value) return
  detail.value = {
    ...detail.value,
    cases: detail.value.cases.map((x) => (x.id === next.id ? next : x)),
  }
}

/* ─── 결과 저장 (클릭 즉시) ─── */
const savingResult = ref(false)
async function setResult(c: TestRunCase, result: TestRunCaseResult) {
  if (isClosed.value || savingResult.value || c.result === result) return
  savingResult.value = true
  actionError.value = null
  try {
    applyCase(await testingApi.updateRunCase(c.id, { result }))
  } catch (e: any) {
    actionError.value = e?.data?.message ?? t('testrun.detail.saveFailed')
  } finally {
    savingResult.value = false
  }
}

/* ─── 메모 (blur 시 저장) ─── */
const noteDraft = ref('')
watch(selectedCase, (c, prev) => {
  if (c?.id !== prev?.id) noteDraft.value = c?.note ?? ''
})
async function saveNote() {
  const c = selectedCase.value
  if (!c || isClosed.value) return
  if (noteDraft.value === (c.note ?? '')) return
  actionError.value = null
  try {
    applyCase(await testingApi.updateRunCase(c.id, { note: noteDraft.value }))
  } catch (e: any) {
    actionError.value = e?.data?.message ?? t('testrun.detail.saveFailed')
  }
}

/* ─── 런 종료/다시 열기 ─── */
const closing = ref(false)
async function toggleClosed() {
  if (!detail.value || closing.value) return
  closing.value = true
  actionError.value = null
  try {
    const run = await testingApi.updateRun(detail.value.run.id, { closed: !isClosed.value })
    detail.value = { ...detail.value, run }
  } catch (e: any) {
    actionError.value = e?.data?.message ?? t('testrun.detail.saveFailed')
  } finally {
    closing.value = false
  }
}

/* ─── 연결 QA 의 현재 상태·변경 내역 (실행 항목에 QA 가 붙어 있을 때) ─── */
const linkedQa = ref<QaItem | null>(null)
const linkedQaHistory = ref<QaHistoryEntry[]>([])
const linkedQaLoading = ref(false)
watch(() => selectedCase.value?.qaItemId ?? null, async (qaId) => {
  linkedQa.value = null
  linkedQaHistory.value = []
  if (qaId == null) return
  linkedQaLoading.value = true
  try {
    const [qa, history] = await Promise.all([qaApi.get(qaId), qaApi.history(qaId)])
    if (selectedCase.value?.qaItemId !== qaId) return // 그사이 다른 항목을 골랐으면 버린다
    linkedQa.value = qa
    linkedQaHistory.value = history
  } catch {
    // QA 가 지워졌거나 권한이 없으면 링크만 남긴다
  } finally {
    linkedQaLoading.value = false
  }
}, { immediate: true })

/* ─── 이 구성으로 새 런 (결과는 비우고 담당자는 이어받는다) ─── */
const newRunOpen = ref(false)
const newRunOpening = ref(false)
const newRunUpdates = ref<ProjectUpdate[]>([])
async function openNewRun() {
  if (!update.value || newRunOpening.value) return
  newRunOpening.value = true
  actionError.value = null
  try {
    newRunUpdates.value = await updatesApi.listByProject(update.value.projectId)
    newRunOpen.value = true
  } catch (e: any) {
    actionError.value = e?.data?.message ?? t('testrun.modal.loadFailed')
  } finally {
    newRunOpening.value = false
  }
}
function onNewRunCreated(d: TestRunDetail) {
  newRunOpen.value = false
  void router.push({ path: `/run/${d.run.id}`, query: d.run.unassignedSuites > 0 ? { view: 'assignees' } : {} })
}

/* ─── 런 복제 (결과까지 그대로) ─── */
const duplicateOpen = ref(false)
const duplicateName = ref('')
const duplicating = ref(false)
const duplicateError = ref<string | null>(null)
function openDuplicate() {
  if (!detail.value) return
  duplicateName.value = t('testrun.duplicate.defaultName', { name: detail.value.run.name })
  duplicateError.value = null
  duplicateOpen.value = true
}
async function submitDuplicate() {
  if (!detail.value || duplicating.value) return
  duplicating.value = true
  duplicateError.value = null
  try {
    const copy = await testingApi.duplicateRun(detail.value.run.id, duplicateName.value.trim())
    duplicateOpen.value = false
    await router.push(`/run/${copy.run.id}`)
  } catch (e: any) {
    duplicateError.value = e?.data?.message ?? t('testrun.duplicate.failed')
  } finally {
    duplicating.value = false
  }
}

/* ─── FAIL 케이스 → QA 항목 생성 ─── */
const qaOpen = ref(false)
const qaOpening = ref(false)
const qaModalReady = ref(false)
const qaTarget = ref<TestRunCase | null>(null)
const qaProjects = ref<Project[]>([])
const qaUpdates = ref<ProjectUpdate[]>([])
const qaMembers = ref<Member[]>([])

async function openQaModal(c: TestRunCase) {
  if (qaOpening.value) return
  qaTarget.value = c
  qaOpening.value = true
  actionError.value = null
  try {
    // 모달 보조 데이터는 최초 1회만 로드
    if (!qaModalReady.value) {
      const pid = update.value?.projectId
      const [ps, ms, us] = await Promise.all([
        projectsApi.list(),
        membersApi.list(),
        pid != null ? updatesApi.listByProject(pid) : updatesApi.listAll(),
      ])
      qaProjects.value = ps
      qaMembers.value = ms
      qaUpdates.value = us
      qaModalReady.value = true
    }
    qaOpen.value = true
  } catch (e: any) {
    actionError.value = e?.data?.message ?? t('testrun.detail.saveFailed')
  } finally {
    qaOpening.value = false
  }
}

const qaDefaultTitle = computed(() => {
  if (!qaTarget.value) return ''
  const platform = qaTarget.value.platform ? `·${PLATFORM_LABELS[qaTarget.value.platform] ?? qaTarget.value.platform}` : ''
  return `[TC${platform}] ${qaTarget.value.title}`
})
const qaDefaultDescription = computed(() => {
  const c = qaTarget.value
  if (!c) return ''
  const lines = c.steps.map((s, i) => `${i + 1}. ${s.action} — ${s.expected}`)
  if (c.note) lines.push('', `${t('testrun.qa.noteLabel')}: ${c.note}`)
  return lines.join('\n')
})

async function onQaCreated(qa: QaItem) {
  const c = qaTarget.value
  if (!c) return
  actionError.value = null
  try {
    applyCase(await testingApi.updateRunCase(c.id, { qaItemId: qa.id }))
  } catch (e: any) {
    actionError.value = e?.data?.message ?? t('testrun.detail.saveFailed')
  }
}

/* ─── 키보드 ↑/↓ 케이스 이동 (입력 포커스 중엔 무시) ─── */
function onKeydown(e: KeyboardEvent) {
  if (e.key !== 'ArrowUp' && e.key !== 'ArrowDown') return
  if (newRunOpen.value || duplicateOpen.value || qaOpen.value) return
  const el = e.target as HTMLElement | null
  if (el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.tagName === 'SELECT' || el.isContentEditable)) return
  const list = visibleRows.value
  if (list.length === 0) return
  const idx = list.findIndex((r) => hasCase(r, selectedId.value))
  const next = idx < 0
    ? 0
    : e.key === 'ArrowDown'
      ? Math.min(idx + 1, list.length - 1)
      : Math.max(idx - 1, 0)
  selectRow(list[next]!)
  e.preventDefault()
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <section>
    <!-- 로딩 스켈레톤 -->
    <div v-if="loading" class="animate-pulse space-y-4">
      <div class="h-4 w-24 rounded bg-slate-200 dark:bg-slate-800" />
      <div class="h-7 w-64 rounded bg-slate-200 dark:bg-slate-800" />
      <div class="flex flex-col gap-4 lg:flex-row">
        <div class="h-96 w-full rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900 lg:w-96" />
        <div class="h-96 flex-1 rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900" />
      </div>
    </div>

    <div v-else-if="error" class="rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</div>

    <template v-else-if="detail">
      <!-- 헤더 -->
      <div class="mb-4">
        <button
          type="button"
          class="inline-flex items-center gap-1 text-xs text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100"
          @click="goBack"
        >
          <ArrowLeft class="h-3.5 w-3.5" /> {{ $t('testrun.detail.back') }}
        </button>
        <div class="mt-2 flex flex-wrap items-center gap-3">
          <div class="min-w-0">
            <div class="flex min-w-0 items-center gap-2">
              <h1 class="truncate text-lg font-bold text-slate-800 dark:text-slate-100">{{ detail.run.name }}</h1>
              <span
                v-if="isClosed"
                class="shrink-0 rounded-full bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-500 dark:bg-slate-800 dark:text-slate-400"
              >{{ $t('testrun.detail.closedBadge') }}</span>
            </div>
            <p v-if="update" class="mt-0.5 truncate text-xs text-slate-400 dark:text-slate-500">
              {{ $t('testrun.detail.updateLabel', { version: update.version, title: update.title }) }}
            </p>
          </div>
          <div class="ml-auto flex flex-wrap items-center gap-2 text-xs">
            <span class="text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.statTotal') }} <b class="tabular-nums">{{ stats.total }}</b></span>
            <span class="text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.statExecuted') }} <b class="tabular-nums">{{ stats.executed }}</b></span>
            <span class="rounded-full bg-emerald-50 px-2 py-0.5 font-medium text-emerald-600 dark:bg-emerald-500/10 dark:text-emerald-400">{{ $t('testrun.result.pass') }} {{ stats.pass }}</span>
            <span class="rounded-full bg-rose-50 px-2 py-0.5 font-medium text-rose-600 dark:bg-rose-500/10 dark:text-rose-400">{{ $t('testrun.result.fail') }} {{ stats.fail }}</span>
            <!-- TC 단위 지표 (플랫폼 결과를 합쳐 계산) -->
            <span
              v-for="k in (['tcRate', 'coverage', 'defectRate', 'issueRate'] as const)"
              :key="k"
              :title="$t(`testrun.metric.${k}Hint`)"
              class="rounded-full bg-slate-100 px-2 py-0.5 text-slate-500 dark:bg-slate-800 dark:text-slate-400"
            >{{ $t(`testrun.metric.${k}`) }} <b class="tabular-nums text-slate-700 dark:text-slate-200">{{ metrics[k] }}%</b></span>
            <button
              v-if="update"
              type="button"
              :disabled="newRunOpening"
              class="inline-flex items-center gap-1 rounded-md border border-slate-200 px-3 py-1.5 font-medium text-slate-600 hover:bg-slate-50 disabled:opacity-60 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
              @click="openNewRun"
            >
              <ListRestart class="h-3.5 w-3.5" /> {{ $t('testrun.duplicate.newFromRun') }}
            </button>
            <button
              type="button"
              class="inline-flex items-center gap-1 rounded-md border border-slate-200 px-3 py-1.5 font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
              @click="openDuplicate"
            >
              <Copy class="h-3.5 w-3.5" /> {{ $t('testrun.duplicate.button') }}
            </button>
            <button
              type="button"
              :disabled="closing"
              class="inline-flex items-center gap-1 rounded-md border border-slate-200 px-3 py-1.5 font-medium text-slate-600 hover:bg-slate-50 disabled:opacity-60 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
              @click="toggleClosed"
            >
              <component :is="isClosed ? LockOpen : Lock" class="h-3.5 w-3.5" />
              {{ isClosed ? $t('testrun.detail.reopenRun') : $t('testrun.detail.closeRun') }}
            </button>
          </div>
        </div>
        <PlatformProgress :stats="osStats" class="mt-2 text-xs lg:justify-end" />
      </div>

      <p v-if="actionError" class="mb-3 rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ actionError }}</p>

      <!-- 보기 전환: 케이스 수행 / 담당자 / 리포트 -->
      <nav class="mb-4 flex gap-4 border-b border-slate-200 text-sm dark:border-slate-800">
        <button
          v-for="v in VIEWS"
          :key="v"
          type="button"
          :class="[
            '-mb-px border-b-2 pb-2 font-medium transition-colors',
            view === v
              ? 'border-emerald-500 text-slate-800 dark:text-slate-100'
              : 'border-transparent text-slate-400 hover:text-slate-600 dark:text-slate-500 dark:hover:text-slate-300',
          ]"
          @click="setView(v)"
        >{{ $t(`testrun.report.view.${v}`) }}</button>
      </nav>

      <TestRunReport
        v-if="view === 'report'"
        :cases="cases"
        :suites="runSuites"
        :members="members"
        @select-suite="openSuitePanel"
      />
      <TestRunAssignees
        v-else-if="view === 'assignees'"
        :key="detail.run.id"
        :run-id="detail.run.id"
        :cases="cases"
        :suites="runSuites"
        :members="members"
        :readonly="isClosed"
        @saved="applySuites"
        @select-suite="openSuitePanel"
      />

      <template v-else>
      <!-- 보는 범위와 담당자 미지정 안내 -->
      <div v-if="canScope || (!isClosed && unassignedCount > 0)" class="mb-3 flex flex-wrap items-center justify-between gap-2 text-xs">
        <div v-if="canScope" class="inline-flex rounded-lg bg-slate-100 p-0.5 dark:bg-slate-800">
          <button
            v-for="s in (['mine', 'all'] as const)"
            :key="s"
            type="button"
            :aria-pressed="scope === s"
            :class="[
              'rounded-md px-3 py-1 font-medium transition-colors',
              scope === s ? 'bg-white text-slate-800 shadow-sm dark:bg-slate-900 dark:text-slate-100' : 'text-slate-500 hover:text-slate-700 dark:text-slate-400 dark:hover:text-slate-200',
            ]"
            @click="setScope(s)"
          >{{ $t(`testrun.scope.${s}`) }} <span class="tabular-nums">{{ scopeCounts[s] }}</span></button>
        </div>
        <span v-if="!isClosed && unassignedCount > 0" class="ml-auto text-slate-500 dark:text-slate-400">
          {{ $t('testrun.scope.unassigned', { n: unassignedCount }) }} ·
          <button type="button" class="font-medium text-emerald-600 hover:underline dark:text-emerald-400" @click="setView('assignees')">{{ $t('testrun.scope.assign') }}</button>
        </span>
      </div>

      <div class="flex flex-col gap-4 lg:flex-row">
        <!-- 좌측: 케이스 목록 -->
        <aside class="w-full shrink-0 lg:w-96">
          <div class="rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
            <div class="border-b border-slate-100 px-4 py-3 dark:border-slate-800">
              <div class="flex items-center justify-between text-xs">
                <span class="font-semibold text-slate-600 dark:text-slate-300">{{ $t('testrun.detail.caseListTitle') }}</span>
                <span class="tabular-nums text-slate-400 dark:text-slate-500">{{ scopedExecuted }}/{{ scopedCases.length }}</span>
              </div>
              <div class="mt-2 h-1.5 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
                <div class="h-full rounded-full bg-emerald-500 transition-all dark:bg-emerald-400" :style="{ width: percent + '%' }" />
              </div>
              <!-- 플랫폼 필터 (플랫폼 지정 런에서만 노출) -->
              <div v-if="platformsInRun.length > 0" class="mt-2 flex flex-wrap items-center gap-1">
                <button
                  type="button"
                  :class="[
                    'rounded-full px-2 py-0.5 text-2xs font-medium transition-colors',
                    platformFilter === 'all'
                      ? 'bg-slate-800 text-white dark:bg-slate-200 dark:text-slate-900'
                      : 'bg-slate-100 text-slate-500 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-400 dark:hover:bg-slate-700',
                  ]"
                  @click="platformFilter = 'all'"
                >{{ $t('common.state.all') }}</button>
                <button
                  v-for="p in platformsInRun"
                  :key="p"
                  type="button"
                  :class="[
                    'rounded-full px-2 py-0.5 text-2xs font-medium transition-colors',
                    platformFilter === p
                      ? 'bg-slate-800 text-white dark:bg-slate-200 dark:text-slate-900'
                      : 'bg-slate-100 text-slate-500 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-400 dark:hover:bg-slate-700',
                  ]"
                  @click="platformFilter = p"
                >{{ platformLabel(p) }}</button>
              </div>
            </div>
            <ul v-if="visibleCases.length > 0" class="max-h-[calc(100vh-16rem)] divide-y divide-slate-100 overflow-y-auto dark:divide-slate-800">
              <template v-for="g in caseGroups" :key="g.suite?.id ?? 'none'">
              <!-- 시나리오 헤더: 누르면 회차별 시나리오 정보. 스크롤해도 위에 붙어 있어 지금 어느 시나리오인지 보인다 -->
              <li v-if="g.suite" class="sticky top-0 z-10">
                <button
                  type="button"
                  :class="[
                    'flex w-full flex-wrap items-center gap-x-2 gap-y-1 border-l-4 border-emerald-500 px-4 py-2.5 text-left text-xs dark:border-emerald-400',
                    g.suite.id === selectedSuiteId
                      ? 'bg-emerald-50 dark:bg-emerald-950'
                      : 'bg-slate-100 hover:bg-slate-200 dark:bg-slate-800 dark:hover:bg-slate-700',
                  ]"
                  @click="selectSuite(g.suite.id)"
                >
                  <span class="min-w-0 flex-1 truncate font-semibold text-slate-800 dark:text-slate-100">
                    <span v-if="g.suite.code" class="mr-1 font-normal tabular-nums text-slate-400 dark:text-slate-500">{{ g.suite.code }}</span>{{ g.suite.name }}
                  </span>
                  <span class="shrink-0 rounded-full bg-white px-1.5 py-0.5 text-2xs text-slate-500 dark:bg-slate-900 dark:text-slate-400">{{ $t(`testrun.suite.status.${g.suite.status}`) }}</span>
                  <TestSuiteOwners :suite="g.suite" :members="members" class="w-full" />
                </button>
              </li>
              <li v-else-if="runSuites.length > 0" class="sticky top-0 z-10 border-l-4 border-slate-300 bg-slate-100 px-4 py-2.5 text-xs font-semibold text-slate-500 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-400">
                {{ $t('testcase.suite.unsorted') }}
              </li>
              <!-- 케이스 한 줄: 제목 + OS별 결과 칩. OS 구분이 없으면 결과 아이콘만 -->
              <li
                v-for="r in g.rows"
                :key="r.first.id"
                :data-run-row="r.first.id"
                :class="[
                  'flex flex-wrap items-center gap-x-2 gap-y-1 px-4 py-2 transition',
                  hasCase(r, selectedId) ? 'bg-emerald-50/60 dark:bg-emerald-500/10' : 'hover:bg-slate-50 dark:hover:bg-slate-800/60',
                ]"
              >
                <button type="button" class="flex min-w-40 flex-1 items-center gap-2 py-0.5 text-left" :title="r.first.title" @click="selectRow(r)">
                  <component
                    :is="RESULT_META[r.first.result].icon"
                    v-if="!r.first.platform"
                    :class="['h-4 w-4 shrink-0', RESULT_META[r.first.result].cls]"
                  />
                  <span
                    :class="[
                      'min-w-0 flex-1 truncate text-sm',
                      hasCase(r, selectedId) ? 'font-medium text-slate-800 dark:text-slate-100' : 'text-slate-600 dark:text-slate-300',
                    ]"
                  >{{ r.first.title }}</span>
                </button>
                <span v-if="r.first.platform" class="flex shrink-0 gap-1">
                  <button
                    v-for="c in r.items"
                    :key="c.id"
                    type="button"
                    :aria-pressed="c.id === selectedId"
                    :aria-label="$t('testrun.detail.caseOs', { title: c.title, platform: platformLabel(platformKey(c.platform)), result: $t(`testrun.result.${c.result.toLowerCase()}`) })"
                    :class="[
                      'inline-flex items-center gap-1 rounded border px-1.5 py-0.5 text-3xs font-medium transition-colors',
                      c.id === selectedId
                        ? 'border-emerald-500 bg-white text-slate-800 dark:border-emerald-400 dark:bg-slate-900 dark:text-slate-100'
                        : 'border-slate-200 text-slate-500 hover:border-slate-400 dark:border-slate-700 dark:text-slate-400 dark:hover:border-slate-500',
                    ]"
                    @click="selectPlatformItem(c)"
                  >
                    {{ platformLabel(platformKey(c.platform)) }}
                    <component :is="RESULT_META[c.result].icon" :class="['h-3.5 w-3.5 shrink-0', RESULT_META[c.result].cls]" />
                  </button>
                </span>
              </li>
              </template>
            </ul>
            <div v-else class="px-4 py-8 text-center text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.detail.emptyCases') }}</div>
          </div>
        </aside>

        <!-- 중앙: 선택 케이스 카드 -->
        <div class="min-w-0 flex-1">
          <TestRunSuitePanel
            v-if="selectedSuite"
            ref="suitePanel"
            :suite="selectedSuite"
            :cases="cases.filter((c) => c.runSuiteId === selectedSuite!.id)"
            :members="members"
            :readonly="isClosed"
            :prev="suiteNeighbors.prev"
            :next="suiteNeighbors.next"
            @navigate="selectSuite"
            @saved="applySuites([$event])"
          />
          <div v-else-if="selectedCase" class="rounded-xl border border-slate-200 bg-white p-5 dark:border-slate-800 dark:bg-slate-900">
            <!-- OS 탭 — 결과·메모·QA 연결은 OS마다 기록한다 -->
            <div v-if="selectedRow && selectedCase.platform" class="mb-4 flex flex-wrap gap-1">
              <button
                v-for="c in selectedRow.items"
                :key="c.id"
                type="button"
                :aria-pressed="c.id === selectedId"
                :class="[
                  'inline-flex items-center gap-1.5 rounded-md border px-3 py-1.5 text-xs font-medium transition-colors',
                  c.id === selectedId
                    ? 'border-emerald-500 bg-emerald-50 text-emerald-700 dark:border-emerald-500/60 dark:bg-emerald-500/10 dark:text-emerald-400'
                    : 'border-slate-200 text-slate-500 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-400 dark:hover:bg-slate-800/60',
                ]"
                @click="selectPlatformItem(c)"
              >
                {{ platformLabel(platformKey(c.platform)) }}
                <component :is="RESULT_META[c.result].icon" :class="['h-3.5 w-3.5 shrink-0', RESULT_META[c.result].cls]" />
              </button>
            </div>
            <div class="flex flex-wrap items-center gap-2">
              <h2 class="min-w-0 flex-1 text-base font-semibold text-slate-800 dark:text-slate-100">{{ selectedCase.title }}</h2>
              <PriorityBadge :priority="selectedCase.priority" />
              <NuxtLink
                v-if="selectedCase.qaItemId"
                :to="`/qa/${selectedCase.qaItemId}`"
                class="inline-flex shrink-0 items-center gap-1 rounded-md bg-blue-50 px-2 py-1 text-xs font-medium text-blue-600 hover:bg-blue-100 dark:bg-blue-500/10 dark:text-blue-400 dark:hover:bg-blue-500/20"
              >
                <ExternalLink class="h-3 w-3" /> {{ $t('testrun.detail.viewQa', { id: selectedCase.qaItemId }) }}
              </NuxtLink>
            </div>

            <!-- 통합테스트 양식 정보 (런 생성 시점 스냅샷) -->
            <dl
              v-if="selectedCaseSuite || selectedCase.code || selectedCase.categoryMid || selectedCase.categorySub || selectedCase.screenId || selectedCase.requirementId || selectedCase.executedBy"
              class="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-xs"
            >
              <div v-for="f in [
                { k: 'code', v: selectedCase.code },
                { k: 'categoryMid', v: [selectedCase.categoryMid, selectedCase.categorySub].filter(Boolean).join(' › ') },
                { k: 'screenId', v: selectedCase.screenId },
                { k: 'requirementId', v: selectedCase.requirementId },
              ].filter((x) => x.v)" :key="f.k" class="flex gap-1">
                <dt class="text-slate-400 dark:text-slate-500">{{ $t(`testcase.fields.${f.k}`) }}</dt>
                <dd class="text-slate-600 dark:text-slate-300">{{ f.v }}</dd>
              </div>
              <div v-if="selectedCaseSuite" class="flex gap-1">
                <dt class="text-slate-400 dark:text-slate-500">{{ $t('testrun.suite.ownerMainId') }}</dt>
                <dd class="min-w-0"><TestOwnerName :member-id="suiteOwner(selectedCaseSuite, platformKey(selectedCase.platform))" :members="members" /></dd>
              </div>
              <div v-if="selectedCase.executedBy" class="flex gap-1">
                <dt class="text-slate-400 dark:text-slate-500">{{ $t('testrun.detail.tester') }}</dt>
                <dd class="text-slate-600 dark:text-slate-300">{{ memberName(selectedCase.executedBy) ?? '—' }}</dd>
              </div>
            </dl>

            <!-- 종료된 런 안내 -->
            <div v-if="isClosed" class="mt-3 flex items-center gap-1.5 rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-600 dark:bg-amber-500/10 dark:text-amber-400">
              <Lock class="h-3.5 w-3.5 shrink-0" /> {{ $t('testrun.detail.closedNotice') }}
            </div>

            <!-- 시나리오 사전조건 (소속 TC 공통) -->
            <div v-if="selectedCaseSuite?.precondition" class="mt-4">
              <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.suitePrecondition') }}</span>
              <p class="mt-1 whitespace-pre-wrap rounded-md bg-slate-50 px-3 py-2 text-sm text-slate-700 dark:bg-slate-800/50 dark:text-slate-200">{{ selectedCaseSuite.precondition }}</p>
            </div>

            <!-- 사전 조건 -->
            <div v-if="selectedCase.precondition" class="mt-4">
              <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.precondition') }}</span>
              <p class="mt-1 whitespace-pre-wrap rounded-md bg-slate-50 px-3 py-2 text-sm text-slate-700 dark:bg-slate-800/50 dark:text-slate-200">{{ selectedCase.precondition }}</p>
            </div>

            <!-- 테스트 데이터 -->
            <div v-if="selectedCase.testData" class="mt-4">
              <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testcase.fields.testData') }}</span>
              <p class="mt-1 whitespace-pre-wrap rounded-md bg-slate-50 px-3 py-2 text-sm text-slate-700 dark:bg-slate-800/50 dark:text-slate-200">{{ selectedCase.testData }}</p>
            </div>

            <!-- 스텝 테이블 -->
            <div class="mt-4">
              <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.steps') }}</span>
              <div class="mt-1 overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
                <table class="w-full text-sm">
                  <thead>
                    <tr class="bg-slate-50 text-left text-xs text-slate-500 dark:bg-slate-800/50 dark:text-slate-400">
                      <th class="w-10 px-3 py-2 font-medium">{{ $t('testrun.detail.stepNo') }}</th>
                      <th class="px-3 py-2 font-medium">{{ $t('testrun.detail.stepAction') }}</th>
                      <th class="px-3 py-2 font-medium">{{ $t('testrun.detail.stepExpected') }}</th>
                    </tr>
                  </thead>
                  <tbody class="divide-y divide-slate-100 dark:divide-slate-800">
                    <tr v-for="(s, i) in selectedCase.steps" :key="i" class="align-top">
                      <td class="px-3 py-2 tabular-nums text-slate-400 dark:text-slate-500">{{ i + 1 }}</td>
                      <td class="whitespace-pre-wrap px-3 py-2 text-slate-700 dark:text-slate-200">
                        {{ s.action }}
                        <!-- 스텝 참고 이미지 (플로우 노드에서 전달) — 클릭 시 확대 -->
                        <img
                          v-if="s.image"
                          :src="s.image"
                          :alt="s.action"
                          class="mt-1.5 h-20 max-w-60 cursor-zoom-in rounded-md border border-slate-200 object-cover dark:border-slate-700"
                          @click="stepLightboxSrc = s.image"
                        />
                      </td>
                      <td class="whitespace-pre-wrap px-3 py-2 text-slate-600 dark:text-slate-300">{{ s.expected }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>

            <!-- 결과 버튼 -->
            <div class="mt-5 flex flex-wrap items-center gap-2">
              <button
                v-for="b in RESULT_BUTTONS"
                :key="b.key"
                type="button"
                :disabled="isClosed || savingResult"
                :class="[
                  'rounded-md px-3 py-1.5 text-sm font-medium transition disabled:cursor-not-allowed disabled:opacity-50',
                  selectedCase.result === b.key ? b.active : b.idle,
                ]"
                @click="setResult(selectedCase, b.key)"
              >
                {{ $t('testrun.result.' + b.key.toLowerCase()) }}
              </button>
              <button
                v-if="selectedCase.result !== 'PENDING'"
                type="button"
                :disabled="isClosed || savingResult"
                class="inline-flex items-center gap-1 text-xs text-slate-400 hover:text-slate-600 disabled:cursor-not-allowed disabled:opacity-50 dark:text-slate-500 dark:hover:text-slate-300"
                @click="setResult(selectedCase, 'PENDING')"
              >
                <RotateCcw class="h-3 w-3" /> {{ $t('testrun.detail.resetToPending') }}
              </button>
              <button
                v-if="selectedCase.result === 'FAIL' && !selectedCase.qaItemId"
                type="button"
                :disabled="qaOpening || isClosed"
                class="ml-auto inline-flex items-center gap-1 rounded-md bg-blue-500 px-2.5 py-1.5 text-xs font-medium text-white hover:bg-blue-600 disabled:opacity-60"
                @click="openQaModal(selectedCase)"
              >
                <Bug class="h-3.5 w-3.5" /> {{ $t('testrun.detail.createQa') }}
              </button>
            </div>

            <!-- 메모 -->
            <label class="mt-5 block">
              <span class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.note') }}</span>
              <textarea
                v-model="noteDraft"
                rows="3"
                maxlength="4000"
                :disabled="isClosed"
                :placeholder="$t('testrun.detail.notePlaceholder')"
                class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 disabled:bg-slate-100 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500 dark:disabled:bg-slate-800"
                @blur="saveNote"
              />
            </label>

            <!-- 연결 QA 변경 내역 -->
            <section v-if="selectedCase.qaItemId" class="mt-5 border-t border-slate-100 pt-4 dark:border-slate-800">
              <h3 class="flex flex-wrap items-center gap-2 text-xs font-medium text-slate-500 dark:text-slate-400">
                {{ $t('testrun.detail.qaHistory') }}
                <template v-if="linkedQa">
                  <NuxtLink :to="`/qa/${linkedQa.id}`" class="min-w-0 truncate font-normal text-slate-600 hover:underline dark:text-slate-300">
                    #{{ linkedQa.id }} {{ linkedQa.title }}
                  </NuxtLink>
                  <StatusBadge :status="linkedQa.status" />
                </template>
              </h3>
              <p v-if="linkedQaLoading" class="mt-3 text-xs text-slate-400 dark:text-slate-500">{{ $t('common.state.loading') }}</p>
              <div v-else-if="linkedQaHistory.length > 0" class="mt-3 space-y-2">
                <QAHistoryRow v-for="h in linkedQaHistory" :key="h.id" :entry="h" readonly />
              </div>
              <p v-else class="mt-3 text-xs text-slate-400 dark:text-slate-500">{{ $t('testrun.detail.qaHistoryEmpty') }}</p>
            </section>
          </div>
          <div v-else class="rounded-xl border border-dashed border-slate-200 px-4 py-16 text-center text-sm text-slate-400 dark:border-slate-800 dark:text-slate-500">
            {{ $t('testrun.detail.selectCase') }}
          </div>
        </div>
      </div>
      </template>

      <NewQAModal
        :open="qaOpen"
        :projects="qaProjects"
        :updates="qaUpdates"
        :members="qaMembers"
        :default-update-id="detail.run.updateId"
        :default-title="qaDefaultTitle"
        :default-description="qaDefaultDescription"
        @close="qaOpen = false"
        @created="onQaCreated"
      />

      <NewTestRunModal
        v-if="newRunOpen && update"
        :open="newRunOpen"
        :project-id="update.projectId"
        :updates="newRunUpdates"
        :source-run-id="detail.run.id"
        @close="newRunOpen = false"
        @created="onNewRunCreated"
      />

      <!-- 런 복제 -->
      <AppDialog :open="duplicateOpen" :title="$t('testrun.duplicate.title')" max-width="max-w-md" @close="duplicateOpen = false">
        <form id="duplicate-run-form" class="space-y-3" @submit.prevent="submitDuplicate">
          <p class="text-sm text-slate-600 dark:text-slate-300">{{ $t('testrun.duplicate.description') }}</p>
          <label class="block">
            <span class="block text-xs font-medium text-slate-600 dark:text-slate-300">{{ $t('testrun.modal.nameLabel') }}</span>
            <input
              v-model="duplicateName"
              type="text"
              required
              maxlength="150"
              class="mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100"
            />
          </label>
          <p v-if="duplicateError" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ duplicateError }}</p>
        </form>
        <template #footer>
          <button
            type="button"
            class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
            @click="duplicateOpen = false"
          >{{ $t('common.actions.cancel') }}</button>
          <button
            type="submit"
            form="duplicate-run-form"
            :disabled="duplicating || duplicateName.trim() === ''"
            class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-50"
          >{{ duplicating ? $t('testrun.duplicate.submitting') : $t('testrun.duplicate.submit') }}</button>
        </template>
      </AppDialog>

      <!-- 스텝 참고 이미지 확대 보기 -->
      <ImageLightbox :src="stepLightboxSrc" @close="stepLightboxSrc = null" />
    </template>
  </section>
</template>
