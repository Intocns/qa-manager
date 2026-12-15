<script setup lang="ts">
import {
  Bold, Code, Heading2, Heading3, Italic, Link2, List, ListChecks, ListOrdered, Quote, Redo2, SquareCode, Strikethrough, Undo2,
} from '@lucide/vue'
import { Placeholder } from '@tiptap/extensions'
import { EditorContent, useEditor } from '@tiptap/vue-3'
import QaTagMenu from '~/components/base/QaTagMenu.vue'
import type { QaItem } from '~/types/api'
import { richTextExtensions } from '~/utils/richText'

/** Markdown 을 주고받는 리치 텍스트 편집기. 사용자가 고쳤을 때만 값을 내보낸다. */
const props = defineProps<{
  modelValue: string
  /** 저장되는 Markdown 기준 최대 글자 수 */
  maxLength?: number
  placeholder?: string
  /** 화면에 보이는 라벨 요소의 id */
  labelledby?: string
  /** 안쪽 스크롤 없이 내용만큼 늘어난다 (전체 페이지용). 도구 모음은 화면 위에 붙는다. */
  grow?: boolean
  /** `#` 으로 QA 태그 자동완성을 띄우고 `#123` 을 강조한다 */
  qaTags?: boolean
  /** 태그 후보 (없으면 처음 쓸 때 불러온다) · 후보에서 뺄 QA */
  qaItems?: QaItem[]
  excludeQaId?: number
}>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const { t } = useI18n()
const root = ref<HTMLElement | null>(null)
const tagMenu = ref<InstanceType<typeof QaTagMenu> | null>(null)

const editor = useEditor({
  extensions: [
    ...richTextExtensions({ editable: true, qaRefs: props.qaTags }),
    Placeholder.configure({ placeholder: () => props.placeholder ?? '' }),
  ],
  content: props.modelValue,
  contentType: 'markdown',
  editorProps: {
    attributes: {
      class: `rich-text px-3 py-2.5 focus:outline-none ${props.grow ? 'min-h-80' : 'min-h-48'}`,
      role: 'textbox',
      'aria-multiline': 'true',
      ...(props.labelledby ? { 'aria-labelledby': props.labelledby } : {}),
    },
    handleKeyDown: (_view, e) => tagMenu.value?.onKeydown(e) ?? false,
  },
  onUpdate: ({ editor }) => emit('update:modelValue', current(editor)),
})

function current(e: { isEmpty: boolean; getMarkdown: () => string }) {
  return e.isEmpty ? '' : e.getMarkdown().trim()
}

// 바깥에서 값을 바꾼 경우(폼 초기화)만 다시 채운다
watch(() => props.modelValue, (v) => {
  const e = editor.value
  if (!e || v === current(e)) return
  e.commands.setContent(v, { contentType: 'markdown', emitUpdate: false })
})

const overLimit = computed(() => props.maxLength != null && props.modelValue.length > props.maxLength)

const tools = computed(() => {
  const e = editor.value
  if (!e) return []
  const c = () => e.chain().focus()
  const k = (name: string) => t(`common.editor.${name}`)
  return [
    [
      { key: 'h2', label: k('heading'), icon: Heading2, active: e.isActive('heading', { level: 2 }), run: () => c().toggleHeading({ level: 2 }).run() },
      { key: 'h3', label: k('subheading'), icon: Heading3, active: e.isActive('heading', { level: 3 }), run: () => c().toggleHeading({ level: 3 }).run() },
    ],
    [
      { key: 'bold', label: k('bold'), icon: Bold, active: e.isActive('bold'), run: () => c().toggleBold().run() },
      { key: 'italic', label: k('italic'), icon: Italic, active: e.isActive('italic'), run: () => c().toggleItalic().run() },
      { key: 'strike', label: k('strike'), icon: Strikethrough, active: e.isActive('strike'), run: () => c().toggleStrike().run() },
      { key: 'code', label: k('code'), icon: Code, active: e.isActive('code'), run: () => c().toggleCode().run() },
      { key: 'link', label: k('link'), icon: Link2, active: linkOpen.value || e.isActive('link'), run: toggleLink },
    ],
    [
      { key: 'ul', label: k('bulletList'), icon: List, active: e.isActive('bulletList'), run: () => c().toggleBulletList().run() },
      { key: 'ol', label: k('orderedList'), icon: ListOrdered, active: e.isActive('orderedList'), run: () => c().toggleOrderedList().run() },
      { key: 'task', label: k('taskList'), icon: ListChecks, active: e.isActive('taskList'), run: () => c().toggleTaskList().run() },
      { key: 'quote', label: k('quote'), icon: Quote, active: e.isActive('blockquote'), run: () => c().toggleBlockquote().run() },
      { key: 'codeBlock', label: k('codeBlock'), icon: SquareCode, active: e.isActive('codeBlock'), run: () => c().toggleCodeBlock().run() },
    ],
    [
      { key: 'undo', label: k('undo'), icon: Undo2, active: false, disabled: !e.can().undo(), run: () => c().undo().run() },
      { key: 'redo', label: k('redo'), icon: Redo2, active: false, disabled: !e.can().redo(), run: () => c().redo().run() },
    ],
  ] as { key: string; label: string; icon: typeof Bold; active: boolean; disabled?: boolean; run: () => void }[][]
})

