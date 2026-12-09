<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import {
  api,
  clearToken,
  getToken,
  setToken,
  setUnauthorizedHandler,
  type AdminGameItem,
  type AdminSession,
  type LotteryAdminIssue,
  type MahjongAdminMatch,
  type MahjongAdminTable,
  type RouletteAdminRound,
  type AlertRecord,
  type AuditPage,
  type AuditRecord,
  type HandPage,
  type HandRow,
  type OnlineTable,
  type Policy,
  type PolicyPlayerOption,
  type PreviewResult,
  type ReplayAction,
  type ReplayResult,
  type RoleOption,
  type Stats,
  type SysUser,
  type SystemInfo,
  type TrendPoint,
  type UserDetail,
  type UserPage
} from './api'
import RbacPanel from './components/RbacPanel.vue'
import coinIcon from './assets/coin.png'

type Tab = 'overview' | 'games' | 'policy' | 'preview' | 'replay' | 'alerts' | 'audit' | 'users' | 'tables' | 'system' | 'rbac'

function readStringArray(key: string): string[] {
  try {
    const value = JSON.parse(localStorage.getItem(key) ?? '[]')
    return Array.isArray(value) ? value.filter((item) => typeof item === 'string') : []
  } catch {
    return []
  }
}

/* ---------------- 登录 ---------------- */

const authed = ref(!!getToken())
const role = ref(localStorage.getItem('wz_admin_role') ?? '')
const roles = ref<string[]>(readStringArray('wz_admin_roles'))
const permissions = ref<string[]>(readStringArray('wz_admin_permissions'))
const adminAllowed = ref(localStorage.getItem('wz_admin') === '1')
const roleOptions = ref<RoleOption[]>([])
const editingRoles = ref<string[]>([])

function can(permission: string): boolean {
  return permissions.value.includes(permission)
}

function canAny(...codes: string[]): boolean {
  return codes.some((code) => can(code))
}
const loginForm = reactive({ username: 'admin', password: '', captchaAnswer: '' })
const loginError = ref('')
const loginBusy = ref(false)
const captchaId = ref('')
const captchaQuestion = ref('')

async function loadCaptcha() {
  try {
    const response = await fetch('/api/auth/captcha')
    const payload = await response.json()
    if (payload.code === 0) {
      captchaId.value = payload.data.captchaId
      captchaQuestion.value = payload.data.question
      loginForm.captchaAnswer = ''
    }
  } catch {
    captchaQuestion.value = '加载失败'
  }
}

function applySession(session: AdminSession) {
  if (session.token) {
    setToken(session.token)
  }
  role.value = session.role || 'PLAYER'
  roles.value = session.roles ?? []
  permissions.value = session.permissions ?? []
  adminAllowed.value = !!session.admin
  localStorage.setItem('wz_admin_role', role.value)
  localStorage.setItem('wz_admin_roles', JSON.stringify(roles.value))
  localStorage.setItem('wz_admin_permissions', JSON.stringify(permissions.value))
  localStorage.setItem('wz_admin', adminAllowed.value ? '1' : '0')
  ensureDefaultTab()
}

async function doLogin() {
  if (loginBusy.value) {
    return
  }
  loginError.value = ''
  loginBusy.value = true
  try {
    const response = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        account: loginForm.username,
        password: loginForm.password,
        captchaId: captchaId.value,
        captchaAnswer: Number(loginForm.captchaAnswer)
      })
    })
    const payload = await response.json()
    if (payload.code !== 0) {
      loginError.value = payload.message ?? '登录失败'
      await loadCaptcha()
      return
    }
    if (!payload.data.admin) {
      loginError.value = '该账号没有后台权限'
      await loadCaptcha()
      return
    }
    applySession(payload.data as AdminSession)
    authed.value = true
    await loadRoleOptions()
    await loadAll()
    startAutoRefresh()
  } catch (e) {
    loginError.value = e instanceof Error ? e.message : String(e)
    await loadCaptcha()
  } finally {
    loginBusy.value = false
  }
}

function logout(refreshCaptcha = true) {
  stopAutoRefresh()
  clearToken()
  localStorage.removeItem('wz_admin_role')
  localStorage.removeItem('wz_admin_roles')
  localStorage.removeItem('wz_admin_permissions')
  localStorage.removeItem('wz_admin')
  role.value = ''
  roles.value = []
  permissions.value = []
  adminAllowed.value = false
  roleOptions.value = []
  editingRoles.value = []
  authed.value = false
  policies.value = []
  policyPlayers.value = []
  policyPlayersLoaded.value = false
  policyPlayerKeyword.value = ''
  selectedPlayerIds.value = []
  alerts.value = []
  hands.value = []
  handTotal.value = 0
  handOffset.value = 0
  selectedHandId.value = ''
  replay.value = null
  preview.value = null
  stats.value = null
  trend.value = []
  audit.items = []
  audit.total = 0
  audit.actions = []
  audit.action = ''
  audit.offset = 0
  users.value = []
  userTotal.value = 0
  userOffset.value = 0
  userDetail.value = null
  onlineTables.value = []
  tableOffset.value = 0
  systemInfo.value = null
  editingId.value = null
  loginForm.password = ''
  loginForm.captchaAnswer = ''
  if (refreshCaptcha) {
    void loadCaptcha()
  }
}

function handleAuthError(text: string) {
  if (!authed.value) return
  logout(true)
  notify(text || '登录已过期，请重新登录', 'error')
}

setUnauthorizedHandler(handleAuthError)

/* ---------------- 状态 ---------------- */

const tab = ref<Tab>('overview')

const TAB_PERMISSIONS: Record<Tab, string[]> = {
  overview: ['stats:read', 'hand:read'],
  games: ['stats:read'],
  policy: ['policy:read'],
  preview: ['policy:read'],
  replay: ['hand:read'],
  alerts: ['alert:read'],
  audit: ['audit:read'],
  users: ['user:read'],
  tables: ['table:read'],
  system: ['system:info'],
  rbac: ['role:manage']
}

function canTab(next: Tab): boolean {
  return TAB_PERMISSIONS[next].some((permission) => can(permission))
}

function ensureDefaultTab() {
  if (canTab(tab.value)) {
    return
  }
  const first = (Object.keys(TAB_PERMISSIONS) as Tab[]).find(canTab)
  tab.value = first ?? 'overview'
}
const loading = ref(false)
const stats = ref<Stats | null>(null)
const trend = ref<TrendPoint[]>([])
const policies = ref<Policy[]>([])
const alerts = ref<AlertRecord[]>([])
const preview = ref<PreviewResult | null>(null)
const replay = ref<ReplayResult | null>(null)

const hands = ref<HandRow[]>([])
const handTotal = ref(0)
const handOffset = ref(0)
const HAND_PAGE = 12
const selectedHandId = ref('')

const audit = reactive({
  items: [] as AuditRecord[],
  total: 0,
  actions: [] as string[],
  action: '',
  offset: 0,
  limit: 15
})

const toast = reactive({ text: '', kind: 'ok' as 'ok' | 'error' })
let toastTimer: number | undefined

function notify(text: string, kind: 'ok' | 'error' = 'ok') {
  toast.text = text
  toast.kind = kind
  if (toastTimer) window.clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => (toast.text = ''), 3200)
}

const autoRefresh = ref(true)
let refreshTimer: number | undefined

function startAutoRefresh() {
  stopAutoRefresh()
  refreshTimer = window.setInterval(() => {
    if (autoRefresh.value && authed.value && tab.value === 'overview') {
      if (can('stats:read')) loadStats()
      if (can('hand:read')) loadTrend()
    }
  }, 30_000)
}

function stopAutoRefresh() {
  if (refreshTimer) {
    window.clearInterval(refreshTimer)
    refreshTimer = undefined
  }
}

/* ---------------- 加载 ---------------- */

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
    if (audit.action) {
      query.set('action', audit.action)
    }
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
    if (can('stats:read')) tasks.push(loadStats(), loadGames())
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

/* ---------------- 概览 ---------------- */

const todayHands = computed(() => trend.value[trend.value.length - 1]?.hands ?? 0)
const yesterdayHands = computed(() => trend.value[trend.value.length - 2]?.hands ?? 0)
const handDelta = computed(() => todayHands.value - yesterdayHands.value)
const trendMax = computed(() => Math.max(1, ...trend.value.map((point) => point.hands)))
const syntheticRate = computed(() => {
  const sessions = stats.value?.sessions ?? 0
  const synthetic = stats.value?.syntheticSessions ?? 0
  return sessions === 0 ? 0 : (synthetic / sessions) * 100
})

function barHeight(value: number): string {
  return `${Math.max(2, (value / trendMax.value) * 100)}%`
}

function synthHeight(point: TrendPoint): string {
  if (!point.sessions) {
    return '0%'
  }
  return `${Math.min(100, (point.synthetic / point.sessions) * 100)}%`
}

function shortDate(date: string): string {
  return date.slice(5)
}

/* ---------------- 策略 ---------------- */

function blankPolicy() {
  return {
    name: '',
    gameCode: 'ddzz',
    targetType: 'NEWBIE',
    targetValue: '5',
    winrateMinPct: 58,
    winrateMaxPct: 68,
    hitRatePct: 50,
    maxSwaps: 4,
    cooldownWindow: 10,
    cooldownMax: 10,
    dailyQuota: 500,
    priority: 10,
    status: 'ACTIVE'
  }
}

interface StrengthTier {
  key: 'mild' | 'strong' | 'super'
  label: string
  badge: string
  desc: string
  winrateMinPct: number
  winrateMaxPct: number
  maxSwaps: number
}

const strengthTiers: StrengthTier[] = [
  {
    key: 'mild',
    label: '小幅好牌',
    badge: '很自然',
    desc: '手牌更顺，玩家几乎察觉不到',
    winrateMinPct: 52,
    winrateMaxPct: 58,
    maxSwaps: 2
  },
  {
    key: 'strong',
    label: '明显好牌',
    badge: '推荐',
    desc: '常拿大牌/顺子，胜率明显更高',
    winrateMinPct: 58,
    winrateMaxPct: 68,
    maxSwaps: 4
  },
  {
    key: 'super',
    label: '超强王炸牌',
    badge: '强压制',
    desc: '更容易拿王、2 或炸弹，牌力很强',
    winrateMinPct: 68,
    winrateMaxPct: 80,
    maxSwaps: 6
  }
]

interface FreqPreset {
  key: 'free' | 'balanced' | 'strict'
  label: string
  cooldownWindow: number
  cooldownMax: number
  dailyQuota: number
}

const freqPresets: FreqPreset[] = [
  {
    key: 'free',
    label: '不限连发（按概率出）',
    cooldownWindow: 10,
    cooldownMax: 10,
    dailyQuota: 500
  },
  {
    key: 'balanced',
    label: '适度防连刷（每5局限2次）',
    cooldownWindow: 5,
    cooldownMax: 2,
    dailyQuota: 50
  },
  {
    key: 'strict',
    label: '严格防察觉（每20局限1次）',
    cooldownWindow: 20,
    cooldownMax: 1,
    dailyQuota: 20
  }
]

const probQuickOptions = [
  { label: '偶尔 20%', value: 20 },
  { label: '适中 30%', value: 30 },
  { label: '一半 50%', value: 50 },
  { label: '很高 80%', value: 80 },
  { label: '必出 100%', value: 100 }
]

const newbieQuickGames = [3, 5, 10]

const form = reactive(blankPolicy())
const editingId = ref<number | null>(null)
const formError = ref('')
const showAdvancedPolicy = ref(false)
const policyFormCardRef = ref<HTMLElement | null>(null)
const policyFilter = reactive({ keyword: '', status: 'ALL' })

const policyPlayers = ref<PolicyPlayerOption[]>([])
const policyPlayerCache = reactive<Record<string, PolicyPlayerOption>>({})
const policyPlayerKeyword = ref('')
const policyPlayersLoading = ref(false)
const policyPlayersLoaded = ref(false)
const selectedPlayerIds = ref<string[]>([])
let playerSearchTimer: number | undefined

function parseUserIds(raw: string): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const part of raw.split(',')) {
    const id = part.trim()
    if (/^[1-9]\d*$/.test(id) && !seen.has(id)) {
      seen.add(id)
      result.push(id)
    }
  }
  return result
}

function syncTargetValueFromSelection() {
  form.targetValue = selectedPlayerIds.value.join(',')
}

async function loadPolicyPlayers(keyword = policyPlayerKeyword.value) {
  if (!can('policy:read')) {
    return
  }
  policyPlayersLoading.value = true
  try {
    const query = new URLSearchParams({ limit: '60' })
    if (keyword.trim()) {
      query.set('keyword', keyword.trim())
    }
    const list = await api<PolicyPlayerOption[]>(`/api/admin/players?${query.toString()}`)
    policyPlayers.value = list
    for (const player of list) {
      policyPlayerCache[player.id] = player
    }
    if (!previewForm.userId && list.length > 0) {
      previewForm.userId = list[0].id
    }
    policyPlayersLoaded.value = true
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    policyPlayersLoading.value = false
  }
}

function togglePlayerSelection(player: PolicyPlayerOption) {
  policyPlayerCache[player.id] = player
  const idx = selectedPlayerIds.value.indexOf(player.id)
  if (idx >= 0) {
    selectedPlayerIds.value.splice(idx, 1)
  } else {
    selectedPlayerIds.value.push(player.id)
  }
  syncTargetValueFromSelection()
}

function removeSelectedPlayer(id: string) {
  selectedPlayerIds.value = selectedPlayerIds.value.filter((item) => item !== id)
  syncTargetValueFromSelection()
}

function clearSelectedPlayers() {
  selectedPlayerIds.value = []
  syncTargetValueFromSelection()
}

function formatPlayerChip(id: string): string {
  const player = policyPlayerCache[id]
  if (player) {
    return `${player.nickname} (@${player.username}) · #${player.id}`
  }
  return `玩家 #${id}`
}

watch(policyPlayerKeyword, (val) => {
  if (playerSearchTimer) {
    window.clearTimeout(playerSearchTimer)
  }
  playerSearchTimer = window.setTimeout(() => {
    if (tab.value === 'policy' && form.targetType === 'USER') {
      loadPolicyPlayers(val)
    }
  }, 300)
})

watch(
  () => form.targetType,
  (next, prev) => {
    if (next === 'ALL') {
      selectedPlayerIds.value = []
      form.targetValue = '*'
    } else if (next === 'USER') {
      selectedPlayerIds.value = form.targetValue === '*' ? [] : parseUserIds(form.targetValue)
      syncTargetValueFromSelection()
      if (!policyPlayersLoaded.value) {
        loadPolicyPlayers()
      }
    } else {
      selectedPlayerIds.value = []
      if ((prev === 'ALL' || prev === 'USER') && (form.targetValue === '*' || !form.targetValue || form.targetValue.includes(','))) {
        form.targetValue = '5'
      }
    }
  }
)

function toPct(value: number): number {
  return Math.round(value * 1000) / 10
}

function formatGameName(code: string): string {
  return code === 'ddzz' ? '斗地主' : code
}

