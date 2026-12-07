<script setup lang="ts">
import { Check, Copy, Info, Loader2, Plug } from '@lucide/vue'
import type { McpConnection, McpInfo } from '~/types/api'
import { formatDate, timeAgo } from '~/utils/format'

/**
 * 설정 > MCP — 서버 주소, 연결 방법, 연결된 앱 목록(해제).
 * clientName 은 동적 클라이언트 등록으로 앱이 스스로 밝힌 값(공격자 제어 가능) — 반드시 텍스트 보간으로만 렌더링한다(v-html 금지).
 */
const { t } = useI18n()
const { confirmDialog, alertDialog } = useAppDialog()
const mcp = useMcp()

const info = ref<McpInfo | null>(null)
const connections = ref<McpConnection[]>([])
const loading = ref(true)
const error = ref<string | null>(null)
/** 연결 목록만 따로 — 실패해도 나머지 화면은 그대로 두고 카드 안에서 다시 시도한다. */
const connectionsLoading = ref(false)
const connectionsError = ref<string | null>(null)
const revokingId = ref<number | null>(null)

type Tab = 'claude' | 'claudeCode' | 'other'
const tab = ref<Tab>('claude')
const tabs: Tab[] = ['claude', 'claudeCode', 'other']

const serverUrl = computed(() => info.value?.serverUrl ?? '')
const claudeCodeCommand = computed(() => `claude mcp add --transport http qa-manager ${serverUrl.value}`)

/** http:// 이거나 localhost/127.0.0.1 이면 claude.ai 웹 커넥터는 못 쓴다 */
const needsPublicHttps = computed(() => {
  const url = serverUrl.value
  if (!url) return false
  if (url.startsWith('http://')) return true
  try {
    const host = new URL(url).hostname
    return host === 'localhost' || host === '127.0.0.1'
  } catch {
    return false
  }
})

async function loadConnections() {
  connectionsLoading.value = true
  connectionsError.value = null
  try {
    connections.value = await mcp.connections()
  } catch (e: any) {
    connectionsError.value = e?.data?.message ?? t('mcp.connections.loadFailed')
  } finally {
    connectionsLoading.value = false
  }
}

onMounted(async () => {
  try {
    info.value = await mcp.info()
  } catch (e: any) {
    error.value = e?.data?.message ?? t('mcp.loadFailed')
    return
  } finally {
    loading.value = false
  }
  // MCP 가 꺼져 있어도 목록은 보여 준다 — 기존 연결을 확인·해제할 수 있어야 한다(다시 켜면 되살아난다).
  await loadConnections()
})

const copied = ref<'url' | 'command' | null>(null)
let copiedTimer: ReturnType<typeof setTimeout> | undefined
async function copy(text: string, which: 'url' | 'command') {
  try {
    await navigator.clipboard.writeText(text)
    copied.value = which
    clearTimeout(copiedTimer)
    copiedTimer = setTimeout(() => (copied.value = null), 2000)
  } catch {
    // 클립보드 API 를 못 쓰는 웹뷰 — 값은 화면에 보이므로 직접 선택해 복사할 수 있다.
  }
}
onBeforeUnmount(() => clearTimeout(copiedTimer))

function scopeLabel(scopes: string[]): string {
  const labels: string[] = []
  if (scopes.includes('qa:read')) labels.push(t('mcp.scope.read'))
  if (scopes.includes('qa:write')) labels.push(t('mcp.scope.write'))
  return labels.join('·')
}

async function revoke(c: McpConnection) {
  if (!(await confirmDialog({ message: t('mcp.connections.revokeConfirm', { name: c.clientName }), confirmLabel: t('mcp.connections.revoke'), danger: true }))) return
  revokingId.value = c.id
  try {
    await mcp.revoke(c.id)
    connections.value = connections.value.filter((x) => x.id !== c.id)
  } catch (e: any) {
    await alertDialog({ message: e?.data?.message ?? t('mcp.connections.revokeFailed'), danger: true })
    // 이미 해제됐거나(404) 상태가 바뀌었을 수 있다 — 서버 기준으로 다시 불러온다.
    await loadConnections()
  } finally {
    revokingId.value = null
  }
}

