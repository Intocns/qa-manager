<script setup lang="ts">
import type { TestRunCaseResult } from '~/types/api'

/** 테스트 실행 결과 배지 (런 화면 결과 색과 같은 계열) */
const props = defineProps<{ result: TestRunCaseResult }>()

const CLS: Record<TestRunCaseResult, string> = {
  PASS: 'bg-emerald-50 text-emerald-600 dark:bg-emerald-500/10 dark:text-emerald-400',
  FAIL: 'bg-rose-50 text-rose-600 dark:bg-rose-500/10 dark:text-rose-400',
  BLOCKED: 'bg-amber-50 text-amber-600 dark:bg-amber-500/10 dark:text-amber-400',
  SKIP: 'bg-slate-100 text-slate-500 dark:bg-slate-800 dark:text-slate-400',
  NT: 'bg-orange-50 text-orange-700 dark:bg-orange-500/10 dark:text-orange-400',
  NA: 'bg-violet-50 text-violet-600 dark:bg-violet-500/10 dark:text-violet-400',
  PENDING: 'bg-slate-100 text-slate-400 dark:bg-slate-800 dark:text-slate-500',
}
const { t } = useI18n()
// NT·NA 는 라벨이 길어 코드 그대로 보인다
const label = computed(() => (props.result === 'NT' || props.result === 'NA'
  ? props.result
  : t(`testrun.result.${props.result.toLowerCase()}`)))
</script>

<template>
  <span :class="['inline-flex items-center whitespace-nowrap rounded-md px-1.5 py-0.5 text-xs font-medium', CLS[result]]">{{ label }}</span>
</template>
