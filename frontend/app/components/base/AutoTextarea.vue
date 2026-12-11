<script setup lang="ts">
/**
 * 내용에 맞춰 높이가 늘어나는 textarea (field-sizing 미지원 웹뷰 대비).
 * rows/maxlength/placeholder/class/@keydown 등은 attrs 로 그대로 textarea 에 붙는다.
 * - maxRows: 이 줄 수까지만 늘리고, 넘치면 칸 안에서 스크롤
 * - 숨어 있다가(탭·v-show) 보이거나 폭이 바뀌면 다시 잰다
 * - 부모가 DOM 을 직접 다뤄야 하면(캐럿 위치 등) 노출한 el 을 쓴다
 */
const props = defineProps<{ modelValue: string | null | undefined; maxRows?: number }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const el = ref<HTMLTextAreaElement | null>(null)

// height:auto 로 잠깐 접히는 순간 스크롤 영역이 짧아져 스크롤 위치가 위로 튄다 → 위치를 되돌린다.
function fit() {
  const t = el.value
  if (!t || t.scrollHeight === 0) return // 숨은 상태: 보일 때 ResizeObserver 가 다시 부른다
  const scroller = t.closest('.overflow-y-auto')
  const top = scroller?.scrollTop ?? 0
  t.style.height = 'auto'
  const cs = getComputedStyle(t)
  const border = parseFloat(cs.borderTopWidth) + parseFloat(cs.borderBottomWidth)
  const max = props.maxRows
    ? parseFloat(cs.lineHeight) * props.maxRows + parseFloat(cs.paddingTop) + parseFloat(cs.paddingBottom) + border
    : Infinity
  const h = t.scrollHeight + border
  t.style.height = `${Math.min(h, max)}px`
  t.style.overflowY = h > max ? 'auto' : 'hidden'
  if (scroller) scroller.scrollTop = top
}

watch(() => props.modelValue, fit, { flush: 'post' })
onMounted(fit)
// 높이는 우리가 바꾸므로 폭이 바뀔 때만 다시 잰다 (숨김 → 보임도 폭 0 → n)
let lastWidth = -1
useResizeObserver(el, ([entry]) => {
  const w = entry!.contentRect.width
  if (w === lastWidth) return
  lastWidth = w
  fit()
})

defineExpose({ el })
</script>

<template>
  <textarea
    ref="el"
    :value="modelValue ?? ''"
    class="resize-none"
    @input="emit('update:modelValue', ($event.target as HTMLTextAreaElement).value)"
  />
</template>
