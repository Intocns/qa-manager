<script setup lang="ts">
import type { QaPriority, TestCasePriority } from '~/types/api'
import { ArrowDown, Minus, ArrowUp, Flame } from '@lucide/vue'

/** QA 우선순위와 테스트 케이스 중요도(P0~P2) 둘 다 그린다. */
const props = defineProps<{ priority: QaPriority | TestCasePriority }>()

const { t } = useI18n()

const config: Record<QaPriority | TestCasePriority, { cls: string; icon: any }> = {
  low:      { cls: 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300',      icon: ArrowDown },
  medium:   { cls: 'bg-teal-50 text-teal-600 dark:bg-teal-500/10 dark:text-teal-400',        icon: Minus },
  high:     { cls: 'bg-amber-50 text-amber-600 dark:bg-amber-500/10 dark:text-amber-400',    icon: ArrowUp },
  critical: { cls: 'bg-rose-50 text-rose-600 dark:bg-rose-500/10 dark:text-rose-400',        icon: Flame },
  P0:       { cls: 'bg-rose-50 text-rose-600 dark:bg-rose-500/10 dark:text-rose-400',        icon: Flame },
  P1:       { cls: 'bg-teal-50 text-teal-600 dark:bg-teal-500/10 dark:text-teal-400',        icon: Minus },
  P2:       { cls: 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300',      icon: ArrowDown },
}

const view = computed(() => ({ ...config[props.priority], label: t(`common.priority.${props.priority}`) }))
</script>

<template>
  <span :class="['inline-flex items-center gap-1 whitespace-nowrap px-2 py-0.5 rounded-md text-xs font-medium', view.cls]">
    <component :is="view.icon" class="h-3 w-3" />
    {{ view.label }}
  </span>
</template>
