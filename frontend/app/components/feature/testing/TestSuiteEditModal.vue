<script setup lang="ts">
import AppDialog from '~/components/base/AppDialog.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import AutoTextarea from '~/components/base/AutoTextarea.vue'
import { useSelectOptions } from '~/composables/useSelectOptions'
import type { TestCasePriority, TestPlatform, TestSuite } from '~/types/api'

/** 스위트(= 통합테스트 시나리오) 만들기·편집. suite 가 null 이면 새로 만든다. 이름 외 양식 필드는 모두 선택. */
const props = defineProps<{ open: boolean; suite: TestSuite | null; projectId: number }>()
const emit = defineEmits<{ close: []; saved: [suite: TestSuite] }>()

const testing = useTesting()
const { t } = useI18n()

const PLATFORMS: { value: TestPlatform; label: string }[] = [
  { value: 'IOS', label: 'iOS' },
  { value: 'ANDROID', label: 'Android' },
  { value: 'PC', label: 'PC' },
]

const { testPriority } = useSelectOptions()
/** TC 와 같은 P0/P1/P2 + 미지정 */
const priorityOptions = computed<{ value: TestCasePriority | ''; label: string }[]>(() => [
  { value: '', label: t('testcase.suite.priorityNone') },
  ...testPriority.value,
])

const form = reactive({
  name: '',
  code: '',
  category: '',
  categoryMid: '',
  screenId: '',
  requirementId: '',
  priority: '' as TestCasePriority | '',
  precondition: '',
  expectedResult: '',
  platforms: [] as TestPlatform[],
})
const submitting = ref(false)
const error = ref<string | null>(null)

watch(() => props.open, (v) => {
  if (!v) return
  const s: Partial<TestSuite> = props.suite ?? {}
  error.value = null
  Object.assign(form, {
    name: s.name ?? '',
    code: s.code ?? '',
    category: s.category ?? '',
    categoryMid: s.categoryMid ?? '',
    screenId: s.screenId ?? '',
    requirementId: s.requirementId ?? '',
    priority: s.priority ?? '',
    precondition: s.precondition ?? '',
    expectedResult: s.expectedResult ?? '',
    platforms: [...(s.platforms ?? [])],
  })
})

async function onSubmit() {
  if (form.name.trim() === '') return
  submitting.value = true
  error.value = null
  try {
    // 빈 문자열은 서버에서 지움(만들 때는 비움)으로 처리된다.
    const body = { ...form, name: form.name.trim() }
    const saved = props.suite
      ? await testing.updateSuite(props.suite.id, body)
      : await testing.createSuite(props.projectId, { ...body, priority: body.priority || null })
    emit('saved', saved)
    emit('close')
  } catch (e: any) {
    error.value = e?.data?.message ?? t('testcase.modal.saveFailed')
  } finally {
    submitting.value = false
  }
}

const inputCls = 'mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-emerald-500 focus:outline-none focus:ring-1 focus:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500'
const labelCls = 'block text-xs font-medium text-slate-600 dark:text-slate-300'
</script>

<template>
  <AppDialog :open="open" :title="$t(suite ? 'testcase.suite.editTitle' : 'testcase.suite.createTitle')" max-width="max-w-xl" @close="emit('close')">
    <form id="test-suite-form" class="space-y-4" @submit.prevent="onSubmit">
      <div class="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <label class="block sm:col-span-1">
          <span :class="labelCls">{{ $t('testcase.suite.codeLabel') }}</span>
          <input v-model="form.code" type="text" maxlength="50" :placeholder="$t('testcase.suite.codePlaceholder')" :class="inputCls" />
        </label>
        <label class="block sm:col-span-2">
          <span :class="labelCls">{{ $t('testcase.suite.nameLabel') }}</span>
          <input v-model="form.name" type="text" required maxlength="100" :class="inputCls" />
        </label>
      </div>

      <div class="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <label class="block">
          <span :class="labelCls">{{ $t('testcase.suite.categoryLabel') }}</span>
          <input v-model="form.category" type="text" maxlength="100" :class="inputCls" />
        </label>
        <label class="block">
          <span :class="labelCls">{{ $t('testcase.fields.categoryMid') }}</span>
          <input v-model="form.categoryMid" type="text" maxlength="100" :class="inputCls" />
        </label>
        <label class="block">
          <span :class="labelCls">{{ $t('testcase.fields.screenId') }}</span>
          <input v-model="form.screenId" type="text" maxlength="100" :class="inputCls" />
        </label>
        <label class="block">
          <span :class="labelCls">{{ $t('testcase.fields.requirementId') }}</span>
          <input v-model="form.requirementId" type="text" maxlength="100" :class="inputCls" />
        </label>
      </div>

      <div class="block">
        <span :class="labelCls">{{ $t('testcase.suite.priorityLabel') }}</span>
        <AppSelect v-model="form.priority" size="md" class="mt-1 w-40" :options="priorityOptions" />
      </div>

      <label class="block">
        <span :class="labelCls">{{ $t('testcase.suite.preconditionLabel') }}</span>
        <AutoTextarea v-model="form.precondition" :max-rows="10" rows="2" maxlength="2000" :class="inputCls" />
        <span class="mt-1 block text-xs text-slate-400 dark:text-slate-500">{{ $t('testcase.suite.preconditionHint') }}</span>
      </label>

      <label class="block">
        <span :class="labelCls">{{ $t('testcase.suite.expectedResultLabel') }}</span>
        <AutoTextarea v-model="form.expectedResult" :max-rows="10" rows="2" maxlength="2000" :class="inputCls" />
      </label>

      <fieldset>
        <legend :class="labelCls">{{ $t('testcase.suite.platformsLabel') }}</legend>
        <div class="mt-1.5 flex flex-wrap gap-4">
          <label v-for="p in PLATFORMS" :key="p.value" class="flex cursor-pointer items-center gap-1.5 text-sm text-slate-700 dark:text-slate-200">
            <input v-model="form.platforms" type="checkbox" :value="p.value" class="h-3.5 w-3.5 accent-emerald-600" />
            {{ p.label }}
          </label>
        </div>
        <p class="mt-1 text-xs text-slate-400 dark:text-slate-500">{{ $t('testcase.suite.platformsHint') }}</p>
      </fieldset>

      <p v-if="error" class="rounded bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-500/10 dark:text-red-400">{{ error }}</p>
    </form>

    <template #footer>
      <button
        type="button"
        class="rounded-md border border-slate-200 px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-50 dark:border-slate-800 dark:text-slate-300 dark:hover:bg-slate-800/60"
        @click="emit('close')"
      >{{ $t('common.actions.cancel') }}</button>
      <button
        type="submit"
        form="test-suite-form"
        :disabled="submitting"
        class="rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-60"
      >{{ submitting ? $t('common.state.saving') : $t('common.actions.save') }}</button>
    </template>
  </AppDialog>
</template>
