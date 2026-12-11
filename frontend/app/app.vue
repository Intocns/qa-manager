<script setup lang="ts">
import AppDialogHost from '~/components/base/AppDialogHost.vue'
import DemoBanner from '~/components/feature/DemoBanner.vue'
import AppUpdateBanner from '~/components/feature/AppUpdateBanner.vue'

// <html lang> 을 현재 언어에 맞게 동기화 (nuxt.config 의 정적 'ko' 를 덮어씀)
const localeHead = useLocaleHead()
useHead(() => ({ htmlAttrs: { lang: localeHead.value.htmlAttrs?.lang ?? 'ko' } }))
const APP_NAME = 'QA Manager' // nuxt.config 의 기본 title 과 같은 값
// 탭 타이틀 규칙: 「핵심 텍스트 · QA Manager」. 페이지가 title 을 안 주거나 아직 비어 있으면 「QA Manager」 (CLAUDE.md 참고)
useHead({ titleTemplate: (title) => (title && title !== APP_NAME ? `${title} · ${APP_NAME}` : APP_NAME) })
</script>

<template>
  <div>
    <NuxtRouteAnnouncer />
    <DemoBanner />
    <NuxtLayout>
      <NuxtPage />
    </NuxtLayout>
    <AppDialogHost />
    <ClientOnly><AppUpdateBanner /></ClientOnly>
  </div>
</template>
