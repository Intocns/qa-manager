<script setup lang="ts">
import type { Member } from '~/types/api'

/** 시나리오 담당자 이름 — 나면 강조하고, 없으면 "미지정" */
const props = defineProps<{ memberId?: number | null; members: Member[] }>()
const auth = useAuthStore()
const { t } = useI18n()

const isMe = computed(() => props.memberId != null && props.memberId === auth.user?.id)
const text = computed(() => {
  if (props.memberId == null) return t('testrun.owner.none')
  if (isMe.value) return t('testrun.owner.me', { name: auth.user!.name })
  // 멤버 목록을 아직 못 받았으면 비워 둔다 ("알 수 없음" 이 잠깐 보이지 않게)
  return props.members.find((m) => m.id === props.memberId)?.name ?? (props.members.length > 0 ? t('common.state.unknown') : '')
})
</script>

<template>
  <span
    :class="[
      'truncate',
      isMe
        ? 'font-semibold text-emerald-700 dark:text-emerald-400'
        : memberId == null ? 'text-amber-600 dark:text-amber-400' : 'text-slate-600 dark:text-slate-300',
    ]"
  >{{ text }}</span>
</template>
