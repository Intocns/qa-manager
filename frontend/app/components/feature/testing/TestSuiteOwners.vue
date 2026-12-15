<script setup lang="ts">
import TestOwnerName from '~/components/feature/testing/TestOwnerName.vue'
import { platformKey } from '~/utils/testRunMetrics'
import type { Member, TestRunSuite } from '~/types/api'

/** 시나리오의 담당자(정) — "Android 김민준 · iOS 박서연". 모든 OS가 같은 사람이면 이름만 한 번 */
const props = defineProps<{ suite: TestRunSuite; members: Member[] }>()
const platformLabel = usePlatformLabel()
const shared = computed(() => new Set(props.suite.owners.map((o) => o.memberId ?? null)).size <= 1)
</script>

<template>
  <TestOwnerName v-if="shared" :member-id="suite.owners[0]?.memberId" :members="members" />
  <span v-else class="flex min-w-0 flex-wrap gap-x-2 gap-y-0.5">
    <span v-for="o in suite.owners" :key="platformKey(o.platform)" class="inline-flex min-w-0 gap-1">
      <span class="text-slate-400 dark:text-slate-500">{{ platformLabel(platformKey(o.platform)) }}</span>
      <TestOwnerName :member-id="o.memberId" :members="members" />
    </span>
  </span>
</template>
