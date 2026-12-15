<script setup lang="ts">
import { ArrowLeft } from '@lucide/vue'

/** 만들기·수정 페이지의 공통 틀 — 뒤로·제목, 불러오는 중·실패, 화면 아래에 붙는 취소·저장 버튼 */
defineProps<{
  title: string
  subtitle?: string
  loading?: boolean
  /** 화면을 열 수 없는 오류 — 폼 대신 보인다 */
  loadError?: string | null
  /** 저장 실패 — 버튼 위에 보인다 */
  error?: string | null
  submitting?: boolean
  disabled?: boolean
  /** 저장 버튼 문구 — 기본은 '생성' */
  submitLabel?: string
  submittingLabel?: string
}>()
const emit = defineEmits<{ submit: []; back: [] }>()
</script>

<template>
  <!-- 내용이 짧아도 버튼 줄이 화면 맨 아래에 오도록 본문 높이를 채운다 -->
  <section class="flex flex-1 flex-col">
    <button
      type="button"
      class="inline-flex items-center gap-1 self-start text-xs text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100"
      @click="emit('back')"
    >
      <ArrowLeft class="h-3.5 w-3.5" /> {{ $t('common.form.back') }}
    </button>
    <h1 class="mt-2 text-lg font-bold text-slate-800 dark:text-slate-100">{{ title }}</h1>
    <p v-if="subtitle" class="mt-0.5 truncate text-xs text-slate-400 dark:text-slate-500">{{ subtitle }}</p>

    <div v-if="loading" class="mt-4 animate-pulse space-y-4">
      <div v-for="h in ['h-24', 'h-40', 'h-96']" :key="h" :class="['rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900', h]" />
    </div>
    <div v-else-if="loadError" class="mt-4 rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ loadError }}</div>

    <form v-else class="mt-4 flex flex-1 flex-col gap-4" @submit.prevent="emit('submit')">
      <slot />

      <!-- 긴 내용에서도 바로 만들 수 있게 화면 아래에 붙여 둔다. 음수 여백은 default 레이아웃(meta.wide)의 좌우 여백을 상쇄한다 -->
      <div class="sticky bottom-0 z-10 -mx-4 -mb-6 mt-auto border-t border-slate-200 bg-white px-4 py-3 dark:border-slate-800 dark:bg-slate-900 md:-mx-6 md:px-6 xl:-mx-20 xl:px-20">
        <p v-if="error" role="alert" class="mb-2 rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>
        <div class="flex items-center justify-end gap-2">
          <slot name="summary" />
          <button
            type="button"
            class="rounded-md border border-slate-200 px-4 py-2 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
            @click="emit('back')"
          >{{ $t('common.actions.cancel') }}</button>
          <button
            type="submit"
            :disabled="submitting || disabled"
            class="rounded-md bg-emerald-600 px-4 py-2 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
          >{{ submitting ? (submittingLabel ?? $t('common.form.creating')) : (submitLabel ?? $t('common.form.create')) }}</button>
        </div>
      </div>
    </form>
  </section>
</template>
