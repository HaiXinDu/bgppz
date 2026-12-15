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
  { key: 'bots', label: 'AI 玩家', icon: 'bot' },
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
      <div v-if="primaryItems.some((i) => canTab(i.key))" class="menu-sep">运营</div>
      <template v-for="item in primaryItems" :key="item.key">
        <button
          v-if="canTab(item.key)"
          type="button"
          class="menu-btn"
          :class="{ on: activeTab === item.key }"
          :aria-current="activeTab === item.key ? 'page' : undefined"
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
          :aria-current="activeTab === item.key ? 'page' : undefined"
          @click="emit('select', item.key)"
        >
          <WzIcon :name="item.icon" :size="15" />
          <span>{{ item.label }}</span>
        </button>
      </template>
    </nav>

    <div v-if="can('stats:read') && stats" class="side-status">
      <div class="ss-row">
        <span>发牌干预</span>
        <em class="ss-chip" :class="{ paused: stats.killSwitchEnabled }">
          <i></i>{{ stats.killSwitchEnabled ? '已暂停' : '运行中' }}
        </em>
      </div>
      <div class="ss-row">
        <span>生效策略</span>
        <strong class="tabular">{{ stats.activePolicies }} 项</strong>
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
  gap: 16px;
  padding: 20px 16px;
  border-right: 1px solid var(--border-subtle);
  background: linear-gradient(180deg, #0e1013 0%, #0b0d10 100%);
}

.side-brand {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 2px 6px 14px;
  border-bottom: 1px solid var(--border-subtle);
}

.side-mark {
  width: 34px;
  height: 34px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  background: linear-gradient(145deg, var(--accent-gold-hi), var(--accent-gold) 48%, var(--accent-gold-deep));
  color: var(--text-ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.4), 0 6px 16px rgba(0, 0, 0, 0.32);
}

.side-brand strong {
  display: block;
  font-size: 14.5px;
  font-weight: 700;
  letter-spacing: 0.01em;
  color: var(--text-primary);
}

.side-brand small {
  display: block;
  max-width: 150px;
  margin-top: 1px;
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
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px 10px 5px;
  color: var(--text-muted);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.14em;
}

.menu-sep::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--border-subtle);
}

.menu-sep:first-child {
  margin-top: 2px;
}

.menu-btn {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 11px;
  border-radius: 9px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast) ease, color var(--dur-fast) ease, border-color var(--dur-fast) ease;
}

.menu-btn :deep(svg) {
  opacity: 0.78;
  transition: opacity var(--dur-fast) ease;
}

.menu-btn:hover {
  background: rgba(255, 255, 255, 0.045);
  color: var(--text-primary);
}

.menu-btn:hover :deep(svg) {
  opacity: 1;
}

.menu-btn.on {
  border-color: rgba(226, 181, 102, 0.22);
  background: linear-gradient(90deg, rgba(226, 181, 102, 0.14), rgba(226, 181, 102, 0.035));
  color: var(--accent-gold-hi);
  box-shadow: inset 2px 0 0 var(--accent-gold);
}

.menu-btn.on :deep(svg) {
  opacity: 1;
}

.side-status {
  padding: 13px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.02);
  display: flex;
  flex-direction: column;
  gap: 10px;
  font-size: 12px;
}

.ss-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--text-secondary);
}

.ss-row strong {
  color: var(--text-primary);
  font-weight: 700;
}

.ss-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 8px 2px 7px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-size: 10.5px;
  font-weight: 600;
  font-style: normal;
  white-space: nowrap;
}

.ss-chip i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  box-shadow: 0 0 0 3px rgba(79, 209, 158, 0.14);
}

.ss-chip.paused {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9fa4;
}

.ss-chip.paused i {
  box-shadow: 0 0 0 3px rgba(240, 113, 120, 0.14);
}

.side-foot {
  padding-top: 10px;
  border-top: 1px solid var(--border-subtle);
}

@media (max-width: 960px) {
  .sidebar {
    position: static;
    height: auto;
    padding: 12px 16px;
    gap: 10px;
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    grid-template-areas:
      'brand foot'
      'menu menu';
    align-items: center;
    border-right: 0;
    border-bottom: 1px solid var(--border-subtle);
    background: rgba(11, 13, 16, 0.94);
    backdrop-filter: blur(14px);
  }
  .side-brand {
    grid-area: brand;
    padding: 0;
    border-bottom: 0;
  }
  .side-mark {
    width: 30px;
    height: 30px;
    border-radius: 9px;
  }
  .menu {
    grid-area: menu;
    flex-direction: row;
    flex-wrap: nowrap;
    gap: 4px;
    overflow-x: auto;
    padding-bottom: 2px;
    scrollbar-width: none;
  }
  .menu::-webkit-scrollbar {
    display: none;
  }
  .menu-btn {
    width: auto;
    flex: none;
    white-space: nowrap;
    padding: 7px 10px;
  }
  .menu-btn.on {
    box-shadow: inset 0 -2px 0 var(--accent-gold);
  }
  .menu-sep,
  .side-status {
    display: none;
  }
  .side-foot {
    grid-area: foot;
    padding-top: 0;
    border-top: 0;
  }
  .side-foot .btn {
    width: auto;
    height: 32px;
    padding: 0 10px;
  }
}
</style>
