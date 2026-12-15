<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { WzToast } from '@wz/ui'
import {
  api,
  setUnauthorizedHandler,
  type AdminSession,
  type AlertRecord,
  type AuditPage,
  type AuditRecord,
  type HandPage,
  type HandRow,
  type Policy,
  type RoleOption,
  type Stats,
  type TrendPoint,
  type UserDetail
} from './api'
import AdminHeader from './components/AdminHeader.vue'
import AdminLogin from './components/AdminLogin.vue'
import AdminSidebar from './components/AdminSidebar.vue'
import RbacPanel from './components/RbacPanel.vue'
import UserDetailDrawer from './components/UserDetailDrawer.vue'
import {
  applySession,
  authed,
  can,
  canTab,
  clearAdminSession,
  roleOptions,
  syncTabHash,
  tab,
  tabDescription,
  tabFromHash,
  tabTitle,
  type Tab
} from './composables/useAdminSession'
import { loadPolicyPlayers } from './composables/usePolicyPlayers'
import { clearToastTimer, notify, toast } from './composables/useToast'
import AlertsTab from './views/AlertsTab.vue'
import AuditTab from './views/AuditTab.vue'
import BotsTab from './views/BotsTab.vue'
import GamesTab from './views/GamesTab.vue'
import OverviewTab from './views/OverviewTab.vue'
import PolicyTab from './views/PolicyTab.vue'
import PreviewTab from './views/PreviewTab.vue'
import ReplayTab from './views/ReplayTab.vue'
import RechargeTab from './views/RechargeTab.vue'
import SystemTab from './views/SystemTab.vue'
import TablesTab from './views/TablesTab.vue'
import UsersTab from './views/UsersTab.vue'

const HAND_PAGE = 12

const loading = ref(false)
const stats = ref<Stats | null>(null)
const trend = ref<TrendPoint[]>([])
const policies = ref<Policy[]>([])
const alerts = ref<AlertRecord[]>([])
const hands = ref<HandRow[]>([])
const handTotal = ref(0)
const handOffset = ref(0)
const selectedHandId = ref('')
const userDetail = ref<UserDetail | null>(null)
const usersTabRef = ref<InstanceType<typeof UsersTab> | null>(null)

const audit = reactive({
  items: [] as AuditRecord[],
  total: 0,
  actions: [] as string[],
  action: '',
  offset: 0,
  limit: 15
})

const autoRefresh = ref(true)
const killSwitchBusy = ref(false)
let refreshTimer: number | undefined

function stopAutoRefresh() {
  if (refreshTimer) {
    window.clearInterval(refreshTimer)
    refreshTimer = undefined
  }
}

function startAutoRefresh() {
  stopAutoRefresh()
  refreshTimer = window.setInterval(() => {
    if (autoRefresh.value && authed.value && tab.value === 'overview') {
      if (can('stats:read')) void loadStats()
      if (can('hand:read')) void loadTrend()
    }
  }, 30_000)
}

