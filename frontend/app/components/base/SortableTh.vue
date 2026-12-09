<script setup lang="ts">
import { ArrowDown, ArrowUp, ArrowUpDown } from '@lucide/vue'

/** 눌러서 정렬하는 표 머리글. 정렬 중인 열만 방향 화살표를 진하게 보인다. */
defineProps<{
  label: string
  active: boolean
  dir: 'asc' | 'desc'
}>()
defineEmits<{ sort: [] }>()
</script>

<template>
  <th
    class="whitespace-nowrap px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400"
    :aria-sort="active ? (dir === 'asc' ? 'ascending' : 'descending') : 'none'"
  >
    <button
      type="button"
      :class="[
        'group inline-flex items-center gap-1 rounded hover:text-slate-800 dark:hover:text-slate-100',
        active && 'text-slate-800 dark:text-slate-100',
      ]"
      @click="$emit('sort')"
    >
      {{ label }}
      <ArrowUp v-if="active && dir === 'asc'" class="h-3 w-3" />
      <ArrowDown v-else-if="active" class="h-3 w-3" />
      <ArrowUpDown v-else class="h-3 w-3 opacity-0 transition group-hover:opacity-60 group-focus-visible:opacity-60" />
    </button>
  </th>
</template>
