<script setup lang="ts">
import { suiteTitle } from '~/utils/caseRows'
import { PLATFORM_LABELS } from '~/utils/testRunMetrics'
import type { TestTodo } from '~/types/api'

/**
 * 대시보드 「내가 할 테스트」 — 종료되지 않은 런에서 내가 담당자·확인자인 시나리오 중 지금 할 일이 있는 것.
 * 누르면 남은 첫 항목(없으면 시나리오 정보)으로 바로 간다. 할 일이 없으면 아무것도 그리지 않는다.
 */
const VISIBLE = 5

const testing = useTesting()
const { t } = useI18n()
const todos = ref<TestTodo[]>([])
const failed = ref(false)
const expanded = ref(false)
const shown = computed(() => (expanded.value ? todos.value : todos.value.slice(0, VISIBLE)))

onMounted(async () => {
  try {
    todos.value = await testing.myTodos()
  } catch {
    failed.value = true
  }
})

function link(todo: TestTodo) {
  const target = todo.role !== 'REVIEWER' && todo.nextRunCaseId != null
    ? { case: todo.nextRunCaseId }
    : { suite: todo.runSuiteId }
  return { path: `/run/${todo.runId}`, query: { scope: 'mine', ...target } }
}
/** "iOS 3 · Android 2 남음". 플랫폼 구분이 없는 런은 "5개 남음" */
function remainingText(todo: TestTodo) {
  if (todo.remaining.length === 0) return t(todo.status === 'RETEST' ? 'testrun.suite.status.RETEST' : 'dashboard.todos.allDone')
  if (todo.remaining.every((r) => r.platform == null)) {
    return t('dashboard.todos.remainingCount', { n: todo.remaining.reduce((sum, r) => sum + r.count, 0) })
  }
  const items = todo.remaining
    .map((r) => `${r.platform ? PLATFORM_LABELS[r.platform] : t('testrun.platform.common')} ${r.count}`)
    .join(' · ')
  return t('dashboard.todos.remaining', { items })
}
function actionKey(todo: TestTodo) {
  if (todo.role === 'REVIEWER') return 'review'
  return todo.executed > 0 ? 'continue' : 'start'
}
const percent = (todo: TestTodo) => (todo.total > 0 ? Math.round((todo.executed / todo.total) * 100) : 0)
const ROLE_CLS: Record<TestTodo['role'], string> = {
  OWNER_MAIN: 'bg-emerald-50 text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400',
  OWNER_SUB: 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300',
  REVIEWER: 'bg-blue-50 text-blue-600 dark:bg-blue-500/10 dark:text-blue-400',
}
</script>

<template>
  <section v-if="failed || todos.length > 0" class="mb-6">
    <h2 class="mb-3 text-sm font-semibold text-slate-700 dark:text-slate-200">
      {{ $t('dashboard.todos.title') }}
      <span v-if="!failed" class="ml-1 tabular-nums text-emerald-600 dark:text-emerald-400">{{ todos.length }}</span>
    </h2>
    <p v-if="failed" class="rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ $t('dashboard.todos.loadFailed') }}</p>
    <div v-else class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
      <ul class="divide-y divide-slate-100 dark:divide-slate-800">
        <li v-for="todo in shown" :key="todo.runSuiteId">
          <NuxtLink
            :to="link(todo)"
            class="group flex flex-col gap-2 px-4 py-3 transition-colors hover:bg-slate-50 dark:hover:bg-slate-800/60 md:flex-row md:items-center md:gap-4"
          >
            <span class="flex min-w-0 items-center gap-3 md:flex-1">
              <span :class="['w-16 shrink-0 whitespace-nowrap rounded-full py-0.5 text-center text-2xs font-medium', ROLE_CLS[todo.role]]">{{ $t(`dashboard.todos.role.${todo.role}`) }}</span>
              <span class="min-w-0">
                <span class="block truncate text-sm font-medium text-slate-800 dark:text-slate-100">{{ suiteTitle({ name: todo.suiteName, branchLabel: todo.branchLabel }) }}</span>
                <span class="block truncate text-xs text-slate-500 dark:text-slate-400">{{ todo.projectName }} · {{ todo.runName }}</span>
              </span>
            </span>
            <span class="flex items-center gap-4">
              <span class="min-w-0 flex-1 md:w-64 md:flex-none">
                <span class="flex items-baseline justify-between gap-2 text-xs">
                  <span class="truncate text-slate-600 dark:text-slate-300">{{ remainingText(todo) }}</span>
                  <span v-if="todo.fail > 0" class="shrink-0 font-medium text-rose-600 dark:text-rose-400">{{ $t('dashboard.todos.fail', { n: todo.fail }) }}</span>
                </span>
                <span class="mt-1 flex items-center gap-2">
                  <span class="h-1.5 flex-1 overflow-hidden rounded-full bg-slate-100 dark:bg-slate-800">
                    <span class="block h-full rounded-full bg-emerald-500 dark:bg-emerald-400" :style="{ width: percent(todo) + '%' }" />
                  </span>
                  <span class="shrink-0 text-2xs tabular-nums text-slate-500 dark:text-slate-400">{{ todo.executed }}/{{ todo.total }}</span>
                </span>
              </span>
              <span class="w-28 shrink-0 whitespace-nowrap rounded-md border border-slate-200 px-2 py-1.5 text-center text-xs font-medium text-slate-700 group-hover:border-emerald-500 group-hover:text-emerald-700 dark:border-slate-700 dark:text-slate-200 dark:group-hover:border-emerald-400 dark:group-hover:text-emerald-400">{{ $t(`dashboard.todos.${actionKey(todo)}`) }}</span>
            </span>
          </NuxtLink>
        </li>
      </ul>
      <button
        v-if="!expanded && todos.length > VISIBLE"
        type="button"
        class="w-full border-t border-slate-100 py-2 text-xs font-medium text-slate-500 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-400 dark:hover:bg-slate-800/60"
        @click="expanded = true"
      >{{ $t('dashboard.todos.more', { n: todos.length - VISIBLE }) }}</button>
    </div>
  </section>
</template>
