<script setup lang="ts">
/**
 * 호버·포커스하면 바로 뜨는 툴팁. 감싼 요소 위쪽 가운데에 뜬다.
 * body 로 띄워서 overflow 가 걸린 표·스크롤 영역 안에서도 잘리지 않는다.
 *
 *   <AppTooltip :text="$t('...')"><TriangleAlert class="h-4 w-4" /></AppTooltip>
 */
defineProps<{ text: string }>()

const anchor = ref<HTMLElement | null>(null)
const pos = ref<{ left: number; top: number } | null>(null)

function show() {
  const r = anchor.value?.getBoundingClientRect()
  if (r) pos.value = { left: r.left + r.width / 2, top: r.top }
}
function hide() {
  pos.value = null
}
</script>

<template>
  <span
    ref="anchor"
    class="inline-flex"
    :aria-label="text"
    tabindex="0"
    @mouseenter="show"
    @mouseleave="hide"
    @focus="show"
    @blur="hide"
  >
    <slot />
    <Teleport to="body">
      <span
        v-if="pos"
        role="tooltip"
        class="pointer-events-none fixed z-[100] -translate-x-1/2 -translate-y-full whitespace-nowrap rounded-md bg-slate-800 px-2 py-1 text-xs text-white shadow-lg dark:bg-slate-700"
        :style="{ left: `${pos.left}px`, top: `${pos.top - 6}px` }"
      >{{ text }}</span>
    </Teleport>
  </span>
</template>