/* ─── 링크 입력 줄 ─── */
const linkOpen = ref(false)
const linkUrl = ref('')
const linkInvalid = ref(false)
const linkInput = ref<HTMLInputElement | null>(null)

function toggleLink() {
  if (linkOpen.value) return closeLink()
  linkUrl.value = editor.value?.getAttributes('link').href ?? ''
  linkInvalid.value = false
  linkOpen.value = true
  nextTick(() => linkInput.value?.focus())
}
function closeLink() {
  linkOpen.value = false
  editor.value?.commands.focus()
}
function applyLink() {
  const e = editor.value
  if (!e) return
  const raw = linkUrl.value.trim()
  if (!raw) {
    e.chain().focus().extendMarkRange('link').unsetLink().run()
    return closeLink()
  }
  const href = /^(https?:\/\/|mailto:|\/)/i.test(raw) ? raw : `https://${raw}`
  if (!URL.canParse(href, 'https://localhost')) {
    linkInvalid.value = true
    return
  }
  // 선택한 글자가 없고 기존 링크 위도 아니면 주소 자체를 넣는다
  if (e.state.selection.empty && !e.isActive('link')) {
    e.chain().focus().insertContent({ type: 'text', text: raw, marks: [{ type: 'link', attrs: { href } }] }).run()
  } else {
    e.chain().focus().extendMarkRange('link').setLink({ href }).run()
  }
  closeLink()
}
</script>

<template>
  <div ref="root" class="relative">
    <div class="overflow-clip rounded-md border border-slate-300 focus-within:border-emerald-500 focus-within:ring-1 focus-within:ring-emerald-500 dark:border-slate-700 dark:bg-slate-900">
      <div role="toolbar" :aria-label="$t('common.editor.toolbar')" :class="['flex flex-wrap items-center gap-y-1 border-b border-slate-200 bg-slate-50 px-1.5 py-1 dark:border-slate-800 dark:bg-slate-800', grow && 'sticky top-header z-10 md:top-0']">
        <div
          v-for="(group, gi) in tools"
          :key="gi"
          :class="['flex items-center gap-0.5', gi > 0 && 'ml-1.5 border-l border-slate-200 pl-1.5 dark:border-slate-700']"
        >
          <button
            v-for="tool in group"
            :key="tool.key"
            type="button"
            :title="tool.label"
            :aria-label="tool.label"
            :aria-pressed="tool.active"
            :disabled="tool.disabled"
            :class="[
              'inline-flex h-7 w-7 items-center justify-center rounded disabled:opacity-40',
              tool.active
                ? 'bg-emerald-100 text-emerald-700 dark:bg-emerald-500/20 dark:text-emerald-400'
                : 'text-slate-500 hover:bg-slate-200/70 hover:text-slate-800 dark:text-slate-400 dark:hover:bg-slate-700',
            ]"
            @mousedown.prevent
            @click="tool.run()"
          >
            <component :is="tool.icon" class="h-4 w-4" />
          </button>
        </div>
      </div>

      <div v-if="linkOpen" class="flex items-center gap-2 border-b border-slate-200 px-2 py-1.5 dark:border-slate-800">
        <input
          ref="linkInput"
          v-model="linkUrl"
          type="text"
          inputmode="url"
          placeholder="https://"
          :aria-label="$t('common.editor.linkUrl')"
          :aria-invalid="linkInvalid"
          :class="[
            'min-w-0 flex-1 rounded border px-2 py-1 text-xs focus:outline-none dark:bg-slate-900 dark:text-slate-100 dark:placeholder-slate-500',
            linkInvalid ? 'border-red-400' : 'border-slate-300 focus:border-emerald-500 dark:border-slate-700',
          ]"
          @input="linkInvalid = false"
          @keydown.enter.prevent="applyLink"
          @keydown.esc.stop.prevent="closeLink"
        />
        <button type="button" class="rounded bg-emerald-600 px-2.5 py-1 text-xs font-medium text-white hover:bg-emerald-700" @click="applyLink">{{ $t('common.actions.confirm') }}</button>
        <button type="button" class="rounded px-2 py-1 text-xs text-slate-500 hover:bg-slate-100 dark:text-slate-400 dark:hover:bg-slate-800" @click="closeLink">{{ $t('common.actions.cancel') }}</button>
      </div>

      <EditorContent :editor="editor" :class="['text-sm text-slate-700 dark:text-slate-200', !grow && 'max-h-80 min-h-48 overflow-y-auto']" />

      <p
        v-if="maxLength != null"
        :class="['border-t border-slate-100 px-3 py-1 text-right text-2xs tabular-nums dark:border-slate-800', overLimit ? 'text-red-600 dark:text-red-400' : 'text-slate-400 dark:text-slate-500']"
      >
        {{ overLimit ? $t('common.editor.overLimit', { n: modelValue.length, max: maxLength }) : `${modelValue.length} / ${maxLength}` }}
      </p>
    </div>
    <QaTagMenu v-if="qaTags && editor" ref="tagMenu" :editor="editor" :anchor="root" :items="qaItems" :exclude-id="excludeQaId" />
  </div>
</template>
