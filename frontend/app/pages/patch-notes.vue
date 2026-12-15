<script setup lang="ts">
import { Pencil, Plus, Trash2 } from '@lucide/vue'
import RichTextView from '~/components/base/RichTextView.vue'
import PatchNoteModal from '~/components/feature/PatchNoteModal.vue'
import { formatDate } from '~/utils/format'
import type { BuildInfo, PatchNote } from '~/types/api'

/** 패치노트 — 모두 읽고, 관리자만 작성·수정·삭제한다. 화면을 열면 사이드바의 새 글 점이 지워진다. */
const patchNotes = usePatchNotes()
const auth = useAuthStore()
const { t } = useI18n()
const { confirmDialog, alertDialog } = useAppDialog()
useHead({ title: computed(() => t('shell.patchNotes.title')) })

const isAdmin = computed(() => auth.user?.accountRole === 'ADMIN')
const notes = ref<PatchNote[]>([])
const build = ref<BuildInfo | null>(null)
const loading = ref(true)
const error = ref<string | null>(null)

async function load() {
  loading.value = true
  error.value = null
  try {
    notes.value = await patchNotes.list()
    patchNotes.markSeen()
  } catch {
    error.value = t('shell.patchNotes.loadFailed')
  } finally {
    loading.value = false
  }
}
onMounted(() => {
  load()
  patchNotes.build().then((b) => { build.value = b ?? null }).catch(() => {})
})

const modalOpen = ref(false)
const editing = ref<PatchNote | null>(null)
function openModal(note: PatchNote | null) {
  editing.value = note
  modalOpen.value = true
}

async function onDelete(note: PatchNote) {
  if (!(await confirmDialog({ message: t('shell.patchNotes.deleteConfirm'), title: note.title, danger: true }))) return
  try {
    await patchNotes.remove(note.id)
    await load()
  } catch (e: any) {
    await alertDialog({ message: e?.data?.message ?? t('shell.patchNotes.deleteFailed') })
  }
}

const iconBtn = 'flex h-7 w-7 items-center justify-center rounded text-slate-400 hover:bg-slate-100 hover:text-slate-700 dark:text-slate-500 dark:hover:bg-slate-800 dark:hover:text-slate-200'
</script>

<template>
  <section>
    <header class="mb-5 flex items-start justify-between gap-4">
      <div>
        <h1 class="text-xl font-bold text-slate-800 md:text-2xl dark:text-slate-100">{{ $t('shell.patchNotes.title') }}</h1>
        <p class="mt-1 text-sm text-slate-500 dark:text-slate-400">{{ $t('shell.patchNotes.subtitle') }}</p>
      </div>
      <button
        v-if="isAdmin"
        type="button"
        class="inline-flex shrink-0 items-center gap-1.5 rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700"
        @click="openModal(null)"
      >
        <Plus class="h-4 w-4" /> {{ $t('shell.patchNotes.new') }}
      </button>
    </header>

    <p v-if="error" class="rounded-lg bg-red-50 px-4 py-3 text-sm text-red-700 dark:bg-red-500/10 dark:text-red-300">{{ error }}</p>
    <p v-else-if="!loading && notes.length === 0" class="rounded-xl border border-dashed border-slate-200 px-4 py-10 text-center text-sm text-slate-400 dark:border-slate-800 dark:text-slate-500">
      {{ $t('shell.patchNotes.empty') }}
    </p>

    <ol class="space-y-3">
      <li
        v-for="note in notes"
        :key="note.id"
        class="rounded-xl border border-slate-200 bg-white p-5 dark:border-slate-800 dark:bg-slate-900"
      >
        <div class="flex items-start gap-3">
          <div class="min-w-0 flex-1">
            <div class="flex flex-wrap items-center gap-2 text-xs text-slate-500 dark:text-slate-400">
              <span>{{ formatDate(note.createdAt) }}</span>
              <span
                v-if="note.buildNumber != null"
                class="rounded bg-emerald-50 px-1.5 py-0.5 font-medium text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400"
              >{{ $t('shell.patchNotes.build', { n: note.buildNumber }) }}</span>
            </div>
            <h2 class="mt-1 text-base font-semibold text-slate-800 dark:text-slate-100">{{ note.title }}</h2>
          </div>
          <div v-if="isAdmin" class="flex shrink-0 items-center gap-0.5">
            <button type="button" :class="iconBtn" :aria-label="$t('shell.patchNotes.editTitle')" @click="openModal(note)">
              <Pencil class="h-3.5 w-3.5" />
            </button>
            <button type="button" :class="iconBtn" :aria-label="$t('common.actions.delete')" @click="onDelete(note)">
              <Trash2 class="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
        <RichTextView v-if="note.content" :text="note.content" class="mt-3" />
      </li>
    </ol>

    <PatchNoteModal :open="modalOpen" :note="editing" :current-build="build?.number ?? null" @close="modalOpen = false" @saved="load" />
  </section>
</template>

