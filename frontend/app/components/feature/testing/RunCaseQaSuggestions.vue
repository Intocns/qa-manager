<script setup lang="ts">
import { Lightbulb } from '@lucide/vue'
import StatusBadge from '~/components/base/StatusBadge.vue'
import { suggestQaStatus } from '~/utils/qaSuggestion'
import type { QaItem, QaStatus, QaStatusUpper, TestRunCaseResult } from '~/types/api'

/**
 * 실행 항목의 원본 TC 에서 나온 QA 와, 이번 결과에 맞춘 상태 변경 제안.
 * 상태는 사람이 버튼을 눌러야 바뀐다 (QA 의 일반 수정과 같아 이력·알림도 그대로 남는다).
 */
const props = defineProps<{ caseId: number | null; result: TestRunCaseResult; closed: boolean }>()
const emit = defineEmits<{ changed: [qa: QaItem] }>()

const qaApi = useQa()
const { t } = useI18n()
const items = ref<QaItem[]>([])
const savingId = ref<number | null>(null)
const error = ref<string | null>(null)

watch(
  () => props.caseId,
  async (caseId) => {
    items.value = []
    error.value = null
    if (caseId == null) return
    try {
      const list = await qaApi.list({ testCaseId: caseId })
      if (props.caseId === caseId) items.value = list // 그사이 다른 항목을 골랐으면 버린다
    } catch {
      // 보조 정보 — 못 불러오면 칸을 숨긴다
    }
  },
  { immediate: true },
)

async function apply(qa: QaItem, status: QaStatus) {
  if (savingId.value != null) return
  savingId.value = qa.id
  error.value = null
  try {
    const updated = await qaApi.update(qa.id, { status: status.toUpperCase() as QaStatusUpper })
    items.value = items.value.map((q) => (q.id === updated.id ? updated : q))
    emit('changed', updated)
  } catch (e: any) {
    error.value = e?.data?.message ?? t('qa.info.statusChangeFailed')
  } finally {
    savingId.value = null
  }
}
</script>

<template>
  <section v-if="items.length > 0" class="mt-5 border-t border-slate-100 pt-4 dark:border-slate-800">
    <h3 class="text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('testrun.detail.caseQa') }}</h3>
    <ul class="mt-2 space-y-1.5">
      <li v-for="q in items" :key="q.id" class="flex flex-wrap items-center gap-2 text-xs">
        <NuxtLink :to="`/qa/${q.id}`" class="min-w-0 flex-1 truncate text-slate-600 hover:underline dark:text-slate-300">
          <span class="mr-1 tabular-nums text-slate-400 dark:text-slate-500">#{{ q.id }}</span>{{ q.title }}
        </NuxtLink>
        <StatusBadge :status="q.status" />
        <template v-if="!closed && suggestQaStatus(result, q.status)">
          <button
            type="button"
            :disabled="savingId != null"
            :class="[
              'inline-flex shrink-0 items-center gap-1 rounded-md px-2 py-1 font-medium disabled:opacity-50',
              result === 'PASS'
                ? 'bg-emerald-50 text-emerald-700 hover:bg-emerald-100 dark:bg-emerald-500/10 dark:text-emerald-400 dark:hover:bg-emerald-500/20'
                : 'bg-rose-50 text-rose-700 hover:bg-rose-100 dark:bg-rose-500/10 dark:text-rose-400 dark:hover:bg-rose-500/20',
            ]"
            @click="apply(q, suggestQaStatus(result, q.status)!)"
          >
            <Lightbulb class="h-3 w-3" />
            {{ $t('testrun.detail.suggestQaStatus', { status: $t(`common.qaStatus.${suggestQaStatus(result, q.status)}`) }) }}
          </button>
        </template>
      </li>
    </ul>
    <p v-if="error" class="mt-2 text-xs text-rose-600 dark:text-rose-400">{{ error }}</p>
  </section>
</template>
