<script setup lang="ts">
import { Paperclip } from '@lucide/vue'
import StatusBadge from '~/components/base/StatusBadge.vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import { markdownToPlain } from '~/utils/markdownText'
import { formatDateTime } from '~/utils/format'
import type { ProjectUpdate, QaItem } from '~/types/api'

/**
 * QA 목록 행 hover 미리보기. 목록에서는 한두 줄로 잘리는 제목·설명을 열지 않고 훑어볼 수 있게 한다.
 * 마우스를 가로채지 않도록 pointer-events 를 끄고 body 에 띄운다(목록의 overflow 에 잘리지 않게).
 */
const props = defineProps<{
  item: QaItem | null
  anchor: DOMRect | null
  /** 주면 업데이트 버전을 함께 보여 준다 */
  updates?: ProjectUpdate[]
  /** below: 행 아래(공간이 없으면 위), right: 행 오른쪽 (좁은 사이드바 목록용) */
  placement?: 'below' | 'right'
}>()

const WIDTH = 380
/** 위/아래 배치를 고를 때 쓰는 예상 높이 (실제 높이는 내용에 따라 다르다) */
const EST_HEIGHT = 260
const GAP = 6
const MARGIN = 8

const style = computed(() => {
  const a = props.anchor
  if (!a || !import.meta.client) return {}
  const vw = window.innerWidth
  const vh = window.innerHeight
  const clampLeft = (x: number) => `${Math.max(MARGIN, Math.min(x, vw - WIDTH - MARGIN))}px`
  if (props.placement === 'right') {
    return {
      left: clampLeft(a.right + GAP),
      top: `${Math.max(MARGIN, Math.min(a.top, vh - EST_HEIGHT - MARGIN))}px`,
    }
  }
  const left = clampLeft(a.left + 24)
  const below = vh - a.bottom >= EST_HEIGHT || vh - a.bottom >= a.top
  return below ? { left, top: `${a.bottom + GAP}px` } : { left, bottom: `${vh - a.top + GAP}px` }
})

const update = computed(() => props.updates?.find((u) => u.id === props.item?.updateId) ?? null)
const assignees = computed(() =>
  [props.item?.assignee1?.name, props.item?.assignee2?.name].filter(Boolean).join(', '),
)
</script>

<template>
  <Teleport to="body">
    <div
      v-if="item && anchor"
      role="tooltip"
      class="pointer-events-none fixed z-[60] rounded-lg border border-slate-200 bg-white p-3.5 shadow-xl dark:border-slate-700 dark:bg-slate-900"
      :style="{ width: `${WIDTH}px`, ...style }"
    >
      <p class="text-sm font-semibold leading-snug text-slate-800 dark:text-slate-100">
        <span class="mr-1.5 font-normal tabular-nums text-slate-400 dark:text-slate-500">#{{ item.id }}</span>{{ item.title }}
      </p>
      <div class="mt-2 flex flex-wrap items-center gap-1.5">
        <StatusBadge :status="item.status" />
        <PriorityBadge :priority="item.priority" />
        <span v-if="update" class="rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-500 dark:bg-slate-800 dark:text-slate-400">{{ update.version }}</span>
        <span v-if="item.category" class="rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-500 dark:bg-slate-800 dark:text-slate-400">{{ item.category }}</span>
      </div>
      <p
        v-if="item.description"
        class="mt-2.5 line-clamp-[8] whitespace-pre-line break-words text-xs leading-relaxed text-slate-600 dark:text-slate-300"
      >{{ markdownToPlain(item.description) }}</p>
      <p v-else class="mt-2.5 text-xs text-slate-400 dark:text-slate-500">{{ $t('qa.preview.noDescription') }}</p>
      <dl class="mt-3 grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 border-t border-slate-100 pt-2.5 text-xs dark:border-slate-800">
        <dt class="text-slate-400 dark:text-slate-500">{{ $t('common.roles.tester') }}</dt>
        <dd class="truncate text-slate-600 dark:text-slate-300">{{ item.tester?.name ?? $t('qa.common.unassigned') }}</dd>
        <dt class="text-slate-400 dark:text-slate-500">{{ $t('common.roles.assignee') }}</dt>
        <dd class="truncate text-slate-600 dark:text-slate-300">{{ assignees || $t('qa.common.unassigned') }}</dd>
        <dt class="text-slate-400 dark:text-slate-500">{{ $t('qa.list.colUpdatedAt') }}</dt>
        <dd class="tabular-nums text-slate-600 dark:text-slate-300">{{ formatDateTime(item.updatedAt) || '-' }}</dd>
      </dl>
      <p v-if="item.images.length > 0" class="mt-2 flex items-center gap-1 text-xs text-slate-400 dark:text-slate-500">
        <Paperclip class="h-3 w-3" /> {{ $t('qa.preview.attachments', item.images.length) }}
      </p>
    </div>
  </Teleport>
</template>
