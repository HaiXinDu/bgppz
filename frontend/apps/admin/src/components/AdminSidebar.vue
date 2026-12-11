<script setup lang="ts">
import { WzIcon, type IconName } from '@wz/ui'
import type { Stats } from '../api'
import { can, canTab, roleLabel, roles, type Tab } from '../composables/useAdminSession'

defineProps<{
  activeTab: Tab
  stats: Stats | null
}>()

const emit = defineEmits<{
  select: [tab: Tab]
  logout: []
}>()

const primaryItems: { key: Tab; label: string; icon: IconName }[] = [
  { key: 'overview', label: '概览', icon: 'activity' },
  { key: 'games', label: '游戏管理', icon: 'slot' },
  { key: 'policy', label: '策略配置', icon: 'sliders' },
  { key: 'preview', label: '命中预览', icon: 'eye' },
  { key: 'replay', label: '对局复盘', icon: 'history' },
  { key: 'alerts', label: '分布告警', icon: 'bell' },
  { key: 'audit', label: '审计流水', icon: 'book' }
]

const adminItems: { key: Tab; label: string; icon: IconName }[] = [
  { key: 'users', label: '用户管理', icon: 'users' },
  { key: 'recharge', label: '充值管理', icon: 'wallet' },
  { key: 'tables', label: '牌桌管理', icon: 'table' },
  { key: 'system', label: '系统状态', icon: 'settings' },
  { key: 'rbac', label: '角色权限', icon: 'lock' }
]
</script>

<template>
  <aside class="sidebar">
    <div class="side-brand">
      <span class="side-mark"><WzIcon name="spade" :size="15" /></span>
      <div>
        <strong>拾光牌桌</strong>
        <small>{{ roles.length ? roles.map(roleLabel).join(' · ') : '运营控制台' }}</small>
      </div>
    </div>

    <nav class="menu" aria-label="后台导航">
      <template v-for="item in primaryItems" :key="item.key">
        <button
          v-if="canTab(item.key)"
          type="button"
          class="menu-btn"
          :class="{ on: activeTab === item.key }"
          @click="emit('select', item.key)"
        >
          <WzIcon :name="item.icon" :size="15" />
          <span>{{ item.label }}</span>
        </button>
      </template>

      <div v-if="adminItems.some((i) => canTab(i.key))" class="menu-sep">管理</div>

      <template v-for="item in adminItems" :key="item.key">
        <button
          v-if="canTab(item.key)"
          type="button"
          class="menu-btn"
          :class="{ on: activeTab === item.key }"
          @click="emit('select', item.key)"
        >
          <WzIcon :name="item.icon" :size="15" />
          <span>{{ item.label }}</span>
        </button>
      </template>
    </nav>

    <div v-if="can('stats:read') && stats" class="side-status">
      <div class="ss-row">
        <span>干预总开关</span>
        <em class="tag" :class="stats.killSwitchEnabled ? 'danger' : ''">
          {{ stats.killSwitchEnabled ? '已关闭' : '运行中' }}
        </em>
      </div>
      <div class="ss-row">
        <span>生效策略</span>
        <strong class="tabular">{{ stats.activePolicies }} 条</strong>
      </div>
    </div>

    <div class="side-foot">
      <button type="button" class="btn ghost block" @click="emit('logout')">
        <WzIcon name="logout" :size="14" />
        <span>退出登录</span>
      </button>
    </div>
  </aside>
</template>

<style scoped>
.sidebar {
  position: sticky;
  top: 0;
  height: 100vh;
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 18px 14px;
  border-right: 1px solid var(--border-subtle);
  background: rgba(11, 15, 21, 0.94);
  backdrop-filter: blur(14px);
}

.side-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 6px 10px;
  border-bottom: 1px solid var(--border-subtle);
}

.side-mark {
  width: 32px;
  height: 32px;
  display: grid;
  place-items: center;
  border-radius: 9px;
  border: 1px solid var(--border-gold);
  background: linear-gradient(135deg, var(--accent-gold-hi), var(--accent-gold-deep));
  color: var(--text-ink);
}

.side-brand strong {
  display: block;
  font-size: 14px;
}

.side-brand small {
  display: block;
  max-width: 148px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-muted);
  font-size: 11px;
}

.menu {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.menu-sep {
  margin: 10px 8px 4px;
  color: var(--text-muted);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
}

.menu-btn {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast) ease, color var(--dur-fast) ease, border-color var(--dur-fast) ease;
}

.menu-btn:hover {
  background: rgba(255, 255, 255, 0.045);
  color: var(--text-primary);
}

.menu-btn.on {
  border-color: rgba(245, 196, 105, 0.25);
  background: rgba(245, 196, 105, 0.1);
  color: var(--accent-gold-hi);
  box-shadow: inset 2px 0 0 var(--accent-gold);
}

.side-status {
  padding: 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12px;
}

.ss-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--text-secondary);
}

.side-foot {
  padding-top: 8px;
  border-top: 1px solid var(--border-subtle);
}

@media (max-width: 960px) {
  .sidebar {
    position: static;
    height: auto;
    border-right: 0;
    border-bottom: 1px solid var(--border-subtle);
  }
  .menu {
    flex-direction: row;
    flex-wrap: wrap;
  }
  .menu-btn {
    width: auto;
  }
  .menu-sep {
    width: 100%;
  }
}
</style>