function formatPolicyTarget(policy: { targetType: string; targetValue: string }): string {
  if (policy.targetType === 'NEWBIE') {
    return `新手前 ${policy.targetValue || '?'} 局`
  }
  if (policy.targetType === 'USER') {
    const ids = parseUserIds(policy.targetValue)
    if (!ids.length) {
      return '指定玩家（未选择）'
    }
    const labels = ids.map((id) => {
      const player = policyPlayerCache[id]
      return player ? player.nickname : `#${id}`
    })
    return `指定玩家：${labels.join('、')}`
  }
  if (policy.targetType === 'ALL') {
    return '全部玩家'
  }
  return `${policy.targetType} · ${policy.targetValue}`
}

function strengthLevelLabel(min: number, max: number): string {
  const avg = (min + max) / 2
  if (avg >= 0.68) return '超强王炸牌'
  if (avg >= 0.58) return '明显好牌'
  if (avg > 0.5) return '小幅好牌'
  return '均衡控牌'
}

function hitOutOfTenLabel(pct: number): string {
  const safe = Math.max(0, Math.min(100, Math.round(pct)))
  if (safe >= 100) return '满足条件局局给好牌'
  const perTen = (safe / 10).toFixed(safe % 10 === 0 ? 0 : 1)
  return `大约每 10 局有 ${perTen} 局拿到好牌`
}

function formatFreqText(cooldownWindow: number, cooldownMax: number): string {
  if (cooldownMax >= cooldownWindow) {
    return '不限连发'
  }
  return `每 ${cooldownWindow} 局最多 ${cooldownMax} 次`
}

const activeStrengthKey = computed(() => {
  const min = Number(form.winrateMinPct)
  const max = Number(form.winrateMaxPct)
  return strengthTiers.find((t) => t.winrateMinPct === min && t.winrateMaxPct === max)?.key ?? 'custom'
})

const activeFreqKey = computed(() => {
  const win = Number(form.cooldownWindow)
  const max = Number(form.cooldownMax)
  if (max >= win) return 'free'
  return freqPresets.find((f) => f.cooldownWindow === win && f.cooldownMax === max)?.key ?? 'custom'
})

const hitPerTenText = computed(() => hitOutOfTenLabel(Number(form.hitRatePct) || 0))

const autoPolicyName = computed(() => {
  const target = form.targetType === 'NEWBIE'
    ? `新手前${form.targetValue || 5}局`
    : form.targetType === 'USER'
      ? `指定玩家(${selectedPlayerIds.value.length}人)`
      : '全部玩家'
  const level = strengthLevelLabel((Number(form.winrateMinPct) || 0) / 100, (Number(form.winrateMaxPct) || 0) / 100)
  const hit = Math.round(Number(form.hitRatePct) || 0)
  return `${target}·${level}(${hit}%)`.slice(0, 64)
})

const policyActiveChecked = computed({
  get: () => form.status === 'ACTIVE',
  set: (checked: boolean) => {
    form.status = checked ? 'ACTIVE' : 'PAUSED'
  }
})

const policySummary = computed(() => {
  const target = formatPolicyTarget({ targetType: form.targetType, targetValue: form.targetValue })
  const hit = Math.round(Number(form.hitRatePct) || 0)
  const level = strengthLevelLabel((Number(form.winrateMinPct) || 0) / 100, (Number(form.winrateMaxPct) || 0) / 100)
  const freq = formatFreqText(Number(form.cooldownWindow) || 1, Number(form.cooldownMax) || 0)
  const state = form.status === 'ACTIVE' ? '保存后立即生效。' : '当前为停用状态，保存后暂不生效。'
  return `对「${target}」，${hitOutOfTenLabel(hit)}（${hit}%）拿到「${level}」，${freq}。${state}`
})

function selectTargetType(type: 'NEWBIE' | 'USER' | 'ALL') {
  form.targetType = type
  formError.value = ''
}

function selectStrengthTier(tier: StrengthTier) {
  form.winrateMinPct = tier.winrateMinPct
  form.winrateMaxPct = tier.winrateMaxPct
  form.maxSwaps = tier.maxSwaps
}

function selectFreqPreset(preset: FreqPreset) {
  form.cooldownWindow = preset.cooldownWindow
  form.cooldownMax = preset.cooldownMax
  form.dailyQuota = preset.dailyQuota
}

