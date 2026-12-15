<script setup lang="ts">
import { Inbox } from '@lucide/vue'
import PriorityBadge from '~/components/base/PriorityBadge.vue'
import AppSelect from '~/components/base/AppSelect.vue'
import SortableTh from '~/components/base/SortableTh.vue'
import QaPreviewCard from '~/components/feature/QaPreviewCard.vue'
import { upperOptions, useSelectOptions } from '~/composables/useSelectOptions'
import { markdownToPlain } from '~/utils/markdownText'
import type { ProjectQaSortKey } from '~/utils/projectQaFilter'
import type { SortDir } from '~/utils/queryState'
import type { ProjectUpdate, QaItem, QaStatusUpper } from '~/types/api'

/** 프로젝트 개요의 '목록' 보기 — 왼쪽에서 고른 업데이트(또는 전체)의 QA 를 한 표로 보여준다. */
const props = defineProps<{
  items: QaItem[]
  updates: ProjectUpdate[]
  sort: ProjectQaSortKey
  dir: SortDir
  /** 조건이 걸려 있으면 빈 화면에 초기화 버튼을 보인다 */
  filtering: boolean
}>()
const emit = defineEmits<{
  sort: [key: ProjectQaSortKey]
  open: [item: QaItem]
  changeQaStatus: [qaId: number, status: QaStatusUpper]
  reset: []
}>()

const { qaStatus } = useSelectOptions()
const qaStatusOptions = computed(() => upperOptions(qaStatus.value))

const preview = useHoverPreview<QaItem>()

const versionById =computed(() => new Map(props.updates.map((u) => [u.id, u.version])))
</script>

<template>
  <div class="overflow-hidden rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
    <div class="overflow-x-auto">
      <table class="w-full text-left">
        <thead>
          <tr class="border-b border-slate-100 bg-slate-50 dark:border-slate-800 dark:bg-slate-800/50">
            <th class="w-full px-5 py-3.5 text-xs font-medium text-slate-500 dark:text-slate-400">{{ $t('qa.fields.title') }}</th>
            <SortableTh :label="$t('qa.fields.update')" :active="sort === 'update'" :dir="dir" @sort="emit('sort', 'update')" />
            <SortableTh :label="$t('qa.fields.status')" :active="sort === 'status'" :dir="dir" @sort="emit('sort', 'status')" />
            <SortableTh :label="$t('qa.fields.priority')" :active="sort === 'priority'" :dir="dir" @sort="emit('sort', 'priority')" />
            <th class="hidden whitespace-nowrap px-5 py-3.5 text-xs font-medium text-slate-500 md:table-cell dark:text-slate-400">{{ $t('common.roles.assignee') }}</th>
            <SortableTh class="hidden lg:table-cell" :label="$t('qa.list.colUpdatedAt')" :active="sort === 'updatedAt'" :dir="dir" @sort="emit('sort', 'updatedAt')" />
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="item in items"
            :key="item.id"
            class="cursor-pointer border-b border-slate-50 transition hover:bg-slate-50 dark:border-slate-800 dark:hover:bg-slate-800/60"
            @click="emit('open', item)"
            @mouseenter="preview.show(item, $event)"
            @mouseleave="preview.hide()"
          >
            <td class="px-5 py-3">
              <p class="line-clamp-1 text-sm font-medium text-slate-800 dark:text-slate-100"><span class="mr-1.5 font-normal tabular-nums text-slate-400 dark:text-slate-500">#{{ item.id }}</span>{{ item.title }}</p>
              <p v-if="item.description" class="mt-0.5 line-clamp-1 text-xs text-slate-400 dark:text-slate-500">{{ markdownToPlain(item.description) }}</p>
            </td>
            <td class="whitespace-nowrap px-5 py-3">
              <span class="rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-500 dark:bg-slate-800 dark:text-slate-400">{{ versionById.get(item.updateId) ?? '-' }}</span>
            </td>
            <td class="whitespace-nowrap px-5 py-3">
              <AppSelect
                size="xs"
                :model-value="(item.status.toUpperCase() as QaStatusUpper)"
                :options="qaStatusOptions"
                @update:model-value="(v) => emit('changeQaStatus', item.id, v)"
                @click.stop
              />
            </td>
            <td class="whitespace-nowrap px-5 py-3"><PriorityBadge :priority="item.priority" /></td>
            <td class="hidden whitespace-nowrap px-5 py-3 md:table-cell">
              <div class="flex flex-col gap-0.5 text-xs">
                <span v-if="item.tester" class="text-slate-500 dark:text-slate-400">T: {{ item.tester.name }}</span>
                <span v-if="item.assignee1 || item.assignee2" class="text-slate-700 dark:text-slate-200">
                  {{ [item.assignee1?.name, item.assignee2?.name].filter(Boolean).join(', ') }}
                </span>
                <span v-if="!item.tester && !item.assignee1 && !item.assignee2" class="text-slate-400 dark:text-slate-500">{{ $t('qa.common.unassigned') }}</span>
              </div>
            </td>
            <td class="hidden whitespace-nowrap px-5 py-3 text-xs text-slate-400 lg:table-cell dark:text-slate-500">{{ item.updatedAt?.slice(0, 10) }}</td>
          </tr>
          <tr v-if="items.length === 0">
            <td colspan="6" class="px-5 py-12 text-center text-sm text-slate-400 dark:text-slate-500">
              <Inbox class="mx-auto mb-2 h-6 w-6 text-slate-300 dark:text-slate-600" />
              <template v-if="filtering">
                <p>{{ $t('qa.filter.noMatch') }}</p>
                <button
                  type="button"
                  class="mt-3 rounded-md border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800/60"
                  @click="emit('reset')"
                >{{ $t('project.filter.reset') }}</button>
              </template>
              <p v-else>{{ $t('project.accordion.emptyQa') }}</p>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <QaPreviewCard :item="preview.item.value" :anchor="preview.anchor.value" />
  </div>
</template>