const cardClass = 'rounded-xl border border-slate-100 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-800/50'
const copyBtnClass = 'inline-flex shrink-0 items-center gap-1 rounded-md border border-slate-200 bg-white px-2.5 py-1 text-xs text-slate-600 hover:bg-slate-100 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300 dark:hover:bg-slate-800'
const codeBoxClass = 'min-w-0 flex-1 select-all break-all rounded-lg border border-slate-200 bg-white px-3 py-2 font-mono text-xs text-slate-700 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200'
</script>

<template>
  <div class="max-w-3xl space-y-5">
    <div v-if="loading" class="flex items-center gap-2 py-6 text-sm text-slate-400 dark:text-slate-500">
      <Loader2 class="h-4 w-4 animate-spin" />
    </div>

    <p v-else-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">{{ error }}</p>

    <template v-else>
      <!-- 관리자가 비활성화 — 서버 주소·연결 방법 대신 안내. 연결된 앱 목록은 아래에 그대로 -->
      <div v-if="!info?.enabled" :class="cardClass">
        <div class="flex items-start gap-3">
          <Info class="mt-0.5 h-4 w-4 shrink-0 text-slate-400 dark:text-slate-500" />
          <p class="text-sm text-slate-600 dark:text-slate-300">{{ $t('mcp.disabled') }}</p>
        </div>
      </div>

      <template v-else>
        <!-- 서버 주소 -->
        <div :class="cardClass">
          <p class="mb-2 text-sm font-semibold text-slate-800 dark:text-slate-100">{{ $t('mcp.server.title') }}</p>
          <div class="flex items-center gap-2">
            <code :class="codeBoxClass">{{ serverUrl }}</code>
            <button type="button" :class="copyBtnClass" @click="copy(serverUrl, 'url')">
              <Check v-if="copied === 'url'" class="h-3.5 w-3.5 text-emerald-600 dark:text-emerald-400" />
              <Copy v-else class="h-3.5 w-3.5" />
              {{ copied === 'url' ? $t('mcp.server.copied') : $t('mcp.server.copy') }}
            </button>
          </div>
          <p class="mt-2 text-xs text-slate-500 dark:text-slate-400">{{ $t('mcp.server.capabilities') }}</p>
          <p
            v-if="needsPublicHttps"
            class="mt-3 flex items-start gap-2 rounded-lg border border-amber-100 bg-amber-50 px-3 py-2 text-xs text-amber-700 dark:border-amber-500/30 dark:bg-amber-500/10 dark:text-amber-300"
          >
            <Info class="mt-0.5 h-3.5 w-3.5 shrink-0" />
            {{ $t('mcp.server.publicHttpsNotice') }}
          </p>
        </div>

        <!-- 연결 방법 -->
        <div :class="cardClass">
          <p class="mb-3 text-sm font-semibold text-slate-800 dark:text-slate-100">{{ $t('mcp.howTo.title') }}</p>
          <div class="mb-3 flex flex-wrap gap-1.5" role="tablist">
            <button
              v-for="k in tabs"
              :key="k"
              type="button"
              role="tab"
              :aria-selected="tab === k"
              :class="[
                'rounded-full px-3 py-1 text-xs font-medium transition-colors',
                tab === k
                  ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400'
                  : 'bg-white text-slate-600 hover:bg-slate-100 dark:bg-slate-900 dark:text-slate-300 dark:hover:bg-slate-800',
              ]"
              @click="tab = k"
            >{{ $t(`mcp.howTo.tabs.${k}`) }}</button>
          </div>

          <ol v-if="tab === 'claude'" class="list-decimal space-y-1 pl-5 text-sm text-slate-600 dark:text-slate-300">
            <li>{{ $t('mcp.howTo.claude.step1') }}</li>
            <li>{{ $t('mcp.howTo.claude.step2') }}</li>
            <li>{{ $t('mcp.howTo.claude.step3') }}</li>
          </ol>

          <div v-else-if="tab === 'claudeCode'" class="space-y-2">
            <p class="text-sm text-slate-600 dark:text-slate-300">{{ $t('mcp.howTo.claudeCode.intro') }}</p>
            <div class="flex items-center gap-2">
              <code :class="codeBoxClass">{{ claudeCodeCommand }}</code>
              <button type="button" :class="copyBtnClass" @click="copy(claudeCodeCommand, 'command')">
                <Check v-if="copied === 'command'" class="h-3.5 w-3.5 text-emerald-600 dark:text-emerald-400" />
                <Copy v-else class="h-3.5 w-3.5" />
                {{ copied === 'command' ? $t('mcp.server.copied') : $t('mcp.server.copy') }}
              </button>
            </div>
            <p class="text-sm text-slate-600 dark:text-slate-300">{{ $t('mcp.howTo.claudeCode.step3') }}</p>
          </div>

          <p v-else class="text-sm text-slate-600 dark:text-slate-300">{{ $t('mcp.howTo.other.intro') }}</p>
        </div>
      </template>

      <!-- 연결된 앱 (MCP 가 꺼져 있어도 표시) -->
      <div :class="cardClass">
        <p class="mb-3 text-sm font-semibold text-slate-800 dark:text-slate-100">{{ $t('mcp.connections.title') }}</p>
        <div v-if="connectionsLoading" class="flex items-center gap-2 py-2 text-sm text-slate-400 dark:text-slate-500">
          <Loader2 class="h-4 w-4 animate-spin" />
        </div>
        <div v-else-if="connectionsError" class="flex flex-wrap items-center gap-2 rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">
          <span class="flex-1">{{ connectionsError }}</span>
          <button type="button" :class="copyBtnClass" @click="loadConnections">{{ $t('mcp.connections.retry') }}</button>
        </div>
        <p v-else-if="connections.length === 0" class="py-2 text-xs text-slate-400 dark:text-slate-500">{{ $t('mcp.connections.empty') }}</p>
        <ul v-else class="divide-y divide-slate-100 overflow-hidden rounded-lg border border-slate-100 bg-white dark:divide-slate-800 dark:border-slate-800 dark:bg-slate-900">
          <li v-for="c in connections" :key="c.id" class="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2.5">
            <Plug class="h-3.5 w-3.5 shrink-0 text-slate-400 dark:text-slate-500" />
            <!-- 앱이 밝힌 이름 — 텍스트로만 -->
            <span class="min-w-[8rem] flex-1 truncate text-sm font-medium text-slate-700 dark:text-slate-200" :title="c.clientName">{{ c.clientName }}</span>
            <span class="rounded-full bg-emerald-50 px-2 py-0.5 text-[11px] font-medium text-emerald-600 dark:bg-emerald-500/10 dark:text-emerald-400">{{ scopeLabel(c.scopes) }}</span>
            <span class="text-xs text-slate-500 dark:text-slate-400">{{ $t('mcp.connections.connectedAt', { date: formatDate(c.createdAt) }) }}</span>
            <span class="text-xs text-slate-500 dark:text-slate-400">{{ c.lastUsedAt ? $t('mcp.connections.lastUsed', { when: timeAgo(c.lastUsedAt) }) : $t('mcp.connections.neverUsed') }}</span>
            <button
              type="button"
              :disabled="revokingId === c.id"
              class="inline-flex items-center gap-1 rounded-md border border-rose-200 bg-rose-50 px-2.5 py-1 text-xs font-medium text-rose-600 transition-colors hover:bg-rose-100 disabled:cursor-not-allowed disabled:opacity-60 dark:border-rose-500/30 dark:bg-rose-500/10 dark:text-rose-400 dark:hover:bg-rose-500/20"
              @click="revoke(c)"
            >
              <Loader2 v-if="revokingId === c.id" class="h-3.5 w-3.5 animate-spin" />
              {{ $t('mcp.connections.revoke') }}
            </button>
          </li>
        </ul>
      </div>
    </template>
  </div>
</template>