function startCreatePolicy() {
  resetForm()
  policyFormCardRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

const filteredPolicies = computed(() => {
  const keyword = policyFilter.keyword.trim().toLowerCase()
  return policies.value.filter((policy) => {
    const matchKeyword = !keyword
      || policy.name.toLowerCase().includes(keyword)
      || String(policy.id).includes(keyword)
      || policy.targetValue.toLowerCase().includes(keyword)
      || formatPolicyTarget(policy).toLowerCase().includes(keyword)
    const matchStatus = policyFilter.status === 'ALL'
      || (policyFilter.status === 'ACTIVE' ? policy.active : !policy.active)
    return matchKeyword && matchStatus
  })
})

function resetForm() {
  Object.assign(form, blankPolicy())
  selectedPlayerIds.value = []
  editingId.value = null
  formError.value = ''
}

function editPolicy(policy: Policy) {
  Object.assign(form, {
    name: policy.name,
    gameCode: policy.gameCode,
    targetType: policy.targetType,
    targetValue: policy.targetValue,
    winrateMinPct: toPct(policy.targetWinrateMin),
    winrateMaxPct: toPct(policy.targetWinrateMax),
    hitRatePct: toPct(policy.hitRate ?? 1),
    maxSwaps: policy.maxSwaps,
    cooldownWindow: policy.cooldownWindow,
    cooldownMax: policy.cooldownMax,
    dailyQuota: policy.dailyQuota,
    priority: policy.priority,
    status: policy.active ? 'ACTIVE' : 'PAUSED'
  })
  if (policy.targetType === 'USER') {
    selectedPlayerIds.value = parseUserIds(policy.targetValue)
    syncTargetValueFromSelection()
    if (!policyPlayersLoaded.value) {
      loadPolicyPlayers()
    }
  } else {
    selectedPlayerIds.value = []
  }
  editingId.value = policy.id
  formError.value = ''
  tab.value = 'policy'
  policyFormCardRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function validatePolicy(): string {
  if (!form.gameCode.trim()) return '请选择或填写游戏'
  const rawTarget = form.targetValue.trim()
  if (form.targetType === 'NEWBIE') {
    if (!/^[1-9]\d*$/.test(rawTarget)) return '新手局数请填写大于 0 的整数（例如 5）'
  } else if (form.targetType === 'USER') {
    if (!selectedPlayerIds.value.length) return '请至少选择一位指定玩家'
  }
  const wMin = Number(form.winrateMinPct)
  const wMax = Number(form.winrateMaxPct)
  const hRate = Number(form.hitRatePct)
  if (!Number.isFinite(wMin) || !Number.isFinite(wMax) || String(form.winrateMinPct) === '' || String(form.winrateMaxPct) === '') {
    return '请填写完整的期望胜率区间'
  }
  if (wMin < 0 || wMax > 100) return '期望胜率区间需在 0%~100% 之间'
  if (wMin >= wMax) return '期望胜率下限必须小于上限'
  if (!Number.isFinite(hRate) || String(form.hitRatePct) === '' || hRate <= 0 || hRate > 100) {
    return '拿到好牌的概率需在 1%~100% 之间'
  }
  if (!Number.isFinite(Number(form.maxSwaps)) || form.maxSwaps < 0 || form.maxSwaps > 17) return '单局换牌上限需在 0~17 张之间'
  if (!Number.isFinite(Number(form.cooldownWindow)) || form.cooldownWindow < 1) return '冷却窗口至少为 1 局'
  if (!Number.isFinite(Number(form.cooldownMax)) || form.cooldownMax < 0 || form.cooldownMax > form.cooldownWindow) {
    return '窗口内最多命中次数不能为负或超过冷却窗口局数'
  }
  if (!Number.isFinite(Number(form.dailyQuota)) || form.dailyQuota < 0 || form.priority < 0) return '每日配额与优先级不能为负'
  return ''
}

const savingPolicy = ref(false)

async function savePolicy() {
  if (savingPolicy.value) {
    return
  }
  formError.value = validatePolicy()
  if (formError.value) {
    return
  }
  const resolvedName = (form.name.trim() || autoPolicyName.value).slice(0, 64)
  const body = {
    name: resolvedName,
    gameCode: form.gameCode.trim(),
    targetType: form.targetType,
    targetValue: form.targetType === 'ALL' ? '*' : form.targetValue.trim(),
    winrateMin: Number((Number(form.winrateMinPct) / 100).toFixed(4)),
    winrateMax: Number((Number(form.winrateMaxPct) / 100).toFixed(4)),
    hitRate: Number((Number(form.hitRatePct) / 100).toFixed(4)),
    maxSwaps: Number(form.maxSwaps),
    cooldownWindow: Number(form.cooldownWindow),
    cooldownMax: Number(form.cooldownMax),
    dailyQuota: Number(form.dailyQuota),
    priority: Number(form.priority),
    status: form.status
  }
  savingPolicy.value = true
  try {
    if (editingId.value) {
      await api(`/api/admin/policies/${editingId.value}`, { method: 'PUT', body: JSON.stringify(body) })
      notify('策略已更新')
    } else {
      await api('/api/admin/policies', { method: 'POST', body: JSON.stringify(body) })
      notify('策略已创建')
    }
    resetForm()
    await Promise.all([loadPolicies(), can('stats:read') ? loadStats() : Promise.resolve()])
  } catch (e) {
    formError.value = e instanceof Error ? e.message : String(e)
  } finally {
    savingPolicy.value = false
  }
}

async function changeStatus(policy: Policy, status: string) {
  try {
    await api(`/api/admin/policies/${policy.id}/status?status=${status}`, { method: 'POST' })
    notify(`策略 ${policy.id} 已${status === 'ACTIVE' ? '启用' : '停用'}`)
    await Promise.all([loadPolicies(), can('stats:read') ? loadStats() : Promise.resolve()])
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

/* ---------------- 预览 ---------------- */

const previewForm = reactive({ userId: '', totalGames: 0 })
const previewError = ref('')

async function runPreview() {
  previewError.value = ''
  const uid = previewForm.userId.trim()
  if (!/^[1-9]\d*$/.test(uid)) {
    previewError.value = '请选择玩家或填写正整数用户 ID'
    return
  }
  const totalGames = Number(previewForm.totalGames)
  if (!Number.isInteger(totalGames) || totalGames < 0) {
    previewError.value = '已打局数必须是大于等于 0 的整数'
    return
  }
  try {
    preview.value = await api<PreviewResult>(
      `/api/admin/policies/preview?userId=${encodeURIComponent(uid)}&totalGames=${totalGames}`
    )
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

/* ---------------- 复盘 ---------------- */

async function openReplay(handId: string) {
  const cleanId = handId.trim()
  if (!cleanId) return
  if (!can('hand:replay') || !canTab('replay')) {
    notify('没有对局复盘权限', 'error')
    return
  }
  selectedHandId.value = cleanId
  tab.value = 'replay'
  try {
    replay.value = await api<ReplayResult>(`/api/admin/hands/${encodeURIComponent(cleanId)}/replay`)
  } catch (e) {
    replay.value = null
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

const SUITS: Record<string, string> = { S: '♠', H: '♥', C: '♣', D: '♦' }

function cardText(code: string): string {
  if (code === 'JB') return '小王'
  if (code === 'JR') return '大王'
  const suit = SUITS[code[0]] ?? code[0]
  return `${suit}${code.slice(1)}`
}

function cardRed(code: string): boolean {
  return code.startsWith('H') || code.startsWith('D') || code === 'JR'
}

function replaySeatLabel(seatNo: number, replay: ReplayResult | null): string {
  const player = replay?.players?.find((item) => item.seatNo === seatNo)
  const name = player?.nickname || player?.username
  return name || `座位 ${seatNo}`
}

function actionLabel(action: ReplayAction): string {
  if (action.playType === 'BID') {
    return action.bidScore && action.bidScore > 0 ? `叫 ${action.bidScore} 分` : '不叫'
  }
  return action.isPass ? '不出' : action.cards.map(cardText).join(' ')
}

/* ---------------- 告警与审计 ---------------- */

const alertFilter = ref<'ALL' | 'PRELIMINARY' | 'CONFIRMED'>('ALL')
const filteredAlerts = computed(() => {
  if (alertFilter.value === 'ALL') return alerts.value
  return alerts.value.filter((alert) =>
    alertFilter.value === 'PRELIMINARY' ? alert.sample_count < 30 : alert.sample_count >= 30
  )
})

async function runMonitor() {
  try {
    const result = await api<{ newAlerts: number; baselineSamples: number }>('/api/admin/monitor/run', {
      method: 'POST'
    })
    notify(`检测完成：基线 ${result.baselineSamples} 条，新增告警 ${result.newAlerts} 条`)
    await loadAlerts()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function toggleKillSwitch() {
  if (!stats.value) {
    return
  }
  try {
    await api(`/api/admin/kill-switch?enabled=${!stats.value.killSwitchEnabled}`, { method: 'POST' })
    notify(stats.value.killSwitchEnabled ? '已全局关闭发牌干预' : '已恢复发牌干预')
    await loadStats()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

function changeAuditAction(value: string) {
  audit.action = value
  loadAudit(0)
}

function onAuditSelect(event: Event) {
  const target = event.target as HTMLSelectElement
  changeAuditAction(target.value)
}

/* ---------------- 用户管理（超级管理员） ---------------- */

const users = ref<SysUser[]>([])
const userTotal = ref(0)
const userOffset = ref(0)
const USER_PAGE = 12
const userQuery = reactive({ keyword: '', role: '', status: '' })
const userDetail = ref<UserDetail | null>(null)
const resetNotice = ref('')
const coinDelta = ref(0)
const coinRemark = ref('')
const userBusy = ref(false)

async function loadUsers(offset = 0) {
  const query = new URLSearchParams({ limit: String(USER_PAGE), offset: String(offset) })
  if (userQuery.keyword.trim()) query.set('keyword', userQuery.keyword.trim())
  if (userQuery.role) query.set('role', userQuery.role)
  if (userQuery.status) query.set('status', userQuery.status)
  try {
    const page = await api<UserPage>(`/api/sys/users?${query.toString()}`)
    users.value = page.items
    userTotal.value = page.total
    userOffset.value = offset
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function openUser(user: SysUser) {
  resetNotice.value = ''
  try {
    const detail = await api<UserDetail>(`/api/sys/users/${user.id}`)
    userDetail.value = detail
    editingRoles.value = [...(detail.user.roles ?? [])]
    coinDelta.value = 0
    coinRemark.value = ''
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function refreshUserViews() {
  await loadUsers(userOffset.value)
  if (userDetail.value) {
    const current = userDetail.value.user
    await openUser(current)
  }
}

async function toggleBan(user: SysUser) {
  const ban = user.status !== 'BANNED'
  if (ban && !window.confirm(`确认封禁 ${user.nickname}（${user.username}）？封禁后无法登录与进桌。`)) {
    return
  }
  userBusy.value = true
  try {
    await api(`/api/sys/users/${user.id}/status?status=${ban ? 'BANNED' : 'ACTIVE'}`, { method: 'POST' })
    notify(ban ? '已封禁该账号' : '已解封该账号')
    await refreshUserViews()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    userBusy.value = false
  }
}

async function saveUserRoles(user: SysUser) {
  const next = editingRoles.value.length ? [...editingRoles.value] : ['PLAYER']
  userBusy.value = true
  try {
    await api(`/api/sys/users/${user.id}/roles`, {
      method: 'PUT',
      body: JSON.stringify({ roles: next })
    })
    notify('角色已更新')
    await refreshUserViews()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    userBusy.value = false
  }
}

async function saveCoin(user: SysUser) {
  const delta = Math.trunc(Number(coinDelta.value))
  if (!Number.isFinite(delta) || delta === 0) {
    notify('请输入非零的蛙币增减值', 'error')
    return
  }
  userBusy.value = true
  try {
    const params = new URLSearchParams({ delta: String(delta) })
    if (coinRemark.value.trim()) {
      params.set('remark', coinRemark.value.trim())
    }
    await api(`/api/sys/users/${user.id}/coin?${params.toString()}`, { method: 'POST' })
    notify('蛙币已更新')
    await refreshUserViews()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    userBusy.value = false
  }
}

function coinSourceLabel(source: string): string {
  switch (source) {
    case 'REGISTER_BONUS':
      return '注册赠送'
    case 'ENTRY':
      return '开局底注'
    case 'SETTLE':
      return '对局结算'
    case 'REFUND':
      return '底注退回'
    case 'GAME_BET':
      return '游戏下注'
    case 'GAME_WIN':
      return '游戏派奖'
    case 'RECHARGE':
      return '充值到账'
    case 'ADMIN_ADJUST':
      return '后台调整'
    default:
      return source
  }
}

/* ---------------- 游戏管理 ---------------- */

const games = ref<AdminGameItem[]>([])
const lotteryIssues = ref<LotteryAdminIssue[]>([])
const rouletteRounds = ref<RouletteAdminRound[]>([])
const mahjongTables = ref<MahjongAdminTable[]>([])
const mahjongMatches = ref<MahjongAdminMatch[]>([])
const editingGame = ref<AdminGameItem | null>(null)
const gameForm = reactive({ enabled: true, minBet: 10, maxBet: 500, maxPayout: 100000 })
const gameBusy = ref(false)
const lotteryBusyNo = ref('')
const rouletteBusy = ref(false)

const activeGameCount = computed(() => games.value.filter((g) => g.enabled && !g.comingSoon).length)
const platformTotalBet = computed(() => games.value.reduce((s, g) => s + g.totalBet, 0))
const platformTotalPayout = computed(() => games.value.reduce((s, g) => s + g.totalPayout, 0))
const platformHouseNet = computed(() => games.value.reduce((s, g) => s + g.houseNet, 0))

async function loadGames() {
  try {
    const [gameRows, issueRows, roundRows, mjTableRows, mjMatchRows] = await Promise.all([
      api<AdminGameItem[]>('/api/admin/games'),
      api<LotteryAdminIssue[]>('/api/admin/lottery/issues?limit=15').catch(() => []),
      api<RouletteAdminRound[]>('/api/admin/roulette/rounds?limit=15').catch(() => []),
      api<MahjongAdminTable[]>('/api/admin/mahjong/tables').catch(() => []),
      api<MahjongAdminMatch[]>('/api/admin/mahjong/matches?limit=12').catch(() => [])
    ])
    games.value = gameRows
    lotteryIssues.value = issueRows
    rouletteRounds.value = roundRows
    mahjongTables.value = mjTableRows
    mahjongMatches.value = mjMatchRows
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function dissolveMahjongTable(tableId: string, roomCode: string) {
  if (!window.confirm(`确认解散麻将房 ${roomCode}？`)) {
    return
  }
  try {
    await api(`/api/admin/mahjong/tables/${encodeURIComponent(tableId)}/dissolve`, { method: 'POST' })
    notify(`麻将房 ${roomCode} 已解散`)
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function settleRouletteNow() {
  if (!window.confirm('确认立即封盘并结算当前轮盘局次？')) {
    return
  }
  rouletteBusy.value = true
  try {
    const res = await api<RouletteAdminRound>('/api/admin/roulette/round/settle-now', { method: 'POST' })
    notify(`轮盘第 ${res.roundNo} 局已开奖结算（落点 ${res.winningNumber}）`)
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    rouletteBusy.value = false
  }
}

async function drawLotteryNow(issueNo: string) {
  if (!window.confirm(`确认立即提前开奖第 ${issueNo} 期并派奖？`)) {
    return
  }
  lotteryBusyNo.value = issueNo
  try {
    await api(`/api/admin/lottery/issues/${encodeURIComponent(issueNo)}/draw-now`, { method: 'POST' })
    notify(`第 ${issueNo} 期已开奖并完成派奖`)
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    lotteryBusyNo.value = ''
  }
}

function startEditGame(item: AdminGameItem) {
  editingGame.value = item
  gameForm.enabled = item.enabled
  gameForm.minBet = item.minBet
  gameForm.maxBet = item.maxBet
  gameForm.maxPayout = item.maxPayout
}

async function saveGameConfig() {
  if (!editingGame.value) return
  gameBusy.value = true
  try {
    await api(`/api/admin/games/${encodeURIComponent(editingGame.value.gameCode)}`, {
      method: 'PUT',
      body: JSON.stringify({
        enabled: gameForm.enabled,
        minBet: Number(gameForm.minBet),
        maxBet: Number(gameForm.maxBet),
        maxPayout: Number(gameForm.maxPayout)
      })
    })
    notify(`已更新「${editingGame.value.name}」配置`)
    editingGame.value = null
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    gameBusy.value = false
  }
}

async function resetUserPassword(user: SysUser) {
  if (!window.confirm(`确认向 ${user.nickname} 的绑定邮箱发送密码重置邮件？`)) {
    return
  }
  userBusy.value = true
  try {
    const result = await api<{ emailSent: boolean; maskedEmail: string }>(
      `/api/sys/users/${user.id}/reset-password`,
      { method: 'POST' }
    )
    resetNotice.value = result.emailSent
      ? `重置邮件已发送至 ${result.maskedEmail}，请让玩家查收并完成重置。`
      : '重置邮件发送失败，请稍后重试'
    notify('密码重置邮件已发送')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    userBusy.value = false
  }
}

/* ---------------- 牌桌管理 ---------------- */

const onlineTables = ref<OnlineTable[]>([])
const tableQuery = reactive({ keyword: '' })
const tableOffset = ref(0)
const TABLE_PAGE = 20

watch(
  () => tableQuery.keyword,
  () => {
    tableOffset.value = 0
  }
)

const filteredTables = computed(() => {
  const keyword = tableQuery.keyword.trim().toLowerCase()
  if (!keyword) return onlineTables.value
  return onlineTables.value.filter((table) =>
    table.roomCode.toLowerCase().includes(keyword)
    || table.seats.some((seat) => (seat.nickname ?? '').toLowerCase().includes(keyword))
  )
})

const pagedTables = computed(() =>
  filteredTables.value.slice(tableOffset.value, tableOffset.value + TABLE_PAGE)
)

async function loadTables() {
  try {
    onlineTables.value = await api<OnlineTable[]>('/api/sys/tables')
    tableOffset.value = 0
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function dissolveTable(table: OnlineTable) {
  if (!window.confirm(`确认解散牌桌 ${table.roomCode}？桌内玩家会被立即请出。`)) {
    return
  }
  try {
    await api(`/api/sys/tables/${table.id}/dissolve`, { method: 'POST' })
    notify('牌桌已解散')
    await loadTables()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

/* ---------------- 系统状态 ---------------- */

const systemInfo = ref<SystemInfo | null>(null)

async function loadSystem() {
  try {
    systemInfo.value = await api<SystemInfo>('/api/sys/system')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

function switchTab(next: Tab) {
  if (!canTab(next)) {
    notify('没有该页面的访问权限', 'error')
    return
  }
  tab.value = next
  if (next === 'games') loadGames()
  if ((next === 'policy' || next === 'preview') && !policyPlayersLoaded.value) loadPolicyPlayers('')
  if (next === 'users') loadUsers(0)
  if (next === 'tables') loadTables()
  if (next === 'system') loadSystem()
}

function roleLabel(value: string): string {
  const role = roleOptions.value.find((item) => item.code === value)
  if (role) {
    return role.name
  }
  return value === 'SUPER_ADMIN' ? '超级管理员'
    : value === 'ADMIN' ? '运营主管'
      : value === 'OPERATOR' ? '运营'
        : value === 'AUDITOR' ? '审计'
          : value === 'SUPPORT' ? '客服'
            : value === 'PLAYER' ? '玩家' : value
}

function currentDetail(): SysUser | null {
  return userDetail.value?.user ?? null
}

function saveRolesDetail() {
  const user = currentDetail()
  if (user) {
    saveUserRoles(user)
  }
}

function toggleBanDetail() {
  const user = currentDetail()
  if (user) {
    toggleBan(user)
  }
}

function saveCoinDetail() {
  const user = currentDetail()
  if (user) {
    saveCoin(user)
  }
}

function resetPasswordDetail() {
  const user = currentDetail()
  if (user) {
    resetUserPassword(user)
  }
}

function formatUptime(seconds: number): string {
  if (seconds < 60) return `${seconds} 秒`
  if (seconds < 3600) return `${Math.floor(seconds / 60)} 分钟`
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} 小时 ${Math.floor((seconds % 3600) / 60)} 分`
  return `${Math.floor(seconds / 86400)} 天 ${Math.floor((seconds % 86400) / 3600)} 小时`
}

/* ---------------- 工具 ---------------- */

function percent(value: number): string {
  return (value * 100).toFixed(1) + '%'
}

function formatTime(value?: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(5, 16)
}

const tabTitle = computed(() => ({
  overview: '概览',
  games: '游戏管理',
  policy: '策略配置',
  preview: '命中预览',
  replay: '对局复盘',
  alerts: '分布告警',
  audit: '审计流水',
  users: '用户管理',
  tables: '牌桌管理',
  system: '系统状态',
  rbac: '角色权限'
}[tab.value]))

onMounted(async () => {
  if (!authed.value) {
    loadCaptcha()
    return
  }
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
    logout()
    notify(e instanceof Error ? e.message : '登录已过期', 'error')
    loadCaptcha()
  }
})

onUnmounted(() => {
  setUnauthorizedHandler(null)
  stopAutoRefresh()
  if (toastTimer) window.clearTimeout(toastTimer)
})
</script>

<template>
  <div v-if="!authed" class="login-mask">
    <div class="login-box">
      <div class="login-brand">
        <span class="mark"><i class="suit-mark"></i></span>
        <div>
          <h2>运营后台</h2>
          <p>发牌策略 · 审计 · 复盘</p>
        </div>
      </div>
      <input v-model="loginForm.username" placeholder="管理员账号" autocomplete="username" />
      <input v-model="loginForm.password" type="password" placeholder="密码" autocomplete="current-password" />
      <div class="captcha-row">
        <span class="captcha-question">{{ captchaQuestion || '加载中…' }}</span>
        <input
          v-model="loginForm.captchaAnswer"
          inputmode="numeric"
          placeholder="答案"
          @keyup.enter="doLogin"
        />
        <button class="captcha-refresh" type="button" title="换一题" @click="loadCaptcha">↻</button>
      </div>
      <button class="btn primary block" type="button" :disabled="loginBusy" @click="doLogin">
        {{ loginBusy ? '登录中…' : '登录' }}
      </button>
      <p v-if="loginError" class="alert">{{ loginError }}</p>
      <p class="tip">仅拥有后台权限的角色可访问，具体菜单由 RBAC 权限决定。</p>
    </div>
  </div>

  <div v-else class="layout">
    <aside class="sidebar">
      <div class="brand">
        <span class="mark"><i class="suit-mark"></i></span>
        <div>
          <strong>运营后台</strong>
          <span>多游戏平台 · 统一管控</span>
        </div>
      </div>

      <nav class="menu">
        <button v-if="canAny('stats:read', 'hand:read')" :class="{ on: tab === 'overview' }" type="button" @click="switchTab('overview')">概览</button>
        <button v-if="can('stats:read')" :class="{ on: tab === 'games' }" type="button" @click="switchTab('games')">游戏管理</button>
        <button v-if="can('policy:read')" :class="{ on: tab === 'policy' }" type="button" @click="switchTab('policy')">策略配置</button>
        <button v-if="can('policy:read')" :class="{ on: tab === 'preview' }" type="button" @click="switchTab('preview')">命中预览</button>
        <button v-if="can('hand:read')" :class="{ on: tab === 'replay' }" type="button" @click="switchTab('replay')">对局复盘</button>
        <button v-if="can('alert:read')" :class="{ on: tab === 'alerts' }" type="button" @click="switchTab('alerts')">分布告警</button>
        <button v-if="can('audit:read')" :class="{ on: tab === 'audit' }" type="button" @click="switchTab('audit')">审计流水</button>
        <template v-if="canAny('user:read', 'table:read', 'system:info', 'role:manage')">
          <div class="menu-sep">管理</div>
          <button v-if="can('user:read')" :class="{ on: tab === 'users' }" type="button" @click="switchTab('users')">用户管理</button>
          <button v-if="can('table:read')" :class="{ on: tab === 'tables' }" type="button" @click="switchTab('tables')">牌桌管理</button>
          <button v-if="can('system:info')" :class="{ on: tab === 'system' }" type="button" @click="switchTab('system')">系统状态</button>
          <button v-if="can('role:manage')" :class="{ on: tab === 'rbac' }" type="button" @click="switchTab('rbac')">角色权限</button>
        </template>
      </nav>

      <div v-if="can('stats:read')" class="side-status">
        <div class="side-row">
          <span>干预总开关</span>
          <em :class="stats?.killSwitchEnabled ? 'warn' : 'ok'">
            {{ stats?.killSwitchEnabled ? '开启' : '关闭' }}
          </em>
        </div>
        <div class="side-row">
          <span>生效策略</span>
          <em>{{ stats?.activePolicies ?? 0 }}</em>
        </div>
      </div>

      <div class="side-foot">
        <button class="btn ghost block" type="button" @click="logout()">退出登录</button>
      </div>
    </aside>

    <main class="main">
      <header class="page-head">
        <div>
          <h1>{{ tabTitle }}</h1>
          <p class="sub">所有发牌干预都留痕，可回溯、可关闭</p>
        </div>
        <div class="head-actions">
          <label class="switch">
            <input v-model="autoRefresh" type="checkbox" />
            自动刷新
          </label>
          <button v-if="can('system:config')" class="btn danger" type="button" @click="toggleKillSwitch">
            {{ stats?.killSwitchEnabled ? '一键关闭干预' : '恢复发牌干预' }}
          </button>
        </div>
      </header>

      <div v-if="loading && tab === 'overview' && can('stats:read') && !stats" class="skeleton-grid">
        <div v-for="n in 4" :key="n" class="skeleton"></div>
      </div>

      <template v-else>
        <template v-if="tab === 'overview'">
          <section class="kpis">
            <div class="kpi">
              <span>对局总数</span>
              <strong>{{ stats?.hands ?? '—' }}</strong>
              <em :class="handDelta >= 0 ? 'up' : 'down'">
                今日 {{ todayHands }} 局 {{ handDelta >= 0 ? '↑' : '↓' }}{{ Math.abs(handDelta) }}
              </em>
            </div>
            <div class="kpi">
              <span>发牌记录</span>
              <strong>{{ stats?.sessions ?? '—' }}</strong>
              <em>覆盖 {{ stats?.hands ?? 0 }} 局</em>
            </div>
            <div class="kpi">
              <span>被干预局</span>
              <strong>{{ stats?.syntheticSessions ?? '—' }}</strong>
              <em>占比 {{ syntheticRate.toFixed(2) }}%</em>
            </div>
            <div class="kpi">
              <span>出牌流水</span>
              <strong>{{ stats?.plays ?? '—' }}</strong>
              <em>生效策略 {{ stats?.activePolicies ?? 0 }} 条</em>
            </div>
          </section>

          <section class="card">
            <header class="card-head">
              <h2>近 7 日趋势</h2>
              <div class="legend">
                <span class="dot total"></span>对局
                <span class="dot synth"></span>被干预
              </div>
            </header>
            <div class="chart">
              <div v-for="point in trend" :key="point.date" class="chart-col">
                <div class="chart-track">
                  <span class="chart-value">{{ point.hands }}</span>
                  <div v-if="point.hands > 0" class="bar" :style="{ height: barHeight(point.hands) }">
                    <div class="bar-synth" :style="{ height: synthHeight(point) }"></div>
                  </div>
                  <span v-else class="bar-empty">·</span>
                </div>
                <span class="chart-label">{{ shortDate(point.date) }}</span>
              </div>
              <p v-if="!trend.length" class="empty">暂无数据</p>
            </div>
          </section>

          <section class="split">
            <div class="card">
              <header class="card-head">
                <h2>最近对局</h2>
                <button v-if="can('hand:read')" class="btn mini" type="button" @click="switchTab('replay')">查看全部</button>
              </header>
              <table>
                <thead>
                  <tr>
                    <th>对局</th>
                    <th>玩家</th>
                    <th>状态</th>
                    <th>时间</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="hand in hands.slice(0, 6)" :key="hand.id" class="clickable" @click="openReplay(hand.id)">
                    <td class="mono">#{{ hand.id.slice(-8) }}</td>
                    <td>{{ hand.players ?? '—' }}</td>
                    <td>
                      <span :class="['tag', hand.synthetic_count > 0 ? 'warn' : 'muted']">
                        {{ hand.status }}{{ hand.synthetic_count > 0 ? ' · 干预' : '' }}
                      </span>
                    </td>
                    <td class="mono">{{ formatTime(hand.started_at) }}</td>
                  </tr>
                  <tr v-if="!hands.length">
                    <td colspan="4" class="empty">还没有对局</td>
                  </tr>
                </tbody>
              </table>
            </div>

            <div class="card">
              <header class="card-head">
                <h2>最近操作</h2>
                <button v-if="can('audit:read')" class="btn mini" type="button" @click="switchTab('audit')">查看全部</button>
              </header>
              <table>
                <thead>
                  <tr>
                    <th>时间</th>
                    <th>动作</th>
                    <th>操作人</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="item in audit.items.slice(0, 6)" :key="item.id">
                    <td class="mono">{{ formatTime(item.created_at) }}</td>
                    <td><span class="tag muted">{{ item.action }}</span></td>
                    <td>{{ item.actor }}</td>
                  </tr>
                  <tr v-if="!audit.items.length">
                    <td colspan="3" class="empty">暂无记录</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>
        </template>

        <template v-if="tab === 'games'">
          <section class="kpis">
            <div class="kpi">
              <span>已开放游戏</span>
              <strong>{{ activeGameCount }} / {{ games.length }}</strong>
            </div>
            <div class="kpi">
              <span>累计下注流水</span>
              <strong>{{ platformTotalBet }}</strong>
            </div>
            <div class="kpi">
              <span>累计派奖总额</span>
              <strong>{{ platformTotalPayout }}</strong>
            </div>
            <div class="kpi">
              <span>平台净盈亏</span>
              <strong>{{ platformHouseNet }}</strong>
            </div>
          </section>

          <section class="card">
            <header class="card-head">
              <h2>多游戏统一目录与限额</h2>
              <button class="btn mini" type="button" @click="loadGames">刷新</button>
            </header>
            <table>
              <thead>
                <tr>
                  <th>游戏</th>
                  <th>状态</th>
                  <th>单局下注限额</th>
                  <th>单局封顶</th>
                  <th>局数 / 人数</th>
                  <th>总下注 / 总派奖</th>
                  <th>实测 RTP</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in games" :key="item.gameCode">
                  <td>
                    <strong>{{ item.name }}</strong>
                    <div class="mono" style="font-size: 11px; opacity: 0.7">{{ item.gameCode }} · {{ item.category }}</div>
                  </td>
                  <td>
                    <span v-if="item.comingSoon" class="tag muted">即将上线</span>
                    <span v-else class="tag" :class="item.enabled ? 'on' : 'warn'">
                      {{ item.enabled ? '开放中' : '已暂停' }}
                    </span>
                  </td>
                  <td class="mono">{{ item.minBet }} ~ {{ item.maxBet }}</td>
                  <td class="mono">{{ item.maxPayout }}</td>
                  <td class="mono">{{ item.rounds }} 局 / {{ item.uniquePlayers }} 人</td>
                  <td class="mono">{{ item.totalBet }} / {{ item.totalPayout }}</td>
                  <td class="mono">{{ item.totalBet > 0 ? `${item.actualRtp}%` : '—' }}</td>
                  <td class="right nowrap">
                    <button
                      v-if="can('system:config')"
                      class="btn mini"
                      type="button"
                      @click="startEditGame(item)"
                    >
                      调整限额
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>

            <div v-if="editingGame" style="margin-top: 16px; padding: 14px; border: 1px solid rgba(255,255,255,0.12); border-radius: 10px;">
              <h3 style="margin: 0 0 10px; font-size: 14px;">编辑「{{ editingGame.name }}（{{ editingGame.gameCode }}）」</h3>
              <div class="filters" style="flex-wrap: wrap;">
                <label class="switch">
                  <input v-model="gameForm.enabled" type="checkbox" />
                  开放游玩
                </label>
                <label style="font-size: 12px;">
                  最小下注
                  <input v-model.number="gameForm.minBet" type="number" min="1" class="search" style="width: 96px;" />
                </label>
                <label style="font-size: 12px;">
                  最大下注
                  <input v-model.number="gameForm.maxBet" type="number" min="1" class="search" style="width: 106px;" />
                </label>
                <label style="font-size: 12px;">
                  单局最高赔付
                  <input v-model.number="gameForm.maxPayout" type="number" min="1" class="search" style="width: 120px;" />
                </label>
                <button class="btn mini primary" type="button" :disabled="gameBusy" @click="saveGameConfig">保存配置</button>
                <button class="btn mini" type="button" :disabled="gameBusy" @click="editingGame = null">取消</button>
              </div>
            </div>
          </section>

          <section class="card" style="margin-top: 16px;">
            <header class="card-head">
              <h2>幸运双色球 · 期号与开奖管理</h2>
              <button class="btn mini" type="button" @click="loadGames">刷新</button>
            </header>
            <table>
              <thead>
                <tr>
                  <th>期号</th>
                  <th>状态</th>
                  <th>封盘 / 开奖时间</th>
                  <th>开奖号码</th>
                  <th>注数 / 获奖</th>
                  <th>总投注 / 总派奖</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="issue in lotteryIssues" :key="issue.issueId">
                  <td class="mono">{{ issue.issueNo }}</td>
                  <td>
                    <span class="tag" :class="issue.status === 'OPEN' ? 'on' : 'muted'">{{ issue.status }}</span>
                  </td>
                  <td class="mono">{{ formatTime(issue.closeAt) }} / {{ formatTime(issue.drawAt) }}</td>
                  <td class="mono">
                    <template v-if="issue.redBalls?.length">
                      {{ issue.redBalls.map((n) => String(n).padStart(2, '0')).join(' ') }} + {{ String(issue.blueBall ?? 0).padStart(2, '0') }}
                    </template>
                    <template v-else>待开奖</template>
                  </td>
                  <td class="mono">{{ issue.ticketCount }} / {{ issue.winnerCount }}</td>
                  <td class="mono">{{ issue.totalBet }} / {{ issue.totalPayout }}</td>
                  <td class="right nowrap">
                    <button
                      v-if="issue.status === 'OPEN' && can('system:config')"
                      class="btn mini primary"
                      type="button"
                      :disabled="lotteryBusyNo === issue.issueNo"
                      @click="drawLotteryNow(issue.issueNo)"
                    >
                      {{ lotteryBusyNo === issue.issueNo ? '开奖中…' : '立即开奖' }}
                    </button>
                  </td>
                </tr>
                <tr v-if="!lotteryIssues.length">
                  <td colspan="7" class="empty">暂无双色球期号数据</td>
                </tr>
              </tbody>
            </table>
          </section>

          <section class="card" style="margin-top: 16px;">
            <header class="card-head">
              <h2>幸运轮盘 · 实时局次管理</h2>
              <div class="filters">
                <button
                  v-if="can('system:config')"
                  class="btn mini primary"
                  type="button"
                  :disabled="rouletteBusy"
                  @click="settleRouletteNow"
                >
                  {{ rouletteBusy ? '结算中…' : '立即结算当前局' }}
                </button>
                <button class="btn mini" type="button" @click="loadGames">刷新</button>
              </div>
            </header>
            <table>
              <thead>
                <tr>
                  <th>局次</th>
                  <th>状态</th>
                  <th>开奖落点</th>
                  <th>押注笔数 / 获奖</th>
                  <th>总押注 / 总派奖</th>
                  <th>结算时间</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="r in rouletteRounds" :key="r.roundId">
                  <td class="mono">{{ r.roundNo }}</td>
                  <td>
                    <span class="tag" :class="r.status === 'BETTING' ? 'on' : 'muted'">{{ r.status }}</span>
                  </td>
                  <td class="mono">
                    <template v-if="r.winningNumber !== null && r.winningNumber !== undefined">
                      {{ r.winningNumber }}（{{ r.winningColor }}）
                    </template>
                    <template v-else>等待封盘</template>
                  </td>
                  <td class="mono">{{ r.betCount }} / {{ r.winnerCount }}</td>
                  <td class="mono">{{ r.totalBet }} / {{ r.totalPayout }}</td>
                  <td class="mono">{{ formatTime(r.settledAt) }}</td>
                </tr>
                <tr v-if="!rouletteRounds.length">
                  <td colspan="6" class="empty">暂无轮盘局次数据</td>
                </tr>
              </tbody>
            </table>
          </section>

          <section class="card" style="margin-top: 16px;">
            <header class="card-head">
              <h2>欢乐麻将 · 在线牌桌与近期对局</h2>
              <button class="btn mini" type="button" @click="loadGames">刷新</button>
            </header>
            <table>
              <thead>
                <tr>
                  <th>房号</th>
                  <th>类型</th>
                  <th>状态</th>
                  <th>局数</th>
                  <th>底分</th>
                  <th>人数 / 真人</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="t in mahjongTables" :key="t.tableId">
                  <td class="mono">{{ t.roomCode }}</td>
                  <td>{{ t.practice ? '人机练习' : '真人场' }}</td>
                  <td><span class="tag" :class="t.status === 'PLAYING' ? 'on' : 'muted'">{{ t.status }}</span></td>
                  <td class="mono">第 {{ t.roundNo }} 局</td>
                  <td class="mono">{{ t.baseScore }}</td>
                  <td class="mono">{{ t.occupied }}/4 ({{ t.humans }})</td>
                  <td class="right nowrap">
                    <button
                      v-if="can('table:dissolve')"
                      class="btn mini danger"
                      type="button"
                      @click="dissolveMahjongTable(t.tableId, t.roomCode)"
                    >
                      解散
                    </button>
                  </td>
                </tr>
                <tr v-if="!mahjongTables.length">
                  <td colspan="7" class="empty">当前没有在线麻将桌</td>
                </tr>
              </tbody>
            </table>

            <table v-if="mahjongMatches.length" style="margin-top: 14px;">
              <thead>
                <tr>
                  <th>房号 / 局数</th>
                  <th>模式</th>
                  <th>胡牌方式</th>
                  <th>番型 / 倍数</th>
                  <th>结束时间</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="m in mahjongMatches" :key="m.id">
                  <td class="mono">{{ m.roomCode }} · 第 {{ m.roundNo }} 局</td>
                  <td>{{ m.practice ? '练习' : `底分 ${m.baseScore}` }}</td>
                  <td class="mono">{{ m.winType }}</td>
                  <td>{{ m.fanSummary || '平胡' }} (×{{ m.multiplier }})</td>
                  <td class="mono">{{ formatTime(m.endedAt) }}</td>
                </tr>
              </tbody>
            </table>
          </section>
        </template>

        <template v-if="tab === 'policy'">
          <div class="policy-intro">
            只需 3 步就能配置一条发牌规则：<strong>① 选给谁发</strong> → <strong>② 设概率</strong> → <strong>③ 选牌有多好</strong>。其余防刷与底层参数已设好默认值。
          </div>

          <section class="card">
            <header class="card-head">
              <h2>已配置的发牌规则</h2>
              <div class="filters">
                <input v-model="policyFilter.keyword" class="search" placeholder="搜索规则名 / 对象" />
                <select v-model="policyFilter.status">
                  <option value="ALL">全部状态</option>
                  <option value="ACTIVE">生效中</option>
                  <option value="PAUSED">已停用</option>
                </select>
                <button v-if="can('policy:write')" class="btn mini primary" type="button" @click="startCreatePolicy">
                  + 新建规则
                </button>
              </div>
            </header>
            <table>
              <thead>
                <tr>
                  <th>给谁发</th>
                  <th>拿到好牌概率</th>
                  <th>好牌程度</th>
                  <th>频率限制</th>
                  <th>状态</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="policy in filteredPolicies" :key="policy.id">
                  <td>
                    <div>{{ formatPolicyTarget(policy) }}</div>
                    <div class="sub-meta">{{ policy.name }} · #{{ policy.id }}</div>
                  </td>
                  <td>
                    <div class="mono">{{ percent(policy.hitRate ?? 1) }}</div>
                    <div class="sub-meta">{{ hitOutOfTenLabel((policy.hitRate ?? 1) * 100) }}</div>
                  </td>
                  <td>
                    <div>{{ strengthLevelLabel(policy.targetWinrateMin, policy.targetWinrateMax) }}</div>
                    <div class="sub-meta mono">胜率 {{ percent(policy.targetWinrateMin) }} ~ {{ percent(policy.targetWinrateMax) }}</div>
                  </td>
                  <td>
                    <div>{{ formatFreqText(policy.cooldownWindow, policy.cooldownMax) }}</div>
                    <div class="sub-meta">单人日上限 {{ policy.dailyQuota }} 次</div>
                  </td>
                  <td>
                    <span :class="['tag', policy.active ? 'on' : 'off']">
                      {{ policy.active ? '生效中' : '已停用' }}
                    </span>
                  </td>
                  <td class="right nowrap">
                    <button v-if="can('policy:write')" class="btn mini" type="button" @click="editPolicy(policy)">编辑</button>
                    <button
                      v-if="can('policy:write')"
                      class="btn mini"
                      type="button"
                      @click="changeStatus(policy, policy.active ? 'PAUSED' : 'ACTIVE')"
                    >
                      {{ policy.active ? '停用' : '启用' }}
                    </button>
                  </td>
                </tr>
                <tr v-if="!filteredPolicies.length">
                  <td colspan="6" class="empty">还没有配置规则，直接在下方 3 步创建一条即可</td>
                </tr>
              </tbody>
            </table>
          </section>

          <section v-if="can('policy:write')" ref="policyFormCardRef" class="card">
            <header class="card-head">
              <h2>{{ editingId ? `修改规则 #${editingId}` : '3 步配置发牌规则' }}</h2>
              <span class="badge muted">同对象规则不能同时启用两份</span>
            </header>

            <p v-if="formError" class="alert">{{ formError }}</p>

            <div class="policy-section">
              <div class="section-title">第 1 步：给谁发好牌？</div>
              <div class="step-cards">
                <button
                  type="button"
                  :class="['choice-card', { active: form.targetType === 'NEWBIE' }]"
                  @click="selectTargetType('NEWBIE')"
                >
                  <div class="choice-top">
                    <strong>新手玩家</strong>
                    <span class="choice-badge">前 N 局</span>
                  </div>
                  <p>刚注册不久的新手前几局照顾一下</p>
                </button>
                <button
                  type="button"
                  :class="['choice-card', { active: form.targetType === 'USER' }]"
                  @click="selectTargetType('USER')"
                >
                  <div class="choice-top">
                    <strong>指定玩家</strong>
                    <span class="choice-badge">点选</span>
                  </div>
                  <p>从账号列表勾选特定玩家生效</p>
                </button>
                <button
                  type="button"
                  :class="['choice-card', { active: form.targetType === 'ALL' }]"
                  @click="selectTargetType('ALL')"
                >
                  <div class="choice-top">
                    <strong>全部玩家</strong>
                    <span class="choice-badge">全服</span>
                  </div>
                  <p>大厅所有真人玩家统一按概率生效</p>
                </button>
              </div>

              <div v-if="form.targetType === 'NEWBIE'" class="newbie-quick">
                <span class="preset-label">保护局数：</span>
                <button
                  v-for="n in newbieQuickGames"
                  :key="n"
                  type="button"
                  :class="['btn mini pill-btn', { active: String(form.targetValue) === String(n) }]"
                  @click="form.targetValue = String(n)"
                >
                  前 {{ n }} 局
                </button>
                <label class="inline-num">
                  自定义前
                  <input v-model="form.targetValue" type="number" min="1" />
                  局
                </label>
              </div>

              <div v-else-if="form.targetType === 'USER'" class="player-picker">
                <div class="picker-head">
                  <span class="picker-title">勾选生效玩家（已选 {{ selectedPlayerIds.length }} 位）</span>
                  <button
                    v-if="selectedPlayerIds.length"
                    class="btn mini ghost"
                    type="button"
                    @click="clearSelectedPlayers"
                  >
                    清空已选
                  </button>
                </div>

                <div class="selected-players">
                  <span v-for="id in selectedPlayerIds" :key="id" class="player-chip">
                    <span>{{ formatPlayerChip(id) }}</span>
                    <button type="button" class="chip-close" @click="removeSelectedPlayer(id)">×</button>
                  </span>
                  <span v-if="!selectedPlayerIds.length" class="field-hint">
                    请在下方点击玩家名字勾选（支持多选）
                  </span>
                </div>

                <div class="picker-toolbar">
                  <input
                    v-model="policyPlayerKeyword"
                    placeholder="搜索玩家昵称 / 用户名 / ID"
                    @keyup.enter="loadPolicyPlayers()"
                  />
                  <button class="btn mini" type="button" :disabled="policyPlayersLoading" @click="loadPolicyPlayers()">
                    {{ policyPlayersLoading ? '加载中...' : '搜索' }}
                  </button>
                </div>

                <div class="picker-list">
                  <button
                    v-for="player in policyPlayers"
                    :key="player.id"
                    type="button"
                    :class="['picker-item', { selected: selectedPlayerIds.includes(player.id) }]"
                    @click="togglePlayerSelection(player)"
                  >
                    <span class="picker-check">{{ selectedPlayerIds.includes(player.id) ? '✓' : '' }}</span>
                    <span class="picker-main">
                      <strong>{{ player.nickname }}</strong>
                      <span class="mono">@{{ player.username }} · #{{ player.id }}</span>
                    </span>
                    <span class="picker-meta">
                      <span v-if="player.status === 'BANNED'" class="tag warn">封禁</span>
                      <span class="mono">蛙币 {{ player.coin }}</span>
                    </span>
                  </button>
                  <div v-if="!policyPlayersLoading && !policyPlayers.length" class="empty">
                    没有找到匹配的账号，请更换关键词再搜
                  </div>
                </div>
              </div>

              <p v-else class="all-hint">✓ 已选择对全部斗地主玩家生效，无需额外填写。</p>
            </div>

            <div class="policy-section">
              <div class="section-title">第 2 步：多大概率拿到好牌？</div>
              <div class="prob-hero">
                <strong class="prob-num">{{ form.hitRatePct }}%</strong>
                <span>{{ hitPerTenText }}</span>
              </div>

              <div class="quick-pills">
                <button
                  v-for="opt in probQuickOptions"
                  :key="opt.value"
                  type="button"
                  :class="['btn mini pill-btn', { active: Number(form.hitRatePct) === opt.value }]"
                  @click="form.hitRatePct = opt.value"
                >
                  {{ opt.label }}
                </button>
              </div>

              <div class="range-row">
                <input v-model.number="form.hitRatePct" type="range" min="1" max="100" step="1" />
                <input v-model.number="form.hitRatePct" class="pct-input" type="number" min="1" max="100" step="1" />
                <span class="unit">%</span>
              </div>

              <div class="quick-pills freq-row">
                <span class="preset-label">防连刷：</span>
                <button
                  v-for="preset in freqPresets"
                  :key="preset.key"
                  type="button"
                  :class="['btn mini pill-btn', { active: activeFreqKey === preset.key }]"
                  @click="selectFreqPreset(preset)"
                >
                  {{ preset.label }}
                </button>
              </div>
            </div>

            <div class="policy-section">
              <div class="section-title">第 3 步：牌好到什么程度？</div>
              <div class="step-cards">
                <button
                  v-for="tier in strengthTiers"
                  :key="tier.key"
                  type="button"
                  :class="['choice-card', { active: activeStrengthKey === tier.key }]"
                  @click="selectStrengthTier(tier)"
                >
                  <div class="choice-top">
                    <strong>{{ tier.label }}</strong>
                    <span class="choice-badge">{{ tier.badge }}</span>
                  </div>
                  <p>{{ tier.desc }}</p>
                </button>
              </div>
            </div>

            <div class="policy-summary-box">
              <div class="summary-title">最终效果预览</div>
              <p>{{ policySummary }}</p>
            </div>

            <div class="form-foot">
              <label class="inline-check">
                <input v-model="policyActiveChecked" type="checkbox" />
                <span>保存后立即生效</span>
              </label>
              <button class="btn primary" type="button" :disabled="savingPolicy" @click="savePolicy">
                {{ savingPolicy ? '保存中...' : (editingId ? '保存修改' : (policyActiveChecked ? '保存并生效' : '保存为停用')) }}
              </button>
              <button v-if="editingId" class="btn" type="button" :disabled="savingPolicy" @click="resetForm">取消编辑</button>
            </div>

            <div class="policy-section advanced-box">
              <button class="advanced-toggle" type="button" @click="showAdvancedPolicy = !showAdvancedPolicy">
                <span>高级微调（一般不用改）</span>
                <span class="advanced-brief">
                  胜率 {{ form.winrateMinPct }}%~{{ form.winrateMaxPct }}% · 换牌 ≤{{ form.maxSwaps }} 张 · {{ formatFreqText(form.cooldownWindow, form.cooldownMax) }}
                  <strong>{{ showAdvancedPolicy ? '收起 ▲' : '展开 ▼' }}</strong>
                </span>
              </button>

              <div v-if="showAdvancedPolicy" class="form-grid advanced-grid">
                <label>
                  规则名称（可留空自动生成）
                  <input v-model="form.name" :placeholder="autoPolicyName" />
                </label>
                <label>
                  期望胜率下限（%）
                  <input v-model.number="form.winrateMinPct" type="number" min="0" max="100" step="1" />
                </label>
                <label>
                  期望胜率上限（%）
                  <input v-model.number="form.winrateMaxPct" type="number" min="0" max="100" step="1" />
                </label>
                <label>
                  单局最多换牌（张）
                  <input v-model.number="form.maxSwaps" type="number" min="0" max="17" />
                </label>
                <label>
                  冷却窗口（局）
                  <input v-model.number="form.cooldownWindow" type="number" min="1" />
                </label>
                <label>
                  窗口内最多命中（次）
                  <input v-model.number="form.cooldownMax" type="number" min="0" />
                </label>
                <label>
                  单玩家每日上限（次）
                  <input v-model.number="form.dailyQuota" type="number" min="0" />
                </label>
                <label>
                  优先级（数字越小越优先）
                  <input v-model.number="form.priority" type="number" min="0" />
                </label>
                <label>
                  适用游戏
                  <select v-model="form.gameCode">
                    <option value="ddzz">斗地主 (ddzz)</option>
                    <option v-if="form.gameCode && form.gameCode !== 'ddzz'" :value="form.gameCode">
                      {{ form.gameCode }}
                    </option>
                  </select>
                </label>
              </div>
            </div>
          </section>
        </template>

        <template v-if="tab === 'preview'">
          <section class="card">
            <header class="card-head">
              <h2>命中预览</h2>
            </header>
            <p class="desc">选择玩家（或输入用户 ID）与已打局数，模拟计算该玩家开局时会命中哪条发牌策略。</p>
            <p v-if="previewError" class="alert">{{ previewError }}</p>
            <div class="form-grid policy-grid-3">
              <label>
                选择已有玩家
                <select v-model="previewForm.userId">
                  <option value="">请从列表选择或右侧手填</option>
                  <option v-for="player in policyPlayers" :key="player.id" :value="player.id">
                    {{ player.nickname }} (@{{ player.username }} · #{{ player.id }})
                  </option>
                </select>
              </label>
              <label>用户 ID<input v-model.trim="previewForm.userId" placeholder="正整数用户 ID" /></label>
              <label>已打局数<input v-model.number="previewForm.totalGames" type="number" min="0" /></label>
            </div>
            <button class="btn primary" type="button" @click="runPreview">计算</button>

            <div v-if="preview" class="result-box" :class="{ hit: preview.hit }">
              <template v-if="preview.hit">
                <p class="result-title">
                  命中 <strong>{{ preview.policyName }}</strong>
                  <span class="mono">#{{ preview.policyId }}</span>
                </p>
                <div class="winrate-bar">
                  <span>{{ percent(preview.targetWinrate?.[0] ?? 0) }}</span>
                  <div class="winrate-track">
                    <div
                      class="winrate-fill"
                      :style="{
                        left: `${(preview.targetWinrate?.[0] ?? 0) * 100}%`,
                        width: `${((preview.targetWinrate?.[1] ?? 0) - (preview.targetWinrate?.[0] ?? 0)) * 100}%`
                      }"
                    ></div>
                  </div>
                  <span>{{ percent(preview.targetWinrate?.[1] ?? 0) }}</span>
                </div>
                <p class="result-line">拿到好牌概率 {{ percent(preview.hitRate ?? 1) }} · 最多置换 {{ preview.maxSwaps }} 张牌</p>
              </template>
              <p v-else class="result-title">不会命中任何策略，本局纯随机发牌</p>
              <p class="tip">
                总开关：{{ preview.killSwitchEnabled ? '开启（正常按策略生效）' : '已关闭（所有策略暂停，全部纯随机发牌）' }}
              </p>
            </div>
          </section>
        </template>

        <template v-if="tab === 'replay'">
          <section class="split replay-split">
            <div class="card list-card">
              <header class="card-head">
                <h2>对局列表</h2>
                <span class="badge muted">{{ handTotal }} 局</span>
              </header>
              <ul class="hand-list">
                <li
                  v-for="hand in hands"
                  :key="hand.id"
                  :class="{ active: hand.id === selectedHandId }"
                  @click="openReplay(hand.id)"
                >
                  <div class="hand-main">
                    <span class="mono">#{{ hand.id.slice(-8) }}</span>
                    <span class="tag" :class="hand.synthetic_count > 0 ? 'warn' : 'muted'">
                      {{ hand.status }}
                    </span>
                  </div>
                  <p class="hand-sub">{{ hand.players ?? '无玩家' }}</p>
                  <p class="hand-sub mono">{{ formatTime(hand.started_at) }} · 第 {{ hand.round_no }} 局</p>
                </li>
                <li v-if="!hands.length" class="empty">还没有对局</li>
              </ul>
              <div class="pager">
                <button class="btn mini" type="button" :disabled="handOffset === 0" @click="loadHands(Math.max(0, handOffset - HAND_PAGE))">
                  上一页
                </button>
                <span class="mono">{{ handTotal ? handOffset + 1 : 0 }} - {{ Math.min(handOffset + HAND_PAGE, handTotal) }}</span>
                <button
                  class="btn mini"
                  type="button"
                  :disabled="handOffset + HAND_PAGE >= handTotal"
                  @click="loadHands(handOffset + HAND_PAGE)"
                >
                  下一页
                </button>
              </div>
            </div>

            <div class="card">
              <header class="card-head">
                <h2>牌局还原</h2>
                <span v-if="replay" class="badge muted">对局 #{{ replay.handId }}</span>
              </header>

              <div v-if="!replay" class="empty big">
                从左侧选择一局，或用下方的对局 ID 直接打开
              </div>

              <template v-else>
                <div class="meta-grid">
                  <div><span>牌桌</span><em>{{ replay.tableId }}</em></div>
                  <div><span>局号</span><em>第 {{ replay.roundNo }} 局</em></div>
                  <div><span>置换</span><em>{{ replay.swaps.length }} 次</em></div>
                </div>

                <p class="seed-line"><span>种子</span><code>{{ replay.seed }}</code></p>
                <p class="seed-line"><span>承诺</span><code>{{ replay.commit }}</code></p>

                <div v-for="(hand, index) in replay.hands" :key="`${index}-seat`" class="hand-block">
                  <p class="hand-title">
                    {{ replaySeatLabel(index, replay) }}（座位 {{ index }}）
                    <span v-if="index === replay.landlordSeat" class="tag on">地主</span>
                  </p>
                  <div class="cards">
                    <span
                      v-for="(code, cardIndex) in hand"
                      :key="`${index}-${cardIndex}-${code}`"
                      class="mini-card"
                      :class="{ red: cardRed(code) }"
                    >
                      {{ cardText(code) }}
                    </span>
                  </div>
                </div>

                <div class="hand-block">
                  <p class="hand-title">底牌</p>
                  <div class="cards">
                    <span
                      v-for="(code, cardIndex) in replay.bottom"
                      :key="`bottom-${cardIndex}-${code}`"
                      class="mini-card"
                      :class="{ red: cardRed(code) }"
                    >
                      {{ cardText(code) }}
                    </span>
                  </div>
                </div>

                <div v-if="replay.swaps.length" class="hand-block">
                  <p class="hand-title">置换明细</p>
                  <ul class="swaps">
                    <li v-for="(swap, index) in replay.swaps" :key="index">
                      座位 {{ swap.targetSeat }} 的 <b>{{ cardText(swap.targetOut) }}</b> ⇄
                      {{ swap.donorSeat < 0 ? '底牌' : `座位 ${swap.donorSeat}` }} 的
                      <b>{{ cardText(swap.donorIn) }}</b>
                    </li>
                  </ul>
                </div>

                <div class="hand-block">
                  <p class="hand-title">
                    操作流水
                    <span class="tag muted">{{ replay.actions.length }}</span>
                  </p>
                  <ol v-if="replay.actions.length" class="action-timeline">
                    <li v-for="action in replay.actions" :key="action.seq">
                      <span class="mono seq">#{{ action.seq }}</span>
                      <span class="seat">{{ replaySeatLabel(action.seatNo, replay) }}</span>
                      <span class="detail">
                        <template v-if="action.playType === 'BID'">
                          {{ action.bidScore && action.bidScore > 0 ? `叫 ${action.bidScore} 分` : '不叫' }}
                        </template>
                        <template v-else-if="action.isPass">不出</template>
                        <template v-else>
                          <span
                            v-for="code in action.cards"
                            :key="`${action.seq}-${code}`"
                            class="mini-card"
                            :class="{ red: cardRed(code) }"
                          >
                            {{ cardText(code) }}
                          </span>
                        </template>
                      </span>
                      <i v-if="action.source !== 'HUMAN'" class="tag muted">
                        {{ action.source === 'BOT' ? '托管' : '超时' }}
                      </i>
                      <span class="mono time">{{ formatTime(action.createdAt) }}</span>
                    </li>
                  </ol>
                  <p v-else class="empty">该对局没有可展示的操作记录。</p>
                </div>
              </template>

              <div class="manual">
                <input v-model="selectedHandId" placeholder="输入对局 ID 直接打开" />
                <button class="btn mini" type="button" :disabled="!selectedHandId" @click="openReplay(selectedHandId)">
                  打开
                </button>
              </div>
            </div>
          </section>
        </template>

        <template v-if="tab === 'alerts'">
          <section class="card">
            <header class="card-head">
              <h2>手牌分布告警</h2>
              <div class="filters">
                <select v-model="alertFilter">
                  <option value="ALL">全部</option>
                  <option value="PRELIMINARY">初步（不足 30 局）</option>
                  <option value="CONFIRMED">确认（30 局以上）</option>
                </select>
                <button v-if="can('alert:run')" class="btn mini" type="button" @click="runMonitor">立即检测</button>
              </div>
            </header>
            <table>
              <thead>
                <tr>
                  <th>时间</th>
                  <th>玩家</th>
                  <th>样本</th>
                  <th>KS 统计量</th>
                  <th>p 值</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="alert in filteredAlerts" :key="alert.id">
                  <td class="mono">{{ formatTime(alert.created_at) }}</td>
                  <td>{{ alert.nickname ?? alert.user_id }}</td>
                  <td class="mono">{{ alert.sample_count }}</td>
                  <td class="mono">{{ Number(alert.ks_statistic).toFixed(3) }}</td>
                  <td class="mono">
                    {{ Number(alert.p_value).toFixed(4) }}
                    <span v-if="alert.sample_count < 30" class="tag off">初步</span>
                  </td>
                </tr>
                <tr v-if="!filteredAlerts.length">
                  <td colspan="5" class="empty">暂无异常，所有用户手牌分布与基线一致</td>
                </tr>
              </tbody>
            </table>
            <p class="tip">每天凌晨自动检测：样本不少于 10 局、p 值低于 0.01 时告警；少于 30 局标记为「初步」。</p>
          </section>
        </template>

        <template v-if="tab === 'users'">
          <section class="card">
            <header class="card-head">
              <h2>用户列表</h2>
              <div class="filters">
                <input
                  v-model="userQuery.keyword"
                  class="search"
                  placeholder="搜索用户名 / 昵称 / 邮箱 / ID"
                  @keyup.enter="loadUsers(0)"
                />
                <select v-model="userQuery.role" @change="loadUsers(0)">
                  <option value="">全部角色</option>
                  <option v-for="item in roleOptions" :key="item.code" :value="item.code">
                    {{ item.name }}
                  </option>
                </select>
                <select v-model="userQuery.status" @change="loadUsers(0)">
                  <option value="">全部状态</option>
                  <option value="ACTIVE">正常</option>
                  <option value="BANNED">已封禁</option>
                </select>
                <button class="btn mini" type="button" @click="loadUsers(0)">查询</button>
              </div>
            </header>
            <table>
              <thead>
                <tr>
                  <th>用户</th>
                  <th>邮箱</th>
                  <th>角色</th>
                  <th>状态</th>
                  <th>蛙币</th>
                  <th>最近登录</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="user in users" :key="user.id">
                  <td>
                    <div class="user-cell">
                      <span class="mini-avatar">{{ (user.nickname || user.username).slice(0, 1) }}</span>
                      <div class="user-meta">
                        <b>{{ user.nickname }}</b>
                        <em>@{{ user.username }} · {{ user.id }}</em>
                      </div>
                    </div>
                  </td>
                  <td class="mono">{{ user.email ?? '—' }}</td>
                  <td>
                    <span
                      v-for="roleCode in (user.roles?.length ? user.roles : [user.role])"
                      :key="roleCode"
                      class="tag"
                      :class="roleCode === 'PLAYER' ? 'muted' : 'on'"
                    >
                      {{ roleLabel(roleCode) }}
                    </span>
                  </td>
                  <td>
                    <span class="tag" :class="user.status === 'BANNED' ? 'warn' : 'off'">
                      {{ user.status === 'BANNED' ? '已封禁' : '正常' }}
                    </span>
                  </td>
                  <td class="mono"><img :src="coinIcon" class="coin-icon" alt="" />{{ user.coin }}</td>
                  <td class="mono">{{ formatTime(user.lastLoginAt) }}</td>
                  <td class="right nowrap">
                    <button class="btn mini" type="button" @click="openUser(user)">详情</button>
                    <button
                      v-if="can('user:write')"
                      class="btn mini"
                      :class="{ danger: user.status !== 'BANNED' }"
                      type="button"
                      :disabled="userBusy"
                      @click="toggleBan(user)"
                    >
                      {{ user.status === 'BANNED' ? '解封' : '封禁' }}
                    </button>
                  </td>
                </tr>
                <tr v-if="!users.length">
                  <td colspan="7" class="empty">没有符合条件的用户</td>
                </tr>
              </tbody>
            </table>
            <div class="pager">
              <button class="btn mini" type="button" :disabled="userOffset === 0" @click="loadUsers(Math.max(0, userOffset - USER_PAGE))">
                上一页
              </button>
              <span class="mono">{{ userTotal ? userOffset + 1 : 0 }} - {{ Math.min(userOffset + USER_PAGE, userTotal) }} / {{ userTotal }}</span>
              <button
                class="btn mini"
                type="button"
                :disabled="userOffset + USER_PAGE >= userTotal"
                @click="loadUsers(userOffset + USER_PAGE)"
              >
                下一页
              </button>
            </div>
          </section>
        </template>

        <template v-if="tab === 'tables'">
          <section class="card">
            <header class="card-head">
              <h2>在线牌桌</h2>
              <div class="filters">
                <input v-model="tableQuery.keyword" class="search" placeholder="搜索房间号 / 玩家" />
                <span class="badge muted">{{ filteredTables.length }} 桌</span>
                <button class="btn mini" type="button" @click="loadTables">刷新</button>
              </div>
            </header>
            <table>
              <thead>
                <tr>
                  <th>房间号</th>
                  <th>状态</th>
                  <th>局数</th>
                  <th>底分</th>
                  <th>座位</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="table in pagedTables" :key="table.id">
                  <td class="mono">{{ table.roomCode }}</td>
                  <td><span class="tag" :class="table.status === 'WAITING' ? 'muted' : 'on'">{{ table.status }}</span></td>
                  <td class="mono">第 {{ table.roundNo }} 局</td>
                  <td class="mono">{{ table.baseScore }}</td>
                  <td>
                    <div class="seat-chips">
                      <span v-for="seat in table.seats" :key="seat.seat" class="seat-chip" :class="{ on: seat.occupied }">
                        {{ seat.seat + 1 }} · {{ seat.occupied ? seat.nickname : '空' }}
                        <em v-if="seat.occupied && !seat.online">离线</em>
                      </span>
                    </div>
                  </td>
                  <td class="right nowrap">
                    <button v-if="can('table:dissolve')" class="btn mini danger" type="button" @click="dissolveTable(table)">解散</button>
                  </td>
                </tr>
                <tr v-if="!pagedTables.length">
                  <td colspan="6" class="empty">当前没有在线牌桌</td>
                </tr>
              </tbody>
            </table>
            <div class="pager">
              <button
                class="btn mini"
                type="button"
                :disabled="tableOffset === 0"
                @click="tableOffset = Math.max(0, tableOffset - TABLE_PAGE)"
              >
                上一页
              </button>
              <span class="mono">
                {{ filteredTables.length ? tableOffset + 1 : 0 }} -
                {{ Math.min(tableOffset + TABLE_PAGE, filteredTables.length) }} / {{ filteredTables.length }}
              </span>
              <button
                class="btn mini"
                type="button"
                :disabled="tableOffset + TABLE_PAGE >= filteredTables.length"
                @click="tableOffset = tableOffset + TABLE_PAGE"
              >
                下一页
              </button>
            </div>
            <p class="tip">解散会移除牌桌与快照，并通知桌内玩家；此操作不可恢复。</p>
          </section>
        </template>

        <template v-if="tab === 'system'">
          <section class="kpis">
            <div class="kpi">
              <span>运行时长</span>
              <strong class="small">{{ systemInfo ? formatUptime(systemInfo.uptimeSeconds) : '—' }}</strong>
            </div>
            <div class="kpi">
              <span>堆内存</span>
              <strong class="small">{{ systemInfo?.heapUsedMb ?? '—' }} / {{ systemInfo?.heapMaxMb ?? '—' }} MB</strong>
            </div>
            <div class="kpi">
              <span>在线牌桌</span>
              <strong>{{ systemInfo?.tablesOnline ?? '—' }}</strong>
            </div>
            <div class="kpi">
              <span>活跃线程</span>
              <strong>{{ systemInfo?.threads ?? '—' }}</strong>
            </div>
          </section>

          <section class="card">
            <header class="card-head">
              <h2>运行信息</h2>
              <button class="btn mini" type="button" @click="loadSystem">刷新</button>
            </header>
            <div class="meta-grid wide">
              <div><span>Java 版本</span><em>{{ systemInfo?.javaVersion ?? '—' }}</em></div>
              <div><span>超级管理员</span><em>{{ systemInfo?.superAdmins ?? '—' }} 人</em></div>
              <div><span>角色体系</span><em>RBAC 角色与权限</em></div>
            </div>
            <p class="tip">
              后台接口按角色权限矩阵校验；角色、权限和封禁状态每次请求都会回查数据库，变更立即生效。
            </p>
          </section>
        </template>

        <template v-if="tab === 'rbac' && can('role:manage')">
          <RbacPanel @changed="loadRoleOptions" />
        </template>

        <template v-if="tab === 'audit'">
          <section class="card">
            <header class="card-head">
              <h2>审计流水</h2>
              <div class="filters">
                <select :value="audit.action" @change="onAuditSelect">
                  <option value="">全部动作</option>
                  <option v-for="action in audit.actions" :key="action" :value="action">{{ action }}</option>
                </select>
                <span class="badge muted">{{ audit.total }} 条</span>
              </div>
            </header>
            <table>
              <thead>
                <tr>
                  <th>时间</th>
                  <th>动作</th>
                  <th>策略</th>
                  <th>对局</th>
                  <th>操作人</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in audit.items" :key="item.id">
                  <td class="mono">{{ formatTime(item.created_at) }}</td>
                  <td><span class="tag muted">{{ item.action }}</span></td>
                  <td class="mono">{{ item.policy_id ?? '—' }}</td>
                  <td class="mono">{{ item.hand_id ?? '—' }}</td>
                  <td>{{ item.actor }}</td>
                </tr>
                <tr v-if="!audit.items.length">
                  <td colspan="5" class="empty">暂无记录</td>
                </tr>
              </tbody>
            </table>
            <div class="pager">
              <button class="btn mini" type="button" :disabled="audit.offset === 0" @click="loadAudit(Math.max(0, audit.offset - audit.limit))">
                上一页
              </button>
              <span class="mono">{{ audit.total ? audit.offset + 1 : 0 }} - {{ Math.min(audit.offset + audit.limit, audit.total) }} / {{ audit.total }}</span>
              <button
                class="btn mini"
                type="button"
                :disabled="audit.offset + audit.limit >= audit.total"
                @click="loadAudit(audit.offset + audit.limit)"
              >
                下一页
              </button>
            </div>
          </section>
        </template>
      </template>
    </main>

    <div v-if="userDetail" class="drawer-mask" @click.self="userDetail = null">
      <aside class="drawer">
        <header class="drawer-head">
          <div class="user-cell">
            <span class="mini-avatar big">{{ (userDetail.user.nickname || userDetail.user.username).slice(0, 1) }}</span>
            <div class="user-meta">
              <b>{{ userDetail.user.nickname }}</b>
              <em>@{{ userDetail.user.username }} · {{ userDetail.user.id }}</em>
            </div>
          </div>
          <button class="drawer-close" type="button" @click="userDetail = null">✕</button>
        </header>

        <div class="drawer-body">
          <div class="meta-grid wide">
            <div><span>对局数</span><em>{{ userDetail.sessions }}</em></div>
            <div><span>分布告警</span><em>{{ userDetail.alerts }}</em></div>
            <div><span>注册时间</span><em>{{ formatTime(userDetail.user.createdAt) }}</em></div>
          </div>

          <p class="seed-line"><span>邮箱</span><code>{{ userDetail.user.email ?? '未绑定' }}</code></p>
          <p class="seed-line"><span>最近登录</span><code>{{ formatTime(userDetail.user.lastLoginAt) }}</code></p>

          <div class="drawer-block">
            <h3>角色</h3>
            <div class="role-checks">
              <label v-for="item in roleOptions" :key="item.code">
                <input
                  v-model="editingRoles"
                  type="checkbox"
                  :value="item.code"
                  :disabled="userBusy || !can('user:role')"
                />
                {{ item.name }}
              </label>
            </div>
            <div class="role-row">
              <button
                v-if="can('user:role')"
                class="btn mini primary"
                type="button"
                :disabled="userBusy"
                @click="saveRolesDetail"
              >
                保存角色
              </button>
              <button
                v-if="can('user:write')"
                class="btn mini"
                :class="{ danger: userDetail.user.status !== 'BANNED' }"
                type="button"
                :disabled="userBusy"
                @click="toggleBanDetail"
              >
                {{ userDetail.user.status === 'BANNED' ? '解除封禁' : '封禁账号' }}
              </button>
            </div>
            <p class="tip">不能修改自己的角色；系统始终保留至少一名超级管理员。</p>
          </div>

          <div class="drawer-block">
            <h3>蛙币</h3>
            <p class="tip"><img :src="coinIcon" class="coin-icon" alt="" />当前余额：{{ userDetail.user.coin }}</p>
            <div class="role-row">
              <input v-model.number="coinDelta" type="number" placeholder="增减值，如 100 或 -50" :disabled="!can('user:write')" />
              <button v-if="can('user:write')" class="btn mini primary" type="button" :disabled="userBusy" @click="saveCoinDetail">
                调整
              </button>
            </div>
            <div class="role-row">
              <input v-model="coinRemark" type="text" placeholder="备注（可选）" :disabled="!can('user:write')" />
            </div>
            <p class="tip"><img :src="coinIcon" class="coin-icon" alt="" />调整后余额：{{ userDetail.user.coin + (Number(coinDelta) || 0) }}</p>
          </div>

          <div class="drawer-block">
            <h3>最近蛙币流水</h3>
            <ul class="hand-list compact">
              <li v-for="entry in userDetail.coinLedger" :key="entry.id">
                <div class="hand-main">
                  <span class="mono">{{ coinSourceLabel(entry.source) }}<template v-if="entry.gameCode"> · {{ entry.gameCode }}</template></span>
                  <span class="tag" :class="entry.delta < 0 ? 'warn' : 'off'">
                    {{ entry.delta > 0 ? '+' : '' }}{{ entry.delta }}
                  </span>
                </div>
                <p class="hand-sub mono">
                  {{ formatTime(entry.createdAt) }} · 余额 {{ entry.balanceAfter }}
                  <template v-if="entry.remark"> · {{ entry.remark }}</template>
                  <template v-if="entry.operator"> · {{ entry.operator }}</template>
                </p>
              </li>
              <li v-if="!userDetail.coinLedger.length" class="empty">还没有蛙币流水</li>
            </ul>
          </div>

          <div class="drawer-block">
            <h3>密码</h3>
            <button v-if="can('user:reset')" class="btn mini" type="button" :disabled="userBusy" @click="resetPasswordDetail">
              发送密码重置邮件
            </button>
            <p v-if="resetNotice" class="temp-password">
              {{ resetNotice }}<br />旧密码在玩家完成重置前仍然有效。
            </p>
          </div>

          <div class="drawer-block">
            <h3>最近对局</h3>
            <ul class="hand-list compact">
              <li v-for="hand in userDetail.recentHands" :key="hand.id" @click="openReplay(hand.id); userDetail = null">
                <div class="hand-main">
                  <span class="mono">#{{ hand.id.slice(-8) }}</span>
                  <span class="tag" :class="hand.is_synthetic ? 'warn' : 'muted'">{{ hand.status }}</span>
                </div>
                <p class="hand-sub mono">{{ formatTime(hand.started_at) }} · 第 {{ hand.round_no }} 局</p>
              </li>
              <li v-if="!userDetail.recentHands.length" class="empty">还没有对局记录</li>
            </ul>
          </div>
        </div>
      </aside>
    </div>

    <div v-if="toast.text" class="toast" :class="toast.kind">{{ toast.text }}</div>
  </div>
</template>

<style>
* {
  box-sizing: border-box;
}

.coin-icon { width: 14px; height: 14px; margin-right: 4px; vertical-align: -2px; object-fit: contain; }

body {
  margin: 0;
  background: #0a0d12;
  color: #e9eef5;
  font-family: 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', system-ui, sans-serif;
  min-height: 100vh;
}

.layout {
  display: grid;
  grid-template-columns: 232px 1fr;
  min-height: 100vh;
}

.sidebar {
  position: sticky;
  top: 0;
  height: 100vh;
  display: flex;
  flex-direction: column;
  padding: 22px 16px;
  background: linear-gradient(180deg, #101620, #0b0f15);
  border-right: 1px solid rgba(255, 255, 255, 0.07);
}

.brand {
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 0 6px 20px;
}

.mark {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  background: linear-gradient(160deg, #f3d49a, #cf9a45);
  color: #24170a;
  flex: none;
}

.suit-mark {
  width: 11px;
  height: 11px;
  background: currentColor;
  transform: rotate(45deg);
  border-radius: 2px;
  display: block;
}

.brand strong {
  display: block;
  font-size: 14px;
  letter-spacing: 0.06em;
}

.brand span {
  display: block;
  font-size: 11px;
  color: #6f7d8c;
  margin-top: 2px;
}

.menu {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.menu button {
  text-align: left;
  padding: 9px 12px;
  border-radius: 9px;
  border: none;
  background: transparent;
  color: #8f9dad;
  font-size: 13px;
  cursor: pointer;
  font-family: inherit;
  transition: background 0.14s ease, color 0.14s ease;
}

.menu button:hover {
  background: rgba(255, 255, 255, 0.04);
  color: #d6dfe8;
}

.menu button.on {
  background: linear-gradient(90deg, rgba(230, 181, 102, 0.16), rgba(230, 181, 102, 0.03));
  color: #f3e6c9;
  box-shadow: inset 2px 0 0 #e6b566;
}

.side-status {
  margin-top: 18px;
  padding: 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.05);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.side-row {
  display: flex;
  justify-content: space-between;
  font-size: 11.5px;
  color: #6f7d8c;
}

.side-row em {
  font-style: normal;
  color: #cfd8e3;
}

.side-row em.ok {
  color: #6ee7a8;
}

.side-row em.warn {
  color: #f3d49a;
}

.side-foot {
  margin-top: auto;
  padding-top: 16px;
}

.main {
  padding: 26px 32px 60px;
  max-width: 1180px;
  width: 100%;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 18px;
  gap: 16px;
}

.page-head h1 {
  margin: 0;
  font-size: 22px;
  letter-spacing: 0.02em;
}

.sub {
  margin: 5px 0 0;
  font-size: 12px;
  color: #6f7d8c;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.switch {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #8f9dad;
  cursor: pointer;
}

.switch input {
  width: 14px;
  height: 14px;
  accent-color: #cf9a45;
}

.skeleton-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
}

.skeleton {
  height: 92px;
  border-radius: 13px;
  background: linear-gradient(90deg, #121922 25%, #161f29 50%, #121922 75%);
  background-size: 200% 100%;
  animation: shimmer 1.4s infinite;
}

@keyframes shimmer {
  from {
    background-position: 200% 0;
  }
  to {
    background-position: -200% 0;
  }
}

.kpis {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
  margin-bottom: 16px;
}

.kpi {
  padding: 15px 18px;
  border-radius: 13px;
  background: linear-gradient(180deg, #131a24, #0f151d);
  border: 1px solid rgba(255, 255, 255, 0.07);
}

.kpi span {
  font-size: 11.5px;
  color: #6f7d8c;
  letter-spacing: 0.06em;
}

.kpi strong {
  display: block;
  margin-top: 7px;
  font-size: 25px;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.01em;
}

.kpi em {
  display: block;
  margin-top: 5px;
  font-style: normal;
  font-size: 11px;
  color: #6f7d8c;
}

.kpi em.up {
  color: #6ee7a8;
}

.kpi em.down {
  color: #f0857c;
}

.card {
  background: #101620;
  border: 1px solid rgba(255, 255, 255, 0.07);
  border-radius: 14px;
  padding: 18px 20px;
  margin-bottom: 14px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
  gap: 12px;
}

.card-head h2 {
  margin: 0;
  font-size: 13px;
  font-weight: 500;
  letter-spacing: 0.08em;
  color: #a9b6c4;
}

.legend {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: #6f7d8c;
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 2px;
  display: inline-block;
}

.dot.total {
  background: rgba(230, 181, 102, 0.75);
}

.dot.synth {
  background: #e05d4f;
  margin-left: 8px;
}

.chart {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  height: 150px;
  padding-top: 8px;
}

.chart-col {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  height: 100%;
  gap: 6px;
}

.chart-value {
  font-size: 10.5px;
  color: #6f7d8c;
  font-variant-numeric: tabular-nums;
}

.chart-track {
  flex: 1;
  width: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  padding-bottom: 2px;
}

.bar-empty {
  color: #3d4854;
  font-size: 14px;
  line-height: 1;
}

.bar {
  position: relative;
  width: 60%;
  max-width: 44px;
  border-radius: 5px 5px 0 0;
  background: linear-gradient(180deg, rgba(230, 181, 102, 0.85), rgba(230, 181, 102, 0.35));
  overflow: hidden;
  flex: none;
}

.bar-synth {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  background: linear-gradient(180deg, #e05d4f, rgba(224, 93, 79, 0.6));
}

.chart-label {
  font-size: 10.5px;
  color: #5f6d7c;
  font-variant-numeric: tabular-nums;
}

.split {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
  align-items: start;
}

.replay-split {
  grid-template-columns: 340px 1fr;
}

.split > .card {
  margin-bottom: 0;
}

.filters {
  display: flex;
  align-items: center;
  gap: 8px;
}

.search {
  width: 200px;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12.5px;
}

th {
  text-align: left;
  font-weight: 500;
  color: #6f7d8c;
  padding: 7px 8px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.07);
  font-size: 11.5px;
  letter-spacing: 0.04em;
  white-space: nowrap;
}

td {
  padding: 9px 8px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.04);
  color: #cfd8e3;
}

tbody tr:hover td {
  background: rgba(255, 255, 255, 0.022);
}

tr.clickable {
  cursor: pointer;
}

td.right {
  text-align: right;
}

.nowrap {
  white-space: nowrap;
}

.mono {
  font-family: ui-monospace, 'SF Mono', Consolas, monospace;
  font-size: 11.5px;
  color: #9fb0c2;
  font-variant-numeric: tabular-nums;
}

.empty {
  text-align: center;
  color: #5f6d7c;
  padding: 18px;
  font-size: 12px;
}

.empty.big {
  padding: 60px 18px;
}

.tag {
  display: inline-block;
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  white-space: nowrap;
}

.tag.on {
  background: rgba(67, 209, 124, 0.12);
  color: #6ee7a8;
  border: 1px solid rgba(67, 209, 124, 0.25);
}

.tag.off {
  background: rgba(255, 255, 255, 0.05);
  color: #8f9dad;
  border: 1px solid rgba(255, 255, 255, 0.08);
}

.tag.warn {
  background: rgba(224, 93, 79, 0.12);
  color: #f3d49a;
  border: 1px solid rgba(224, 93, 79, 0.3);
}

.tag.muted {
  background: rgba(255, 255, 255, 0.04);
  color: #a9b6c4;
  border: 1px solid rgba(255, 255, 255, 0.07);
}

.badge {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  color: #f3d49a;
  background: rgba(230, 181, 102, 0.12);
  border: 1px solid rgba(230, 181, 102, 0.25);
}

.badge.muted {
  color: #8f9dad;
  background: rgba(255, 255, 255, 0.04);
  border-color: rgba(255, 255, 255, 0.08);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
  margin-bottom: 14px;
}

.form-grid.narrow {
  grid-template-columns: repeat(2, minmax(0, 220px));
}

label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 11.5px;
  color: #6f7d8c;
  letter-spacing: 0.04em;
}

input,
select {
  background: #0b1017;
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 9px;
  padding: 9px 11px;
  color: #e9eef5;
  font-size: 13px;
  font-family: inherit;
  outline: none;
  transition: border-color 0.14s ease, box-shadow 0.14s ease;
}

input:focus,
select:focus {
  border-color: rgba(230, 181, 102, 0.5);
  box-shadow: 0 0 0 3px rgba(230, 181, 102, 0.1);
}

.form-foot {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.form-foot .tip {
  margin: 0;
}

.btn {
  padding: 8px 16px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.05);
  color: #d6dfe8;
  font-size: 12.5px;
  cursor: pointer;
  font-family: inherit;
  transition: background 0.14s ease;
}

.btn:hover {
  background: rgba(255, 255, 255, 0.09);
}

.btn:disabled {
  opacity: 0.4;
  cursor: default;
}

.btn.primary {
  background: linear-gradient(160deg, #f3d49a, #cf9a45);
  border-color: #d8a75a;
  color: #2a1c08;
  font-weight: 600;
}

.btn.danger {
  background: rgba(190, 58, 48, 0.18);
  border-color: rgba(229, 83, 75, 0.4);
  color: #f0857c;
}

.btn.mini {
  padding: 5px 12px;
  font-size: 11.5px;
}

.btn.block {
  width: 100%;
}

.btn.ghost {
  background: transparent;
}

.desc {
  margin: 0 0 14px;
  font-size: 12.5px;
  color: #8f9dad;
}

.result-box {
  margin-top: 16px;
  padding: 14px 16px;
  border-radius: 11px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.06);
}

.result-box.hit {
  border-color: rgba(230, 181, 102, 0.35);
  background: rgba(230, 181, 102, 0.08);
}

.result-title {
  margin: 0;
  font-size: 13px;
}

.result-line {
  margin: 10px 0 0;
  font-size: 12px;
  color: #8f9dad;
}

.winrate-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 14px;
  font-size: 11.5px;
  color: #8f9dad;
  font-variant-numeric: tabular-nums;
}

.winrate-track {
  position: relative;
  flex: 1;
  height: 6px;
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.07);
  overflow: hidden;
}

.winrate-fill {
  position: absolute;
  top: 0;
  bottom: 0;
  background: linear-gradient(90deg, #cf9a45, #f3d49a);
  border-radius: 3px;
}

.hand-list {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 560px;
  overflow-y: auto;
}

.hand-list li {
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid transparent;
  cursor: pointer;
  transition: background 0.14s ease, border-color 0.14s ease;
}

.hand-list li:hover {
  background: rgba(255, 255, 255, 0.04);
}

.hand-list li.active {
  background: rgba(230, 181, 102, 0.09);
  border-color: rgba(230, 181, 102, 0.3);
}

.hand-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.hand-sub {
  margin: 4px 0 0;
  font-size: 11.5px;
  color: #6f7d8c;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.meta-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
  margin-bottom: 14px;
}

.meta-grid div {
  padding: 10px 12px;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.05);
}

.meta-grid span {
  display: block;
  font-size: 11px;
  color: #6f7d8c;
}

.meta-grid em {
  display: block;
  margin-top: 5px;
  font-style: normal;
  font-size: 13px;
  color: #cfd8e3;
  font-variant-numeric: tabular-nums;
  word-break: break-all;
}

.seed-line {
  display: flex;
  gap: 10px;
  align-items: baseline;
  margin: 0 0 6px;
  font-size: 11.5px;
  color: #6f7d8c;
}

.seed-line code {
  font-family: ui-monospace, 'SF Mono', Consolas, monospace;
  color: #9fb0c2;
  word-break: break-all;
  font-size: 11px;
}

.hand-block {
  margin-top: 16px;
}

.hand-title {
  margin: 0 0 8px;
  font-size: 12px;
  color: #a9b6c4;
}

.cards {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.mini-card {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 34px;
  padding: 5px 7px;
  border-radius: 7px;
  background: #f6f2e9;
  color: #1b2028;
  font-size: 12px;
  font-weight: 600;
  border: 1px solid #d8d2c4;
  font-variant-numeric: tabular-nums;
}

.mini-card.red {
  color: #c8392f;
}

.swaps {
  margin: 0;
  padding-left: 16px;
  color: #a9b6c4;
  font-size: 12px;
  line-height: 1.9;
}

.swaps b {
  color: #f3d49a;
  font-weight: 500;
}

.action-timeline {
  margin: 0;
  padding: 0;
  list-style: none;
  max-height: 360px;
  overflow: auto;
}

.action-timeline li {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 0;
  border-bottom: 1px solid rgba(255, 255, 255, 0.05);
  font-size: 12px;
  color: #aebdca;
}

.action-timeline .seq {
  flex: none;
  width: 44px;
  color: #7d8b9a;
}

.action-timeline .seat {
  flex: none;
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: #e7eef5;
}

.action-timeline .detail {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}

.action-timeline .time {
  margin-left: auto;
  flex: none;
  color: #7d8b9a;
}

.manual {
  display: flex;
  gap: 8px;
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}

.manual input {
  flex: 1;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 14px;
  font-size: 11.5px;
  color: #6f7d8c;
}

.alert {
  background: rgba(180, 35, 24, 0.16);
  border: 1px solid rgba(229, 83, 75, 0.3);
  color: #f0857c;
  padding: 10px 14px;
  border-radius: 10px;
  font-size: 12.5px;
  margin: 0 0 14px;
}

.tip {
  margin: 10px 0 0;
  font-size: 11.5px;
  color: #5f6d7c;
}

.toast {
  position: fixed;
  right: 24px;
  bottom: 24px;
  padding: 11px 18px;
  border-radius: 11px;
  font-size: 12.5px;
  background: #16241c;
  border: 1px solid rgba(67, 209, 124, 0.3);
  color: #6ee7a8;
  box-shadow: 0 18px 40px rgba(0, 0, 0, 0.5);
  z-index: 50;
}

.toast.error {
  background: #24161a;
  border-color: rgba(229, 83, 75, 0.35);
  color: #f0857c;
}

.login-mask {
  min-height: 100vh;
  display: grid;
  place-items: center;
  background:
    radial-gradient(700px 400px at 50% 0%, rgba(230, 181, 102, 0.08), transparent 60%),
    #0a0d12;
}

.login-box {
  width: 330px;
  display: flex;
  flex-direction: column;
  gap: 11px;
  background: #101620;
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 16px;
  padding: 26px 26px 22px;
  box-shadow: 0 40px 80px rgba(0, 0, 0, 0.5);
}

.login-brand {
  display: flex;
  gap: 11px;
  align-items: center;
  margin-bottom: 6px;
}

.login-brand h2 {
  margin: 0;
  font-size: 16px;
}

.login-brand p {
  margin: 3px 0 0;
  font-size: 11.5px;
  color: #6f7d8c;
}

.menu-sep {
  margin: 14px 12px 6px;
  font-size: 10.5px;
  letter-spacing: 0.14em;
  color: #4d5967;
}

.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.mini-avatar {
  width: 28px;
  height: 28px;
  flex: none;
  border-radius: 9px;
  display: grid;
  place-items: center;
  background: linear-gradient(160deg, #2a6f52, #17452f);
  color: #eaf6ee;
  font-size: 12px;
}

.mini-avatar.big {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  font-size: 16px;
}

.user-meta b {
  display: block;
  font-size: 12.5px;
  font-weight: 500;
}

.user-meta em {
  display: block;
  margin-top: 2px;
  font-style: normal;
  font-size: 11px;
  color: #6f7d8c;
  font-variant-numeric: tabular-nums;
}

.seat-chips {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.seat-chip {
  font-size: 11px;
  padding: 3px 8px;
  border-radius: 7px;
  color: #5f6d7c;
  background: rgba(255, 255, 255, 0.03);
  border: 1px dashed rgba(255, 255, 255, 0.08);
  white-space: nowrap;
}

.seat-chip.on {
  color: #cfd8e3;
  background: rgba(255, 255, 255, 0.05);
  border-style: solid;
}

.seat-chip em {
  font-style: normal;
  color: #f0857c;
  margin-left: 4px;
}

.kpi strong.small {
  font-size: 17px;
  letter-spacing: 0;
}

.meta-grid.wide {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.drawer-mask {
  position: fixed;
  inset: 0;
  background: rgba(4, 7, 11, 0.6);
  backdrop-filter: blur(3px);
  z-index: 40;
  display: flex;
  justify-content: flex-end;
}

.drawer {
  width: 420px;
  max-width: 92vw;
  height: 100vh;
  background: #0e141c;
  border-left: 1px solid rgba(255, 255, 255, 0.08);
  box-shadow: -30px 0 60px rgba(0, 0, 0, 0.5);
  display: flex;
  flex-direction: column;
  animation: slide-in 0.18s ease-out;
}

@keyframes slide-in {
  from {
    transform: translateX(24px);
    opacity: 0.6;
  }
  to {
    transform: translateX(0);
    opacity: 1;
  }
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 20px 22px 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.07);
}

.drawer-close {
  width: 28px;
  height: 28px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: transparent;
  color: #8f9dad;
  cursor: pointer;
  font-size: 12px;
}

.drawer-body {
  padding: 18px 22px 40px;
  overflow-y: auto;
}

.drawer-block {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}

.drawer-block h3 {
  margin: 0 0 10px;
  font-size: 12px;
  font-weight: 500;
  color: #a9b6c4;
  letter-spacing: 0.06em;
}

.role-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.role-row select,
.role-row input {
  flex: 1;
}

.role-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 14px;
  margin-bottom: 10px;
}

.role-checks label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #aebdca;
}

.role-checks input {
  accent-color: #e6b566;
}

.temp-password {
  margin: 12px 0 0;
  padding: 10px 12px;
  border-radius: 9px;
  background: rgba(230, 181, 102, 0.08);
  border: 1px dashed rgba(230, 181, 102, 0.35);
  color: #f3d49a;
  font-size: 12px;
  line-height: 1.7;
}

.temp-password code {
  font-family: ui-monospace, 'SF Mono', Consolas, monospace;
  font-size: 13px;
  letter-spacing: 0.06em;
}

.hand-list.compact {
  max-height: 240px;
}

.hand-list.compact li {
  padding: 8px 10px;
}

.captcha-row {
  display: flex;
  gap: 8px;
}

.captcha-question {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 9px 12px;
  border-radius: 9px;
  background: rgba(230, 181, 102, 0.09);
  border: 1px dashed rgba(230, 181, 102, 0.35);
  color: #f3d49a;
  font-size: 14px;
  letter-spacing: 0.1em;
}

.captcha-row input {
  width: 96px;
  flex: none;
}

.captcha-refresh {
  flex: none;
  width: 40px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.05);
  color: #c9d4e0;
  font-size: 14px;
  cursor: pointer;
}

.policy-intro {
  margin-bottom: 14px;
  padding: 12px 14px;
  border-radius: 10px;
  background: rgba(230, 181, 102, 0.08);
  border: 1px solid rgba(230, 181, 102, 0.22);
  color: #cfd8e3;
  font-size: 12.5px;
  line-height: 1.55;
}

.policy-intro strong {
  color: #f3d49a;
}

.sub-meta {
  margin-top: 3px;
  font-size: 11px;
  color: #6f7d8c;
}

.preset-bar,
.tier-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}

.preset-label {
  font-size: 12px;
  color: #8f9dad;
}

.preset-btn {
  border-color: rgba(230, 181, 102, 0.28);
  color: #f3d49a;
}

.policy-section {
  padding: 14px;
  margin-bottom: 12px;
  border-radius: 11px;
  background: rgba(255, 255, 255, 0.02);
  border: 1px solid rgba(255, 255, 255, 0.06);
}

.section-title {
  margin-bottom: 12px;
  font-size: 13px;
  font-weight: 600;
  color: #f3d49a;
}

.policy-grid-3 {
  grid-template-columns: repeat(3, 1fr);
}

.span-2 {
  grid-column: span 2;
}

.field-hint {
  font-size: 11px;
  color: #6f7d8c;
  line-height: 1.4;
}

.range-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.range-row input[type='range'] {
  flex: 1;
  padding: 0;
  background: transparent;
  border: none;
  box-shadow: none;
  accent-color: #e6b566;
}

.pct-input {
  width: 78px;
}

.unit {
  font-size: 12.5px;
  color: #8f9dad;
}

.winrate-preview-cell {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 8px;
}

.field-label-inline {
  font-size: 11.5px;
  color: #8f9dad;
}

.winrate-bar.compact {
  margin-top: 0;
}

.advanced-toggle {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0;
  border: none;
  background: transparent;
  color: #e9eef5;
  font-family: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}

.advanced-brief {
  font-size: 12px;
  font-weight: 400;
  color: #8f9dad;
}

.advanced-brief strong {
  margin-left: 8px;
  color: #f3d49a;
}

.advanced-grid {
  margin-top: 14px;
  margin-bottom: 0;
}

.policy-summary-box {
  margin-bottom: 14px;
  padding: 12px 14px;
  border-radius: 10px;
  background: rgba(67, 209, 124, 0.07);
  border: 1px solid rgba(67, 209, 124, 0.24);
}

.policy-summary-box .summary-title {
  margin-bottom: 4px;
  font-size: 12px;
  font-weight: 600;
  color: #6ee7a8;
}

.policy-summary-box p {
  margin: 0;
  font-size: 12.5px;
  color: #dce6f0;
  line-height: 1.55;
}

.player-picker {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px;
  border-radius: 10px;
  background: rgba(11, 16, 23, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.08);
}

.picker-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.picker-title {
  font-size: 12px;
  color: #f3d49a;
  font-weight: 600;
}

.selected-players {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  min-height: 28px;
}

.player-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px;
  border-radius: 999px;
  background: rgba(230, 181, 102, 0.14);
  border: 1px solid rgba(230, 181, 102, 0.35);
  color: #f3d49a;
  font-size: 12px;
}

.chip-close {
  border: none;
  background: transparent;
  color: #f3d49a;
  cursor: pointer;
  font-size: 14px;
  line-height: 1;
  padding: 0 2px;
}

.picker-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}

.picker-toolbar input {
  flex: 1;
}

.picker-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-height: 210px;
  overflow-y: auto;
  padding-right: 2px;
}

.picker-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(255, 255, 255, 0.02);
  color: #dce6f0;
  font-family: inherit;
  font-size: 12.5px;
  text-align: left;
  cursor: pointer;
  transition: background 0.12s ease, border-color 0.12s ease;
}

.picker-item:hover {
  background: rgba(255, 255, 255, 0.05);
}

.picker-item.selected {
  background: rgba(230, 181, 102, 0.1);
  border-color: rgba(230, 181, 102, 0.38);
}

.picker-check {
  width: 16px;
  height: 16px;
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 4px;
  border: 1px solid rgba(255, 255, 255, 0.25);
  font-size: 11px;
  color: #2a1c08;
}

.picker-item.selected .picker-check {
  background: #e6b566;
  border-color: #e6b566;
  font-weight: 700;
}

.picker-main {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.picker-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.step-cards {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}

.choice-card {
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(11, 16, 23, 0.68);
  color: #dce6f0;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: border-color 0.14s ease, background 0.14s ease, transform 0.12s ease;
}

.choice-card:hover {
  border-color: rgba(230, 181, 102, 0.35);
  background: rgba(255, 255, 255, 0.04);
}

.choice-card.active {
  border-color: #e6b566;
  background: rgba(230, 181, 102, 0.12);
}

.choice-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.choice-top strong {
  font-size: 13.5px;
  color: #f4f7fb;
}

.choice-card.active .choice-top strong {
  color: #f3d49a;
}

.choice-badge {
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.06);
  color: #9fb0c2;
}

.choice-card.active .choice-badge {
  background: rgba(230, 181, 102, 0.22);
  color: #f3d49a;
}

.choice-card p {
  margin: 0;
  font-size: 12px;
  color: #8f9dad;
  line-height: 1.45;
}

.newbie-quick {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}

.inline-num {
  display: inline-flex;
  flex-direction: row;
  align-items: center;
  gap: 6px;
  margin-left: 4px;
  font-size: 12px;
  color: #9fb0c2;
}

.inline-num input {
  width: 68px;
  padding: 5px 8px;
  font-size: 12.5px;
}

.all-hint {
  margin: 12px 0 0;
  font-size: 12.5px;
  color: #6ee7a8;
}

.prob-hero {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 10px;
  color: #cfd8e3;
  font-size: 13px;
}

.prob-num {
  font-size: 26px;
  line-height: 1;
  color: #f3d49a;
  font-variant-numeric: tabular-nums;
}

.quick-pills {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}

.freq-row {
  margin-top: 12px;
  margin-bottom: 0;
}

.pill-btn.active {
  background: rgba(230, 181, 102, 0.18);
  border-color: #e6b566;
  color: #f3d49a;
  font-weight: 600;
}

.inline-check {
  display: inline-flex;
  flex-direction: row;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #dce6f0;
  cursor: pointer;
}

.inline-check input {
  width: 15px;
  height: 15px;
  accent-color: #e6b566;
}

.advanced-box {
  margin-top: 14px;
  margin-bottom: 0;
}

@media (max-width: 1100px) {
  .layout {
    grid-template-columns: 1fr;
  }

  .sidebar {
    position: static;
    height: auto;
  }

  .menu {
    flex-direction: row;
    flex-wrap: wrap;
  }

  .kpis,
  .form-grid,
  .policy-grid-3,
  .step-cards,
  .split,
  .replay-split,
  .skeleton-grid {
    grid-template-columns: 1fr;
  }

  .span-2 {
    grid-column: span 1;
  }

  .advanced-toggle {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
