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
  system: '系统状态',
  rbac: '角色权限'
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
export const tab = ref<Tab>('overview')

export const tabTitle = computed(() => TAB_TITLES[tab.value])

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
