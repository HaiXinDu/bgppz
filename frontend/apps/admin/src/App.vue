<script setup lang="ts">
import { defineAsyncComponent, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { WzToast } from '@wz/ui'
import { api, setUnauthorizedHandler, type AdminSession } from './api'
import AdminHeader from './components/AdminHeader.vue'
import AdminLogin from './components/AdminLogin.vue'
import AdminSidebar from './components/AdminSidebar.vue'
import { tabFromHash, useAuthStore, type Tab } from './stores/auth'
import { useDashboardStore } from './stores/dashboard'
import { useUiStore } from './stores/ui'

const RbacPanel = defineAsyncComponent(() => import('./components/RbacPanel.vue'))
const UserDetailDrawer = defineAsyncComponent(() => import('./components/UserDetailDrawer.vue'))
const CommandPalette = defineAsyncComponent(() => import('./components/ui/CommandPalette.vue'))
const ConfirmDialog = defineAsyncComponent(() => import('./components/ui/ConfirmDialog.vue'))
const AlertsTab = defineAsyncComponent(() => import('./views/AlertsTab.vue'))
const AuditTab = defineAsyncComponent(() => import('./views/AuditTab.vue'))
const BotsTab = defineAsyncComponent(() => import('./views/BotsTab.vue'))
const GamesTab = defineAsyncComponent(() => import('./views/GamesTab.vue'))
const OverviewTab = defineAsyncComponent(() => import('./views/OverviewTab.vue'))
const PolicyTab = defineAsyncComponent(() => import('./views/PolicyTab.vue'))
const PreviewTab = defineAsyncComponent(() => import('./views/PreviewTab.vue'))
const RechargeTab = defineAsyncComponent(() => import('./views/RechargeTab.vue'))
const ReplayTab = defineAsyncComponent(() => import('./views/ReplayTab.vue'))
const SystemTab = defineAsyncComponent(() => import('./views/SystemTab.vue'))
const TablesTab = defineAsyncComponent(() => import('./views/TablesTab.vue'))
const UsersTab = defineAsyncComponent(() => import('./views/UsersTab.vue'))

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const activeViewRef = ref<{ reload?: () => Promise<void> | void } | null>(null)

function logout(silent = false) {
  auth.clearSession()
  dashboard.resetAll()
  ui.closeMobileNav()
  ui.closeCommandPalette()
  if (!silent) ui.notify('已退出登录')
}

function handleHashChange() {
  if (!auth.authed) return
  const next = tabFromHash()
  if (!next || next === auth.tab) return
  if (!auth.setTab(next)) {
    ui.notify('没有该页面的访问权限', 'error')
    auth.syncTabHash()
  }
}

function switchTab(next: Tab) {
  if (!auth.setTab(next)) {
    ui.notify('没有该页面的访问权限', 'error')
  }
}

async function refreshActive() {
  await Promise.all([
    dashboard.refreshBadges(true),
    activeViewRef.value?.reload?.()
  ])
}

async function onAuthenticated(session: AdminSession) {
  auth.applySession(session)
  await Promise.all([auth.loadRoleOptions(), dashboard.refreshBadges()])
}

watch(
  [() => auth.tab, () => auth.authed],
  ([, isAuthed]) => {
    document.title = isAuthed ? `${auth.currentNav.label} · 拾光牌桌运营后台` : '拾光牌桌 · 运营后台'
    if (isAuthed) auth.syncTabHash()
  },
  { immediate: true }
)

setUnauthorizedHandler((text) => {
  if (!auth.authed) return
  logout(true)
  ui.notify(text || '登录已过期，请重新登录', 'error')
})

onMounted(async () => {
  window.addEventListener('hashchange', handleHashChange)
  if (!auth.authed) return
  try {
    const me = await api<AdminSession>('/api/auth/me')
    if (!me.admin) {
      logout()
      ui.notify('该账号没有后台权限', 'error')
      return
    }
    auth.applySession(me)
    await nextTick()
    await Promise.all([
      auth.loadRoleOptions(),
      dashboard.refreshBadges()
    ])
  } catch (e) {
    logout(true)
    ui.notify(e instanceof Error ? e.message : '登录已过期', 'error')
  }
})

onUnmounted(() => {
  window.removeEventListener('hashchange', handleHashChange)
  setUnauthorizedHandler(null)
  ui.clearToast()
})
</script>

<template>
  <AdminLogin v-if="!auth.authed" @authenticated="onAuthenticated" />

  <div v-else class="layout" :class="{ 'is-collapsed': ui.sidebarCollapsed }">
    <AdminSidebar @select="switchTab" @logout="logout()" />

    <div class="main-area">
      <AdminHeader @refresh="refreshActive" />

      <main class="main-content">
        <OverviewTab v-if="auth.tab === 'overview'" ref="activeViewRef" />
        <GamesTab v-else-if="auth.tab === 'games'" ref="activeViewRef" />
        <TablesTab v-else-if="auth.tab === 'tables'" ref="activeViewRef" />
        <BotsTab v-else-if="auth.tab === 'bots'" ref="activeViewRef" />
        <PolicyTab v-else-if="auth.tab === 'policy'" ref="activeViewRef" />
        <PreviewTab v-else-if="auth.tab === 'preview'" />
        <ReplayTab v-else-if="auth.tab === 'replay'" ref="activeViewRef" />
        <AlertsTab v-else-if="auth.tab === 'alerts'" ref="activeViewRef" />
        <AuditTab v-else-if="auth.tab === 'audit'" ref="activeViewRef" />
        <RechargeTab v-else-if="auth.tab === 'recharge'" ref="activeViewRef" />
        <UsersTab v-else-if="auth.tab === 'users'" ref="activeViewRef" />
        <RbacPanel v-else-if="auth.tab === 'rbac' && auth.can('role:manage')" ref="activeViewRef" />
        <SystemTab v-else-if="auth.tab === 'system'" ref="activeViewRef" />
      </main>
    </div>

    <UserDetailDrawer
      :detail="dashboard.selectedUserDetail"
      @close="dashboard.setUserDetail(null)"
    />

    <CommandPalette />
    <ConfirmDialog />
    <WzToast :message="ui.toast.text" :kind="ui.toast.kind === 'error' ? 'error' : 'success'" />
  </div>
</template>
