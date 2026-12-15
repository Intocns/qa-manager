<script setup lang="ts">
import { Check } from '@lucide/vue'
import type { Editor } from '@tiptap/vue-3'
import type { QaItem } from '~/types/api'

/** 리치 텍스트 편집기에서 `#` 을 치면 커서 옆에 뜨는 QA 태그 자동완성 */
const props = defineProps<{
  editor: Editor
  /** 좌표 기준이 되는, 편집기를 감싼 relative 요소 */
  anchor: HTMLElement | null
  /** 후보 목록. 없으면 처음 `#` 을 칠 때 전체 QA 를 불러온다. */
  items?: QaItem[]
  /** 후보에서 뺄 QA id (자기 자신) */
  excludeId?: number
}>()

const qaApi = useQa()
const lazyItems = ref<QaItem[] | null>(null)
let loading = false
async function ensureItems() {
  if (props.items || lazyItems.value || loading) return
  loading = true
  try {
    lazyItems.value = await qaApi.list()
  } catch {
    lazyItems.value = []
  } finally {
    loading = false
  }
}

const query = ref<string | null>(null)
const index = ref(0)
const position = ref<Record<string, string>>({})
const list = ref<HTMLElement | null>(null)

const matches = computed(() => {
  if (query.value == null) return []
  const q = query.value.toLowerCase()
  return (props.items ?? lazyItems.value ?? [])
    .filter((it) => it.id !== props.excludeId && (q === '' || String(it.id).includes(q) || it.title.toLowerCase().includes(q)))
    .slice(0, 8)
})

const MENU_HEIGHT = 192 // max-h-48
const MENU_WIDTH = 288 // w-72

function close() {
  query.value = null
}

/** 커서 바로 앞의 `#검색어` 를 찾는다. 코드 안에서는 뜨지 않는다. */
function check() {
  const { state, view, isFocused } = props.editor
  const { $from, empty } = state.selection
  if (!isFocused || !empty || $from.parent.type.spec.code || props.editor.isActive('code')) return close()
  const m = /#([^\s#]*)$/.exec($from.parent.textBetween(0, $from.parentOffset, undefined, '￼'))
  if (!m || !props.anchor) return close()
  void ensureItems()
  if (query.value !== m[1]) index.value = 0
  query.value = m[1]!
  const caret = view.coordsAtPos($from.pos - m[0].length)
  const box = props.anchor.getBoundingClientRect()
  const above = window.innerHeight - caret.bottom < MENU_HEIGHT && caret.top > MENU_HEIGHT
  position.value = {
    left: `${Math.max(0, Math.min(caret.left - box.left, box.width - MENU_WIDTH))}px`,
    ...(above ? { bottom: `${box.bottom - caret.top + 4}px` } : { top: `${caret.bottom - box.top + 4}px` }),
  }
}

function insert(item: QaItem) {
  const { from } = props.editor.state.selection
  props.editor.chain().focus()
    .deleteRange({ from: from - (query.value?.length ?? 0) - 1, to: from })
    .insertContent({ type: 'text', text: `#${item.id} ` })
    .run()
  close()
}

/** 편집기의 키 입력을 먼저 받는다. 처리했으면 true */
function onKeydown(e: KeyboardEvent): boolean {
  if (matches.value.length === 0 || e.isComposing) return false
  const last = matches.value.length - 1
  if (e.key === 'ArrowDown') index.value = Math.min(index.value + 1, last)
  else if (e.key === 'ArrowUp') index.value = Math.max(index.value - 1, 0)
  else if (e.key === 'Enter') insert(matches.value[Math.min(index.value, last)]!)
  else if (e.key === 'Escape') {
    e.stopPropagation() // 감싼 창까지 닫히지 않게
    close()
  } else return false
  return true
}
defineExpose({ onKeydown })

watch(index, () => nextTick(() => list.value?.querySelector('[data-active="true"]')?.scrollIntoView({ block: 'nearest' })))

onMounted(() => {
  props.editor.on('transaction', check)
  props.editor.on('blur', close)
})
onBeforeUnmount(() => {
  props.editor.off('transaction', check)
  props.editor.off('blur', close)
})
</script>

<template>
  <ul
    v-if="matches.length > 0"
    ref="list"
    class="absolute z-50 max-h-48 w-72 max-w-full overflow-y-auto rounded-lg border border-slate-200 bg-white shadow-lg dark:border-slate-700 dark:bg-slate-900"
    :style="position"
  >
    <li v-for="(qi, i) in matches" :key="qi.id">
      <button
        type="button"
        tabindex="-1"
        :data-active="i === index"
        :class="['flex w-full items-center gap-2 px-3 py-2 text-left transition-colors hover:bg-slate-50 dark:hover:bg-slate-800/60', i === index ? 'bg-blue-50 dark:bg-blue-500/10' : '']"
        @mousedown.prevent
        @click="insert(qi)"
      >
        <span class="shrink-0 font-mono text-2xs font-medium text-blue-500 dark:text-blue-400">#{{ qi.id }}</span>
        <span class="min-w-0 flex-1 truncate text-sm text-slate-700 dark:text-slate-200">{{ qi.title }}</span>
        <Check v-if="i === index" class="h-3 w-3 text-blue-500 dark:text-blue-400" />
      </button>
    </li>
  </ul>
</template>
