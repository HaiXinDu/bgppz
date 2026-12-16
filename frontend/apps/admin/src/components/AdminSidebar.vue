<script setup lang="ts">
import { WzIcon } from '@wz/ui'
import { useAuthStore, type BadgeKey, type Tab } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'

const emit = defineEmits<{
  select: [tab: Tab]
  logout: []
}>()

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

function badgeValue(key?: BadgeKey): number {
  if (!key) return 0
  return dashboard.badges[key] ?? 0
}

function handleSelect(tab: Tab) {
  emit('select', tab)
  ui.closeMobileNav()
}
</script>

<template>
  <!-- Mobile backdrop -->
  <Transition name="fade-mask">
    <div
      v-if="ui.mobileNavOpen"
      class="mobile-mask"
      @click="ui.closeMobileNav()"
    ></div>
  </Transition>

  <aside
    class="sidebar"
    :class="{ collapsed: ui.sidebarCollapsed, 'mobile-open': ui.mobileNavOpen }"
    aria-label="后台主导航"
  >
    <div class="side-brand">
      <span class="side-mark"><WzIcon name="spade" :size="16" /></span>
      <div v-if="!ui.sidebarCollapsed" class="brand-meta">
        <strong>拾光牌桌</strong>
        <small :title="auth.roles.map(auth.roleLabel).join(' · ')">
          {{ auth.roles.length ? auth.roles.map(auth.roleLabel).join(' · ') : '运营指挥台' }}
        </small>
      </div>
      <button
        type="button"
        class="collapse-btn desktop-only"
        :title="ui.sidebarCollapsed ? '展开导航' : '折叠导航'"
        :aria-label="ui.sidebarCollapsed ? '展开导航' : '折叠导航'"
        @click="ui.toggleSidebar()"
      >
        <WzIcon :name="ui.sidebarCollapsed ? 'arrow-right' : 'arrow-left'" :size="14" />
      </button>
      <button
        type="button"
        class="collapse-btn mobile-only"
        aria-label="关闭导航"
        @click="ui.closeMobileNav()"
      >
        <WzIcon name="x" :size="15" />
      </button>
    </div>

    <nav class="menu" aria-label="后台导航">
      <template v-for="domain in auth.visibleDomains" :key="domain.id">
        <div v-if="!ui.sidebarCollapsed" class="menu-sep">{{ domain.label }}</div>
        <div v-else class="menu-dot-sep" :title="domain.label"></div>

        <button
          v-for="item in domain.items"
          :key="item.key"
          type="button"
          class="menu-btn"
          :class="{ on: auth.tab === item.key }"
          :aria-current="auth.tab === item.key ? 'page' : undefined"
          :title="ui.sidebarCollapsed ? item.label : undefined"
          @click="handleSelect(item.key)"
        >
          <WzIcon :name="item.icon" :size="16" />
          <span v-if="!ui.sidebarCollapsed" class="menu-label">{{ item.label }}</span>
          <span
            v-if="badgeValue(item.badgeKey) > 0"
            class="menu-badge tabular"
            :class="[`tone-${item.badgeTone || 'muted'}`, { compact: ui.sidebarCollapsed }]"
            aria-hidden="true"
          >
            {{ badgeValue(item.badgeKey) > 99 ? '99+' : badgeValue(item.badgeKey) }}
          </span>
        </button>
      </template>
    </nav>

    <div
      v-if="auth.can('stats:read') && dashboard.stats && !ui.sidebarCollapsed"
      class="side-status"
    >
      <div class="ss-row">
        <span>发牌干预</span>
        <em class="ss-chip" :class="{ paused: !dashboard.stats.killSwitchEnabled }">
          <i></i>{{ dashboard.stats.killSwitchEnabled ? '运行中' : '已暂停' }}
        </em>
      </div>
      <div class="ss-row">
        <span>生效策略</span>
        <strong class="tabular">{{ dashboard.stats.activePolicies }} 项</strong>
      </div>
    </div>

    <div class="side-foot">
      <div v-if="!ui.sidebarCollapsed" class="operator-row">
        <span class="op-avatar">{{ (auth.nickname || '管').slice(0, 1).toUpperCase() }}</span>
        <div class="op-info">
          <strong>{{ auth.nickname || '管理员' }}</strong>
          <small>#{{ auth.userId || '—' }}</small>
        </div>
        <button type="button" class="btn ghost icon-only mini" title="退出登录" aria-label="退出登录" @click="emit('logout')">
          <WzIcon name="logout" :size="14" />
        </button>
      </div>
      <button
        v-else
        type="button"
        class="btn ghost block icon-only"
        title="退出登录"
        aria-label="退出登录"
        @click="emit('logout')"
      >
        <WzIcon name="logout" :size="15" />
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
  gap: 12px;
  padding: 16px 12px;
  border-right: 1px solid var(--border-subtle);
  background: linear-gradient(180deg, #0f1319 0%, var(--bg-rail) 100%);
  z-index: 45;
  overflow: hidden;
}

.sidebar.collapsed {
  padding: 16px 10px;
}

.side-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 2px 4px 14px;
  border-bottom: 1px solid var(--border-subtle);
}

