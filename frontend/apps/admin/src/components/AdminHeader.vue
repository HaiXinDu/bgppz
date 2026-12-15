<script setup lang="ts">
import type { Stats } from '../api'
import { WzLangSwitch } from '@wz/ui'
import { can, type Tab } from '../composables/useAdminSession'

defineProps<{
  title: string
  description?: string
  activeTab: Tab
  autoRefresh: boolean
  stats: Stats | null
  busy?: boolean
}>()

const emit = defineEmits<{
  'update:autoRefresh': [value: boolean]
  toggleKillSwitch: []
}>()
</script>

<template>
  <header class="page-head">
    <div>
      <h1>{{ title }}</h1>
      <p>{{ description || '拾光牌桌运营控制台' }}</p>
    </div>

    <div class="head-actions">
      <WzLangSwitch />

      <label v-if="activeTab === 'overview'" class="auto-check">
        <input
          type="checkbox"
          :checked="autoRefresh"
          @change="emit('update:autoRefresh', ($event.target as HTMLInputElement).checked)"
        />
        <span>自动刷新 (30s)</span>
      </label>

      <button
        v-if="can('system:config') && stats"
        type="button"
        class="btn"
        :class="stats.killSwitchEnabled ? 'primary' : 'danger'"
        :disabled="busy"
        @click="emit('toggleKillSwitch')"
      >
        {{ stats.killSwitchEnabled ? '恢复发牌干预' : '一键关闭干预' }}
      </button>
    </div>
  </header>
</template>

<style scoped>
.page-head {
  position: sticky;
  top: 0;
  z-index: var(--z-sticky);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin: 0 -36px;
  padding: 24px 36px 16px;
  border-bottom: 1px solid var(--border-subtle);
  background: rgba(10, 11, 13, 0.82);
  backdrop-filter: blur(16px) saturate(120%);
}

h1 {
  margin: 0;
  font-size: 23px;
  font-weight: 750;
  letter-spacing: -0.02em;
  line-height: 1.25;
  color: var(--text-primary);
}

.page-head p {
  margin: 5px 0 0;
  color: var(--text-muted);
  font-size: 12.5px;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.auto-check {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--text-secondary);
  font-size: 12.5px;
  cursor: pointer;
  user-select: none;
}

.auto-check input {
  appearance: none;
  -webkit-appearance: none;
  width: 30px;
  height: 17px;
  margin: 0;
  position: relative;
  flex: none;
  border: 1px solid var(--border-default);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.05);
  cursor: pointer;
  transition: background var(--dur-base) ease, border-color var(--dur-base) ease;
}

.auto-check input::after {
  content: '';
  position: absolute;
  top: 2px;
  left: 2px;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: var(--text-muted);
  transition: transform var(--dur-base) var(--ease-snappy), background var(--dur-base) ease;
}

.auto-check input:checked {
  border-color: var(--border-gold);
  background: rgba(226, 181, 102, 0.18);
}

.auto-check input:checked::after {
  transform: translateX(13px);
  background: var(--accent-gold-hi);
}

.auto-check:hover span {
  color: var(--text-primary);
}

@media (max-width: 960px) {
  .page-head {
    margin: 0 -16px;
    padding: 18px 16px 12px;
  }
}

@media (max-width: 640px) {
  .page-head {
    margin: 0 -12px;
    padding: 16px 12px 12px;
  }
  h1 {
    font-size: 20px;
  }
}
</style>
