<script setup lang="ts">
import { computed } from 'vue'
import { WzIcon, WzLangSwitch } from '@wz/ui'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'

const emit = defineEmits<{
  refresh: []
}>()

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const syncLabel = computed(() => {
  if (!dashboard.lastSyncAt) return '未同步'
  const d = dashboard.lastSyncAt
  const hh = String(d.getHours()).padStart(2, '0')
  const mm = String(d.getMinutes()).padStart(2, '0')
  const ss = String(d.getSeconds()).padStart(2, '0')
  return `${hh}:${mm}:${ss}`
})
</script>

<template>
  <header class="topbar">
    <div class="tb-left">
      <button
        type="button"
        class="btn ghost icon-only mobile-menu-btn"
        aria-label="打开菜单"
        @click="ui.openMobileNav()"
      >
        <WzIcon name="menu" :size="17" />
      </button>

      <div class="tb-title-wrap">
        <div class="tb-crumb">
          <span>{{ auth.currentDomain.label }}</span>
          <i>/</i>
          <b>{{ auth.currentNav.label }}</b>
        </div>
        <h1>{{ auth.currentNav.label }}</h1>
        <p>{{ auth.currentNav.description }}</p>
      </div>
    </div>

    <div class="tb-actions">
      <button
        type="button"
        class="cmd-trigger"
        title="快捷搜索与跳转 (Ctrl+K)"
        @click="ui.openCommandPalette()"
      >
        <WzIcon name="eye" :size="14" />
        <span>快捷跳转 / 搜索…</span>
        <kbd>Ctrl K</kbd>
      </button>

      <button
        type="button"
        class="btn mini sync-btn"
        :disabled="dashboard.refreshing"
        :title="`上次同步：${syncLabel}，点击立即刷新`"
        @click="emit('refresh')"
      >
        <WzIcon name="refresh" :size="13" :class="{ spinning: dashboard.refreshing }" />
        <span class="tabular">{{ dashboard.refreshing ? '同步中' : syncLabel }}</span>
      </button>

      <label v-if="auth.tab === 'overview'" class="auto-check" title="每 30 秒自动同步总览指标">
        <input
          type="checkbox"
          :checked="dashboard.autoRefresh"
          @change="dashboard.autoRefresh = ($event.target as HTMLInputElement).checked"
        />
        <span>自动刷新</span>
      </label>

      <button
        v-if="auth.can('system:config') && dashboard.stats"
        type="button"
        class="btn mini"
        :class="dashboard.stats.killSwitchEnabled ? 'danger' : 'primary'"
        :disabled="dashboard.killSwitchBusy"
        @click="dashboard.toggleKillSwitch()"
      >
        <WzIcon name="zap" :size="13" />
        <span>{{ dashboard.stats.killSwitchEnabled ? '一键暂停干预' : '恢复发牌干预' }}</span>
      </button>

      <WzLangSwitch />
    </div>
  </header>
</template>

<style scoped>
.topbar {
  position: sticky;
  top: 0;
  z-index: var(--z-sticky);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 14px 28px;
  border-bottom: 1px solid var(--border-subtle);
  background: var(--bg-glass);
  backdrop-filter: blur(16px) saturate(125%);
}

.tb-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.mobile-menu-btn {
  display: none;
}

.tb-title-wrap {
  min-width: 0;
}

.tb-crumb {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: var(--text-muted);
  margin-bottom: 2px;
}

.tb-crumb i {
  font-style: normal;
  opacity: 0.45;
}

.tb-crumb b {
  color: var(--accent-gold);
  font-weight: 600;
}

h1 {
  margin: 0;
  font-size: 19px;
  font-weight: 750;
  letter-spacing: -0.015em;
  line-height: 1.25;
  color: var(--text-primary);
}

.tb-title-wrap p {
  margin: 2px 0 0;
  color: var(--text-muted);
  font-size: 12px;
}

.tb-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.cmd-trigger {
  height: 32px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-muted);
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, color var(--dur-fast) ease;
}

.cmd-trigger:hover {
  border-color: var(--border-gold);
  color: var(--text-primary);
}

.cmd-trigger kbd {
  padding: 1px 5px;
  border-radius: 5px;
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  font-family: var(--font-mono);
  font-size: 10px;
  color: var(--text-secondary);
}

.sync-btn {
  color: var(--text-secondary);
}

.spinning {
  animation: wz-spin 900ms linear infinite;
}

.auto-check {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
  user-select: none;
}

.auto-check input {
  appearance: none;
  -webkit-appearance: none;
  width: 28px;
  height: 16px;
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
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--text-muted);
  transition: transform var(--dur-base) var(--ease-snappy), background var(--dur-base) ease;
}

.auto-check input:checked {
  border-color: var(--border-gold);
  background: rgba(226, 181, 102, 0.18);
}

.auto-check input:checked::after {
  transform: translateX(12px);
  background: var(--accent-gold-hi);
}

@media (max-width: 960px) {
  .topbar {
    padding: 12px 16px;
  }
  .mobile-menu-btn {
    display: inline-flex;
  }
  .cmd-trigger span,
  .cmd-trigger kbd {
    display: none;
  }
}

@media (max-width: 640px) {
  .topbar {
    padding: 10px 12px;
  }
  .tb-title-wrap p {
    display: none;
  }
}
</style>
