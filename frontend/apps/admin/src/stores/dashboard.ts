import { defineStore } from 'pinia'
import { computed, reactive, ref } from 'vue'
import {
  api,
  type AdminGameItem,
  type AlertRecord,
  type MahjongAdminTable,
  type OnlineTable,
  type PolicyPlayerOption,
  type RechargeApplicationPage,
  type Stats,
  type UserDetail
} from '../api'
import { useAuthStore, type BadgeKey } from './auth'
import { useUiStore } from './ui'

export const useDashboardStore = defineStore('admin-dashboard', () => {
  const auth = useAuthStore()
  const ui = useUiStore()

  const stats = ref<Stats | null>(null)
  const killSwitchFallback = ref<boolean | null>(null)
  const games = ref<AdminGameItem[]>([])
  const killSwitchBusy = ref(false)
  const autoRefresh = ref(true)
  const lastSyncAt = ref<Date | null>(null)
  const refreshing = ref(false)

  const killSwitchEnabled = computed<boolean | null>(() =>
    stats.value ? stats.value.killSwitchEnabled : killSwitchFallback.value
  )

  const badges = reactive<Record<BadgeKey, number>>({
    pendingRecharge: 0,
    confirmedAlerts: 0,
    onlineTables: 0,
    activePolicies: 0
  })

  // Cross-view contextual navigation state
  const selectedHandId = ref('')
  const selectedUserDetail = ref<UserDetail | null>(null)
  const userDetailLoading = ref(false)
  const usersReloadToken = ref(0)

  // Shared policy player lookup cache
  const policyPlayers = ref<PolicyPlayerOption[]>([])
  const policyPlayerCache = reactive<Record<string, PolicyPlayerOption>>({})
  const policyPlayersLoading = ref(false)
  const policyPlayersLoaded = ref(false)

  const totalPendingWork = computed(() => badges.pendingRecharge + badges.confirmedAlerts)

  async function refreshStats() {
    if (!auth.can('stats:read')) return
    try {
      const data = await api<Stats>('/api/admin/stats')
      stats.value = data
      killSwitchFallback.value = data.killSwitchEnabled
      badges.activePolicies = data.activePolicies
    } catch {
      // Keep previous stats on transient poll failures
    }
  }

  async function refreshKillSwitch() {
    if (!auth.can('policy:read')) return
    try {
      const data = await api<{ killSwitchEnabled: boolean }>('/api/admin/kill-switch')
      killSwitchFallback.value = data.killSwitchEnabled
      if (stats.value) {
        stats.value.killSwitchEnabled = data.killSwitchEnabled
      }
    } catch {
      // Ignore background failure
    }
  }

  async function refreshGames() {
    if (!auth.can('stats:read')) return
    try {
      games.value = await api<AdminGameItem[]>('/api/admin/games')
    } catch {
      // Ignore background failure
    }
  }

  let badgesPending: Promise<void> | null = null
  let lastBadgesAt = 0

  async function refreshBadges(force = false) {
    if (badgesPending) return badgesPending
    if (!force && lastBadgesAt > 0 && Date.now() - lastBadgesAt < 1500) return

    refreshing.value = true
    const tasks: Promise<unknown>[] = []

    if (auth.can('stats:read')) {
      tasks.push(refreshStats(), refreshGames())
    }
    if (auth.can('recharge:read')) {
      tasks.push(
        api<RechargeApplicationPage>('/api/admin/recharge/applications?status=PENDING&limit=1&offset=0')
          .then((page) => {
            badges.pendingRecharge = page.summary.pending
          })
          .catch(() => {})
      )
    }
    if (auth.can('alert:read')) {
      tasks.push(
        api<AlertRecord[]>('/api/admin/alerts?limit=50')
          .then((list) => {
            badges.confirmedAlerts = list.filter((item) => item.sample_count >= 30).length
          })
          .catch(() => {})
      )
    }
    if (auth.can('table:read') || auth.can('stats:read')) {
      tasks.push(
        Promise.all([
          auth.can('table:read') ? api<OnlineTable[]>('/api/sys/tables').catch(() => []) : Promise.resolve([]),
          auth.can('stats:read') ? api<MahjongAdminTable[]>('/api/admin/mahjong/tables').catch(() => []) : Promise.resolve([])
        ]).then(([ddzz, mj]) => {
          badges.onlineTables = ddzz.length + mj.length
        })
      )
    }

    badgesPending = (async () => {
      try {
        await Promise.all(tasks)
        lastBadgesAt = Date.now()
        lastSyncAt.value = new Date()
      } finally {
        refreshing.value = false
        badgesPending = null
      }
    })()
    return badgesPending
  }

  async function toggleKillSwitch() {
    if (!stats.value || killSwitchBusy.value) return
    const pausing = stats.value.killSwitchEnabled
    const nextEnabled = !pausing
    const ok = await ui.confirm({
      title: pausing ? '确认全局暂停发牌干预？' : '确认恢复发牌干预调度？',
      message: pausing
        ? '暂停后，平台所有发牌策略将立即停止生效，所有新开对局恢复 100% 纯随机发牌。'
        : '恢复后，已启用的发牌策略将按优先级与频控条件重新生效。',
      detail: `当前生效策略数：${stats.value.activePolicies} 项`,
      confirmText: pausing ? '立即暂停干预' : '恢复发牌干预',
      tone: pausing ? 'danger' : 'primary'
    })
    if (!ok) return

    killSwitchBusy.value = true
    try {
      await api(`/api/admin/kill-switch?enabled=${nextEnabled}`, { method: 'POST' })
      killSwitchFallback.value = nextEnabled
      ui.notify(pausing ? '已全局暂停发牌干预' : '已恢复发牌干预调度')
      await refreshStats()
    } catch (e) {
      ui.notify(e instanceof Error ? e.message : String(e), 'error')
    } finally {
      killSwitchBusy.value = false
    }
  }

  async function loadPolicyPlayers(keyword = ''): Promise<PolicyPlayerOption[]> {
    if (!auth.can('policy:read')) return []
    policyPlayersLoading.value = true
    try {
      const query = new URLSearchParams({ limit: '60' })
      if (keyword.trim()) query.set('keyword', keyword.trim())
      const list = await api<PolicyPlayerOption[]>(`/api/admin/players?${query.toString()}`)
      policyPlayers.value = list
      for (const player of list) {
        policyPlayerCache[player.id] = player
      }
      policyPlayersLoaded.value = true
      return list
    } catch (e) {
      ui.notify(e instanceof Error ? e.message : String(e), 'error')
      return []
    } finally {
      policyPlayersLoading.value = false
    }
  }

  function openReplay(handId: string) {
    if (!auth.can('hand:replay') || !auth.canTab('replay')) {
      ui.notify('没有对局复盘权限', 'error')
      return
    }
    selectedHandId.value = String(handId)
    auth.setTab('replay')
  }

  async function openUserById(userId: string | number) {
    if (!auth.can('user:read')) {
      ui.notify('没有查看用户详情的权限', 'error')
      return
    }
    userDetailLoading.value = true
    try {
      selectedUserDetail.value = await api<UserDetail>(`/api/sys/users/${encodeURIComponent(String(userId))}`)
    } catch (e) {
      ui.notify(e instanceof Error ? e.message : String(e), 'error')
    } finally {
      userDetailLoading.value = false
    }
  }

  function setUserDetail(detail: UserDetail | null) {
    selectedUserDetail.value = detail
  }

  async function refreshUserDetail() {
    usersReloadToken.value += 1
    if (!selectedUserDetail.value) return
    try {
      selectedUserDetail.value = await api<UserDetail>(
        `/api/sys/users/${encodeURIComponent(selectedUserDetail.value.user.id)}`
      )
    } catch {
      selectedUserDetail.value = null
    }
  }

  function resetAll() {
    stats.value = null
    killSwitchFallback.value = null
    games.value = []
    badges.pendingRecharge = 0
    badges.confirmedAlerts = 0
    badges.onlineTables = 0
    badges.activePolicies = 0
    selectedHandId.value = ''
    selectedUserDetail.value = null
    policyPlayers.value = []
    policyPlayersLoaded.value = false
    lastSyncAt.value = null
  }

  return {
    stats,
    killSwitchEnabled,
    games,
    badges,
    killSwitchBusy,
    autoRefresh,
    lastSyncAt,
    refreshing,
    selectedHandId,
    selectedUserDetail,
    userDetailLoading,
    usersReloadToken,
    policyPlayers,
    policyPlayerCache,
    policyPlayersLoading,
    policyPlayersLoaded,
    totalPendingWork,
    refreshStats,
    refreshKillSwitch,
    refreshGames,
    refreshBadges,
    toggleKillSwitch,
    loadPolicyPlayers,
    openReplay,
    openUserById,
    setUserDetail,
    refreshUserDetail,
    resetAll
  }
})
