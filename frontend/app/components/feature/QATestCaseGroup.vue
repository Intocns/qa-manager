<script setup lang="ts">
import { ListChecks } from '@lucide/vue'
import StatusBadge from '~/components/base/StatusBadge.vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import { formatDate } from '~/utils/format'
import type { QaItem } from '~/types/api'

/** 런에서 FAIL 로 만든 QA 의 원본 TC 와, 같은 TC 에서 나온 QA 묶음. */
const props = defineProps<{ item: QaItem }>()

const qaApi = useQa()
const siblings = ref<QaItem[]>([])

watch(
  () => props.item.testCase?.id,
  async (caseId) => {
    siblings.value = []
    if (caseId == null) return
    try {
      siblings.value = await qaApi.list({ testCaseId: caseId })
    } catch {
      siblings.value = [] // 묶음은 보조 정보 — 실패해도 상세는 그대로 보인다
    }
  },
  { immediate: true },
)
</script>

<template>
  <section v-if="item.testCase" class="rounded-xl border border-slate-200 bg-white p-4 md:p-5 dark:border-slate-800 dark:bg-slate-900">
    <div class="mb-3 flex items-center gap-2 text-xs">
      <ListChecks class="h-3.5 w-3.5 shrink-0 text-slate-400 dark:text-slate-500" />
      <span class="shrink-0 font-semibold text-slate-700 dark:text-slate-200">{{ $t('qa.testCaseGroup.title') }}</span>
      <span class="min-w-0 truncate text-slate-500 dark:text-slate-400">
        <span v-if="item.testCase.code" class="mr-1 tabular-nums">{{ item.testCase.code }}</span>{{ item.testCase.title }}
      </span>
      <span class="ml-auto shrink-0 tabular-nums text-slate-400 dark:text-slate-500">{{ $t('qa.testCaseGroup.count', { n: siblings.length }) }}</span>
    </div>
    <ul class="divide-y divide-slate-100 dark:divide-slate-800">
      <li v-for="q in siblings" :key="q.id">
        <NuxtLink
          :to="`/qa/${q.id}`"
          :class="[
            'flex items-center gap-2 rounded-md px-2 py-1.5 text-xs',
            q.id === item.id ? 'bg-emerald-50 dark:bg-emerald-500/10' : 'hover:bg-slate-50 dark:hover:bg-slate-800/60',
          ]"
        >
          <span class="shrink-0 tabular-nums text-slate-400 dark:text-slate-500">#{{ q.id }}</span>
          <span class="min-w-0 flex-1 truncate text-slate-700 dark:text-slate-200">{{ q.title }}</span>
          <StatusBadge :status="q.status" />
          <PriorityBadge :priority="q.priority" />
          <span v-if="q.createdAt" class="shrink-0 text-2xs tabular-nums text-slate-400 dark:text-slate-500">{{ formatDate(q.createdAt) }}</span>
        </NuxtLink>
      </li>
    </ul>
  </section>
</template>
