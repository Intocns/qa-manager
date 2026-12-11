<script setup lang="ts">
import { Check } from '@lucide/vue'
import AppLogo from '~/components/base/AppLogo.vue'
import type { OAuthPendingView } from '~/types/api'

definePageMeta({ layout: 'blank' })

const route = useRoute()
const auth = useAuthStore()
const mcp = useMcp()
const { t } = useI18n()
useHead({ title: computed(() => t('mcp.consent.tabTitle')) })
const { enabled: demoEnabled } = useDemo()

// request 는 한 번 읽어 고정한다 (로그에 남기지 않는다).
const requestId = typeof route.query.request === 'string' ? route.query.request : ''

const view = ref<OAuthPendingView | null>(null)
const loading = ref(true)
const expired = ref(false)
const submitting = ref(false)
const errorMessage = ref<string | null>(null)

onMounted(async () => {
  // 데모 빌드에는 OAuth 서버가 없다 — 항상 만료 안내.
  if (demoEnabled.value || !requestId) {
    expired.value = true
    loading.value = false
    return
  }
  try {
    view.value = await mcp.pending(requestId)
  } catch {
    expired.value = true
  } finally {
    loading.value = false
  }
})

async function decide(approve: boolean) {
  if (submitting.value || !view.value) return
  submitting.value = true
  errorMessage.value = null
  try {
    const res = await mcp.decide(requestId, approve)
    // 백엔드가 돌려준 주소로만 이동한다. 이동 중에도 버튼은 계속 비활성.
    window.location.href = res.redirectUrl
  } catch (e: any) {
    if (e?.status === 404 || e?.statusCode === 404) {
      expired.value = true
    } else {
      errorMessage.value = t('mcp.consent.failed')
    }
    submitting.value = false
  }
}

const hasRead = computed(() => view.value?.scopes.includes('qa:read') ?? false)
const hasWrite = computed(() => view.value?.scopes.includes('qa:write') ?? false)
</script>

<template>
  <div class="flex min-h-screen items-center justify-center px-4">
    <div class="w-full max-w-sm rounded-xl border border-gray-200 bg-white p-8 shadow-sm dark:border-slate-800 dark:bg-slate-900">
      <div class="mb-6 flex items-center gap-2">
        <AppLogo class="h-6 w-6 shrink-0 text-emerald-600 dark:text-emerald-400" />
        <h1 class="text-lg font-semibold tracking-tight">QA Manager</h1>
      </div>

      <p v-if="loading" class="text-sm text-gray-500 dark:text-slate-400">{{ $t('mcp.consent.working') }}</p>

      <p
        v-else-if="expired || !view"
        class="rounded-md bg-amber-50 px-3 py-2 text-sm text-amber-800 dark:bg-amber-500/10 dark:text-amber-300"
      >
        {{ $t('mcp.consent.expired') }}
      </p>

      <div v-else class="space-y-5">
        <!-- clientName 은 공격자가 정할 수 있다 — 보간(텍스트)으로만 출력 -->
        <h2 class="text-base font-semibold break-words">{{ $t('mcp.consent.heading', { client: view.clientName }) }}</h2>

        <div>
          <p class="text-sm text-gray-700 dark:text-slate-300">
            {{ $t('mcp.consent.account', { name: auth.user?.name ?? '', username: auth.user?.username ?? '' }) }}
          </p>
          <ul class="mt-2 space-y-1.5 text-sm text-gray-700 dark:text-slate-300">
            <li v-if="hasRead" class="flex items-start gap-2">
              <Check class="mt-0.5 h-4 w-4 shrink-0 text-emerald-600 dark:text-emerald-400" />
              <span>{{ $t('mcp.consent.scopeRead') }}</span>
            </li>
            <li v-if="hasWrite" class="flex items-start gap-2">
              <Check class="mt-0.5 h-4 w-4 shrink-0 text-emerald-600 dark:text-emerald-400" />
              <span>{{ $t('mcp.consent.scopeWrite') }}</span>
            </li>
          </ul>
        </div>

        <div class="rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2.5 dark:border-emerald-500/30 dark:bg-emerald-500/10">
          <p class="text-xs text-emerald-800 dark:text-emerald-300">{{ $t('mcp.consent.redirectLabel') }}</p>
          <p class="mt-0.5 break-all font-mono text-base font-bold text-emerald-900 dark:text-emerald-300">{{ view.redirectHost }}</p>
          <!-- 쿼리를 뺀 전체 주소(scheme://host:port/path) — 텍스트로만 -->
          <p class="mt-1 break-all font-mono text-xs text-emerald-900 dark:text-emerald-300">{{ view.redirectUri }}</p>
        </div>

        <p class="text-xs text-gray-500 dark:text-slate-400">{{ $t('mcp.consent.clientNotice') }}</p>

        <p v-if="errorMessage" class="rounded-md bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-300">
          {{ errorMessage }}
        </p>

        <div class="flex gap-3">
          <button
            type="button"
            :disabled="submitting"
            class="flex-1 rounded-md border border-gray-300 px-3 py-2 text-sm font-medium text-gray-700 hover:bg-gray-50 disabled:opacity-60 dark:border-slate-700 dark:text-slate-200 dark:hover:bg-slate-800"
            @click="decide(false)"
          >
            {{ $t('mcp.consent.deny') }}
          </button>
          <button
            type="button"
            :disabled="submitting"
            class="flex-1 rounded-md bg-emerald-600 px-3 py-2 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
            @click="decide(true)"
          >
            {{ $t('mcp.consent.approve') }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
