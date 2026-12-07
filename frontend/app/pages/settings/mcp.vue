<script setup lang="ts">
import SettingsHeader from '~/components/base/SettingsHeader.vue'
import McpSettings from '~/components/feature/settings/McpSettings.vue'

// 모든 멤버에게 열려 있다 — 연결은 항상 내 계정 기준
definePageMeta({ layout: 'settings' })
</script>

<template>
  <div>
    <SettingsHeader :title="$t('shell.settings.mcp.title')" :subtitle="$t('shell.settings.mcp.subtitle')" />
    <McpSettings />
  </div>
</template>
