<script setup lang="ts">
import { EditorContent, useEditor } from '@tiptap/vue-3'
import { richTextExtensions } from '~/utils/richText'

/** Markdown 을 읽기 전용으로 보여 준다. 길면 접어 두고 '더보기/접기' 를 노출한다. */
const props = defineProps<{
  text: string
  /** 접지 않고 전부 보인다 */
  full?: boolean
  /** `#123` 을 QA 링크로 보인다 */
  qaRefs?: boolean
}>()

const editor = useEditor({
  editable: false,
  extensions: richTextExtensions({ editable: false, qaRefs: props.qaRefs }),
  content: props.text,
  contentType: 'markdown',
})

const el = ref<HTMLDivElement | null>(null)
const expanded = ref(false)
const open = computed(() => props.full || expanded.value)
const overflowing = ref(false)

function measure() {
  const node = el.value
  if (!node || open.value) return // 펼친 상태에선 측정 무의미
  overflowing.value = node.scrollHeight - node.clientHeight > 1
}

// 본문은 마운트 뒤에 그려지고 이미지도 늦게 뜬다 — 내용·폭이 바뀔 때마다 다시 잰다
const inner = ref<HTMLDivElement | null>(null)
useResizeObserver(inner, measure)

watch(() => props.text, (v) => {
  expanded.value = false
  editor.value?.commands.setContent(v, { contentType: 'markdown', emitUpdate: false })
  nextTick(measure)
})

/** 데스크톱 앱(웹뷰)은 새 창 요청을 무시하므로 QA 링크를 같은 창에서 연다 */
const desktop = useDesktop()
function onClick(e: MouseEvent) {
  const link = (e.target as HTMLElement).closest<HTMLAnchorElement>('a.qa-ref')
  if (!link || !desktop.isDesktop.value) return
  e.preventDefault()
  void navigateTo(link.getAttribute('href')!)
}
</script>

<template>
  <div>
    <div ref="el" :class="[!open && 'max-h-32 overflow-hidden', overflowing && !open && 'rich-text-fade']" @click="onClick">
      <div ref="inner">
        <EditorContent :editor="editor" :class="['rich-text text-sm', full ? 'text-slate-700 dark:text-slate-200' : 'text-slate-600 dark:text-slate-300']" />
      </div>
    </div>
    <button
      v-if="!full && (overflowing || expanded)"
      type="button"
      class="mt-1 text-xs font-medium text-emerald-600 hover:text-emerald-700 dark:text-emerald-400 dark:hover:text-emerald-300"
      @click="expanded = !expanded"
    >
      {{ expanded ? $t('qa.expandable.less') : $t('qa.expandable.more') }}
    </button>
  </div>
</template>
