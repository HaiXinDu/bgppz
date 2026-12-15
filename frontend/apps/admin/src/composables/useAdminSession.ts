import { computed, ref } from 'vue'
import { clearToken, getToken, setToken, type AdminSession, type RoleOption } from '../api'

export type Tab =
  | 'overview'
  | 'games'
  | 'policy'
  | 'preview'
  | 'replay'
  | 'alerts'
  | 'audit'
  | 'users'
  | 'recharge'
  | 'tables'
  | 'bots'
  | 'system'
  | 'rbac'

export const TAB_PERMISSIONS: Record<Tab, string[]> = {
  overview: ['stats:read', 'hand:read'],
  games: ['stats:read'],
  policy: ['policy:read'],
  preview: ['policy:read'],
  replay: ['hand:read'],
  alerts: ['alert:read'],
  audit: ['audit:read'],
  users: ['user:read'],
  recharge: ['recharge:read'],
  tables: ['table:read'],
  bots: ['system:info'],
  system: ['system:info'],
  rbac: ['role:manage']
}

export const TAB_TITLES: Record<Tab, string> = {
  overview: '概览',
  games: '游戏管理',
  policy: '策略配置',
  preview: '命中预览',
  replay: '对局复盘',
  alerts: '分布告警',
  audit: '审计流水',
  users: '用户管理',
  recharge: '充值管理',
  tables: '牌桌管理',
  bots: 'AI 玩家',
  system: '系统状态',
  rbac: '角色权限'
}

export const TAB_DESCRIPTIONS: Record<Tab, string> = {
  overview: '实时监控运营指标、对局趋势与近期动态',
  games: '管理游戏开放状态、限额、概率规则与各玩法期次',
  policy: '配置发牌干预策略，控制目标人群、牌力与触发频率',
  preview: '模拟指定玩家在当前局数下命中的发牌策略',
  replay: '检索历史牌局，查看发牌、置换与出牌流水',
  alerts: '查看玩家牌局分布的 KS 告警记录并手动触发检测',
  audit: '追溯后台操作记录，核对操作人、关联对象与明细',
  users: '检索玩家账号，查看详情并调整角色、蛙币与封禁状态',
  recharge: '审核站内充值申请，通过后立即发放蛙币',
  tables: '查看在线牌桌与座位状态，必要时解散异常牌桌',
  bots: '配置伪装真人的 AI 模拟玩家，控制在线规模、活跃节奏与各游戏参与状态',
  system: '查看后端运行时长、内存、线程与在线牌桌概况',
  rbac: '管理角色与权限分配，敏感权限仅超级管理员可授予'
}

function readStringArray(key: string): string[] {
  try {
    const value = JSON.parse(localStorage.getItem(key) ?? '[]')
    return Array.isArray(value) ? value.filter((item) => typeof item === 'string') : []
  } catch {
    return []
  }
}

export const authed = ref(!!getToken())
export const role = ref(localStorage.getItem('wz_admin_role') ?? '')
export const roles = ref<string[]>(readStringArray('wz_admin_roles'))
export const permissions = ref<string[]>(readStringArray('wz_admin_permissions'))
export const adminAllowed = ref(localStorage.getItem('wz_admin') === '1')
export const roleOptions = ref<RoleOption[]>([])

export function tabFromHash(hash = window.location.hash): Tab | null {
  const key = hash.replace(/^#\/?/, '')
  return key in TAB_PERMISSIONS ? (key as Tab) : null
}

function initialTab(): Tab {
  const fromHash = tabFromHash()
  if (fromHash && TAB_PERMISSIONS[fromHash].some((permission) => permissions.value.includes(permission))) {
    return fromHash
  }
  return 'overview'
}

export const tab = ref<Tab>(initialTab())

export const tabTitle = computed(() => TAB_TITLES[tab.value])
export const tabDescription = computed(() => TAB_DESCRIPTIONS[tab.value])

export function syncTabHash(next: Tab = tab.value) {
  const target = `#${next}`
  if (window.location.hash !== target) {
    window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}${target}`)
  }
}

export function can(permission: string): boolean {
  return permissions.value.includes(permission)
}

export function canAny(...codes: string[]): boolean {
  return codes.some((code) => can(code))
}

export function canTab(next: Tab): boolean {
  return TAB_PERMISSIONS[next].some((permission) => can(permission))
}

export function ensureDefaultTab() {
  const fromHash = tabFromHash()
  if (fromHash && canTab(fromHash)) {
    tab.value = fromHash
    return
  }
  if (canTab(tab.value)) return
  const first = (Object.keys(TAB_PERMISSIONS) as Tab[]).find(canTab)
  tab.value = first ?? 'overview'
}

export function applySession(session: AdminSession) {
  if (session.token) {
    setToken(session.token)
  }
  authed.value = true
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

export function clearAdminSession() {
  clearToken()
  authed.value = false
  role.value = ''
  roles.value = []
  permissions.value = []
  adminAllowed.value = false
  roleOptions.value = []
  localStorage.removeItem('wz_admin_role')
  localStorage.removeItem('wz_admin_roles')
  localStorage.removeItem('wz_admin_permissions')
  localStorage.removeItem('wz_admin')
}

export function roleLabel(value: string): string {
  const found = roleOptions.value.find((item) => item.code === value)
  if (found) return found.name
  switch (value) {
    case 'SUPER_ADMIN': return '超级管理员'
    case 'ADMIN': return '运营主管'
    case 'OPERATOR': return '运营'
    case 'AUDITOR': return '审计'
    case 'SUPPORT': return '客服'
    case 'PLAYER': return '玩家'
    default: return value
  }
}
