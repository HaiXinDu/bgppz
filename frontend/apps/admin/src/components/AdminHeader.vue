<script setup lang="ts">
import type { Stats } from '../api'
import { can } from '../composables/useAdminSession'

defineProps<{
  title: string
  autoRefresh: boolean
  stats: Stats | null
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
      <p>拾光牌桌运营控制台 · 实时监控与发牌审计</p>
    </div>

    <div class="head-actions">
      <label class="auto-check">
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
        @click="emit('toggleKillSwitch')"
      >
        {{ stats.killSwitchEnabled ? '恢复发牌干预' : '一键关闭干预' }}
      </button>
    </div>
  </header>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--border-subtle);
}

h1 {
  margin: 0;
  font-size: 22px;
  font-weight: 800;
  letter-spacing: -0.02em;
}

.page-head p {
  margin: 4px 0 0;
  color: var(--text-muted);
  font-size: 12px;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.auto-check {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--text-secondary);
  font-size: 12.5px;
  cursor: pointer;
}

.auto-check input {
  accent-color: var(--accent-gold);
}
</style>