.sidebar.collapsed .side-brand {
  flex-direction: column;
  gap: 8px;
  padding: 2px 0 12px;
}

.side-mark {
  width: 34px;
  height: 34px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  background: linear-gradient(145deg, var(--accent-gold-hi), var(--accent-gold) 50%, var(--accent-gold-deep));
  color: var(--text-ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.42), 0 6px 16px rgba(0, 0, 0, 0.32);
}

.brand-meta {
  flex: 1;
  min-width: 0;
}

.brand-meta strong {
  display: block;
  font-size: 14.5px;
  font-weight: 750;
  letter-spacing: 0.01em;
  color: var(--text-primary);
}

.brand-meta small {
  display: block;
  margin-top: 1px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-muted);
  font-size: 11px;
}

.collapse-btn {
  width: 26px;
  height: 26px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 7px;
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-muted);
  cursor: pointer;
  transition: color var(--dur-fast) ease, border-color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.collapse-btn:hover {
  color: var(--text-primary);
  border-color: var(--border-default);
  background: rgba(255, 255, 255, 0.06);
}

.mobile-only {
  display: none;
}

.menu {
  flex: 1;
  overflow-y: auto;
  overflow-x: hidden;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding-right: 2px;
}

.menu-sep {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px 8px 4px;
  color: var(--text-muted);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.1em;
  white-space: nowrap;
}

.menu-sep:first-child {
  margin-top: 2px;
}

.menu-sep::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--border-subtle);
}

.menu-dot-sep {
  height: 1px;
  margin: 8px 10px;
  background: var(--border-subtle);
}

.menu-dot-sep:first-child {
  display: none;
}

.menu-btn {
  position: relative;
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8.5px 10px;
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

.sidebar.collapsed .menu-btn {
  justify-content: center;
  padding: 9px 0;
}

.menu-label {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
  border-color: rgba(226, 181, 102, 0.25);
  background: linear-gradient(90deg, rgba(226, 181, 102, 0.15), rgba(226, 181, 102, 0.035));
  color: var(--accent-gold-hi);
  box-shadow: inset 2px 0 0 var(--accent-gold);
}

.menu-btn.on :deep(svg) {
  opacity: 1;
}

.menu-badge {
  padding: 1px 6px;
  min-width: 19px;
  height: 18px;
  border-radius: 999px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 10.5px;
  font-weight: 700;
}

.menu-badge.compact {
  position: absolute;
  top: 3px;
  right: 6px;
  min-width: 15px;
  height: 15px;
  padding: 0 4px;
  font-size: 9.5px;
}

.menu-badge.tone-warn {
  background: var(--accent-warn-soft);
  border: 1px solid var(--border-warn);
  color: var(--accent-warn);
}

.menu-badge.tone-danger {
  background: var(--accent-loss-soft);
  border: 1px solid var(--border-loss);
  color: var(--accent-loss-hi);
}

.menu-badge.tone-info {
  background: var(--accent-info-soft);
  border: 1px solid var(--border-info);
  color: var(--accent-info);
}

.menu-badge.tone-gold {
  background: var(--accent-gold-soft);
  border: 1px solid var(--border-gold);
  color: var(--accent-gold-hi);
}

.side-status {
  padding: 11px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.022);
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

.ss-row strong {
  color: var(--text-primary);
  font-weight: 700;
}

.ss-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px 2px 7px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-size: 10.5px;
  font-weight: 600;
  font-style: normal;
}

.ss-chip i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.ss-chip.paused {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: var(--accent-loss-hi);
}

.side-foot {
  padding-top: 10px;
  border-top: 1px solid var(--border-subtle);
}

.operator-row {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 4px 2px;
}

.op-avatar {
  width: 30px;
  height: 30px;
  flex: none;
  border-radius: 9px;
  display: grid;
  place-items: center;
  border: 1px solid var(--border-gold);
  background: rgba(226, 181, 102, 0.14);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 800;
}

.op-info {
  flex: 1;
  min-width: 0;
}

.op-info strong {
  display: block;
  font-size: 12.5px;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.op-info small {
  display: block;
  color: var(--text-muted);
  font-size: 11px;
}

.mobile-mask {
  display: none;
}

@media (max-width: 960px) {
  .desktop-only {
    display: none;
  }
  .mobile-only {
    display: grid;
  }
  .mobile-mask {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 70;
    background: rgba(5, 7, 11, 0.72);
    backdrop-filter: blur(4px);
  }
  .sidebar,
  .sidebar.collapsed {
    position: fixed;
    top: 0;
    left: 0;
    bottom: 0;
    width: 264px;
    padding: 16px 14px;
    z-index: 75;
    transform: translateX(-100%);
    transition: transform 220ms var(--ease-snappy);
    box-shadow: var(--shadow-lg);
  }
  .sidebar.mobile-open {
    transform: translateX(0);
  }
  .sidebar.collapsed .side-brand {
    flex-direction: row;
  }
  .sidebar.collapsed .menu-btn {
    justify-content: flex-start;
    padding: 9px 11px;
  }
}

.fade-mask-enter-active,
.fade-mask-leave-active {
  transition: opacity 180ms ease;
}

.fade-mask-enter-from,
.fade-mask-leave-to {
  opacity: 0;
}
</style>