function logout(silent = false) {
  stopAutoRefresh()
  clearAdminSession()
  window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}`)
  stats.value = null
  trend.value = []
  policies.value = []
  alerts.value = []
  hands.value = []
  userDetail.value = null
  if (!silent) notify('已退出登录')
}

function handleHashChange() {
  if (!authed.value) return
  const next = tabFromHash()
  if (!next || next === tab.value) return
  if (!canTab(next)) {
    notify('没有该页面的访问权限', 'error')
    syncTabHash()
    return
  }
  tab.value = next
}

watch(
  [tab, authed],
  ([, isAuthed]) => {
    document.title = isAuthed ? `${tabTitle.value} · 运营后台` : '运营后台'
    if (isAuthed) syncTabHash()
  },
  { immediate: true }
)

setUnauthorizedHandler((text) => {
  if (!authed.value) return
  logout(true)
  notify(text || '登录已过期，请重新登录', 'error')
})

async function loadStats() {
  try {
    stats.value = await api<Stats>('/api/admin/stats')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function loadTrend() {
  try {
    trend.value = await api<TrendPoint[]>('/api/admin/trend?days=7')
  } catch {
    trend.value = []
  }
}

async function loadPolicies() {
  try {
    policies.value = await api<Policy[]>('/api/admin/policies')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function loadAlerts() {
  try {
    alerts.value = await api<AlertRecord[]>('/api/admin/alerts?limit=50')
  } catch (e) {
    alerts.value = []
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function loadHands(offset = handOffset.value) {
  try {
    const page = await api<HandPage>(`/api/admin/hands?limit=${HAND_PAGE}&offset=${offset}`)
    hands.value = page.items
    handTotal.value = page.total
    handOffset.value = offset
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function loadAudit(offset = audit.offset) {
  try {
    const query = new URLSearchParams({ limit: String(audit.limit), offset: String(offset) })
    if (audit.action) query.set('action', audit.action)
    const page = await api<AuditPage>(`/api/admin/audits?${query.toString()}`)
    audit.items = page.items
    audit.total = page.total
    audit.actions = page.actions
    audit.offset = offset
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function loadRoleOptions() {
  if (!can('user:read')) {
    roleOptions.value = []
    return
  }
  try {
    roleOptions.value = await api<RoleOption[]>('/api/sys/roles')
  } catch {
    roleOptions.value = []
  }
}

async function loadAll() {
  loading.value = true
  try {
    const tasks: Promise<unknown>[] = []
    if (can('stats:read')) tasks.push(loadStats())
    if (can('hand:read')) tasks.push(loadTrend(), loadHands(0))
    if (can('policy:read')) tasks.push(loadPolicies(), loadPolicyPlayers(''))
    if (can('alert:read')) tasks.push(loadAlerts())
    if (can('audit:read')) tasks.push(loadAudit(0))
    if (can('user:read')) tasks.push(loadRoleOptions())
    await Promise.all(tasks)
  } finally {
    loading.value = false
  }
}

async function onAuthenticated(session: AdminSession) {
  applySession(session)
  await loadRoleOptions()
  await loadAll()
  startAutoRefresh()
}

function switchTab(next: Tab) {
  if (!canTab(next)) {
    notify('没有该页面的访问权限', 'error')
    return
  }
  tab.value = next
}

function openReplay(handId: string) {
  if (!can('hand:replay') || !canTab('replay')) {
    notify('没有对局复盘权限', 'error')
    return
  }
  selectedHandId.value = handId
  tab.value = 'replay'
}

async function toggleKillSwitch() {
  if (!stats.value || killSwitchBusy.value) return
  if (!stats.value.killSwitchEnabled && !window.confirm('确认一键关闭所有发牌干预？关闭后所有策略将立即停止生效。')) {
    return
  }
  killSwitchBusy.value = true
  try {
    await api(`/api/admin/kill-switch?enabled=${!stats.value.killSwitchEnabled}`, { method: 'POST' })
    notify(stats.value.killSwitchEnabled ? '已全局关闭发牌干预' : '已恢复发牌干预')
    await loadStats()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    killSwitchBusy.value = false
  }
}

async function refreshUserDetail() {
  await usersTabRef.value?.reload()
  if (userDetail.value) {
    try {
      userDetail.value = await api<UserDetail>(`/api/sys/users/${userDetail.value.user.id}`)
    } catch {
      userDetail.value = null
    }
  }
}

onMounted(async () => {
  window.addEventListener('hashchange', handleHashChange)
  if (!authed.value) return
  try {
    const me = await api<AdminSession>('/api/auth/me')
    if (!me.admin) {
      logout()
      notify('该账号没有后台权限', 'error')
      return
    }
    applySession(me)
    await loadRoleOptions()
    await loadAll()
    startAutoRefresh()
  } catch (e) {
    logout(true)
    notify(e instanceof Error ? e.message : '登录已过期', 'error')
  }
})

onUnmounted(() => {
  window.removeEventListener('hashchange', handleHashChange)
  setUnauthorizedHandler(null)
  stopAutoRefresh()
  clearToastTimer()
})
</script>

<template>
  <AdminLogin v-if="!authed" @authenticated="onAuthenticated" />

  <div v-else class="layout">
    <AdminSidebar :active-tab="tab" :stats="stats" @select="switchTab" @logout="logout()" />

    <main class="main">
      <AdminHeader
        v-model:auto-refresh="autoRefresh"
        :active-tab="tab"
        :title="tabTitle"
        :description="tabDescription"
        :stats="stats"
        :busy="killSwitchBusy"
        @toggle-kill-switch="toggleKillSwitch"
      />

      <OverviewTab
        v-if="tab === 'overview'"
        :stats="stats"
        :trend="trend"
        :hands="hands"
        :audits="audit.items"
        :loading="loading"
        @open-replay="openReplay"
        @switch-tab="switchTab"
      />

      <GamesTab v-else-if="tab === 'games'" />

      <PolicyTab
        v-else-if="tab === 'policy'"
        :policies="policies"
        @updated="loadPolicies(); can('stats:read') && loadStats()"
      />

      <PreviewTab v-else-if="tab === 'preview'" />

      <ReplayTab
        v-else-if="tab === 'replay'"
        :hands="hands"
        :hand-total="handTotal"
        :hand-offset="handOffset"
        :page-size="HAND_PAGE"
        :initial-hand-id="selectedHandId"
        @load-page="loadHands"
      />

      <AlertsTab v-else-if="tab === 'alerts'" :alerts="alerts" @refresh="loadAlerts" />

      <AuditTab
        v-else-if="tab === 'audit'"
        :items="audit.items"
        :total="audit.total"
        :actions="audit.actions"
        :action="audit.action"
        :offset="audit.offset"
        :limit="audit.limit"
        @change-action="(a) => { audit.action = a; loadAudit(0) }"
        @load-page="loadAudit"
      />

      <UsersTab
        v-else-if="tab === 'users'"
        ref="usersTabRef"
        :role-options="roleOptions"
        @select-user="(d) => (userDetail = d)"
      />

      <RechargeTab v-else-if="tab === 'recharge'" />

      <TablesTab v-else-if="tab === 'tables'" />

      <BotsTab v-else-if="tab === 'bots'" />

      <SystemTab v-else-if="tab === 'system'" />

      <RbacPanel v-else-if="tab === 'rbac' && can('role:manage')" @changed="loadRoleOptions" />
    </main>

    <UserDetailDrawer
      :detail="userDetail"
      :role-options="roleOptions"
      @close="userDetail = null"
      @updated="refreshUserDetail"
      @open-replay="openReplay"
    />

    <WzToast :message="toast.text" :kind="toast.kind === 'error' ? 'error' : 'success'" />
  </div>
</template>
