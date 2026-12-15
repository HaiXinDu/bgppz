import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import type { IconName } from '@wz/ui'
import { api, clearToken, getToken, setToken, type AdminSession, type RoleOption } from '../api'

export type Tab =
  | 'overview'
  | 'games'
  | 'tables'
  | 'bots'
  | 'policy'
  | 'preview'
  | 'replay'
  | 'alerts'
  | 'audit'
  | 'recharge'
  | 'users'
  | 'rbac'
  | 'system'

export type NavDomainId = 'command' | 'games' | 'risk' | 'governance'

export type BadgeKey = 'pendingRecharge' | 'confirmedAlerts' | 'onlineTables' | 'activePolicies'

export interface NavItem {
  key: Tab
  domain: NavDomainId
  label: string
  description: string
  icon: IconName
  permissions: string[]
  badgeKey?: BadgeKey
  badgeTone?: 'warn' | 'danger' | 'info' | 'gold'
  keywords: string[]
}

export interface NavDomain {
  id: NavDomainId
  label: string
}

export const NAV_DOMAINS: NavDomain[] = [
  { id: 'command', label: '运营总览' },
  { id: 'games', label: '游戏与实时场控' },
  { id: 'risk', label: '策略与风控审计' },
  { id: 'governance', label: '用户、资金与治理' }
]

export const NAV_ITEMS: NavItem[] = [
  {
    key: 'overview',
    domain: 'command',
    label: '概览',
    description: '全平台资金盘面、运营待办、对局趋势与近期动态',
    icon: 'activity',
    permissions: ['stats:read', 'hand:read'],
    keywords: ['驾驶舱', '总览', '首页', 'kpi', '趋势', 'dashboard']
  },
  {
    key: 'games',
    domain: 'games',
    label: '游戏管理',
    description: '管理游戏开放状态、限额参数与概率规则版本发布',
    icon: 'slot',
    permissions: ['stats:read'],
    keywords: ['目录', '限额', '概率', '规则', 'rtp', 'games']
  },
  {
    key: 'tables',
    domain: 'games',
    label: '实时场控',
    description: '统一监控斗地主与麻将在线牌桌、双色球期次及轮盘回合',
    icon: 'table',
    permissions: ['table:read', 'stats:read'],
    badgeKey: 'onlineTables',
    badgeTone: 'info',
    keywords: ['牌桌', '房间', '麻将', '双色球', '轮盘', '开奖', '解散', 'tables']
  },
  {
    key: 'bots',
    domain: 'games',
    label: 'AI 玩家',
    description: '配置伪装真人的 AI 模拟玩家，控制在线规模、活跃节奏与各游戏参与状态',
    icon: 'bot',
    permissions: ['system:info'],
    keywords: ['ai', '机器人', '模拟玩家', '假人', 'bot', 'bots']
  },
  {
    key: 'policy',
    domain: 'risk',
    label: '策略配置',
    description: '配置发牌干预策略，控制目标人群、牌力档位与频控保护',
    icon: 'sliders',
    permissions: ['policy:read'],
    badgeKey: 'activePolicies',
    badgeTone: 'gold',
    keywords: ['发牌', '规则', '胜率', '策略', 'policy']
  },
  {
    key: 'preview',
    domain: 'risk',
    label: '命中预览',
    description: '模拟指定玩家在不同局数下命中的发牌策略与参数',
    icon: 'eye',
    permissions: ['policy:read'],
    keywords: ['模拟', '测试', '试算', 'preview']
  },
  {
    key: 'replay',
    domain: 'risk',
    label: '对局复盘',
    description: '检索历史牌局，直观核对手牌、策略换牌与出牌时间线',
    icon: 'history',
    permissions: ['hand:read'],
    keywords: ['牌局', '手牌', '种子', '换牌', 'replay']
  },
  {
    key: 'alerts',
    domain: 'risk',
    label: '分布告警',
    description: '监控玩家牌局分布 KS 异常告警并触发实时统计检测',
    icon: 'bell',
    permissions: ['alert:read'],
    badgeKey: 'confirmedAlerts',
    badgeTone: 'danger',
    keywords: ['ks', '告警', '风控', '异常', 'alerts']
  },
  {
    key: 'audit',
    domain: 'risk',
    label: '审计流水',
    description: '全量追溯后台敏感操作，支持关联对象快速跳转核验',
    icon: 'book',
    permissions: ['audit:read'],
    keywords: ['日志', '操作记录', '追溯', 'audit']
  },
  {
    key: 'recharge',
    domain: 'governance',
    label: '充值管理',
    description: '审核玩家站内充值申请，复核信息后立即发放蛙币',
    icon: 'wallet',
    permissions: ['recharge:read'],
    badgeKey: 'pendingRecharge',
    badgeTone: 'warn',
    keywords: ['充值', '审核', '订单', '蛙币', 'recharge']
  },
  {
    key: 'users',
    domain: 'governance',
    label: '用户管理',
    description: '检索与新建玩家账号，调账蛙币、管理封禁与查看流水',
    icon: 'users',
    permissions: ['user:read'],
    keywords: ['玩家', '账号', '封禁', '蛙币', 'users']
  },
  {
    key: 'rbac',
    domain: 'governance',
    label: '角色权限',
    description: '自定义后台角色与权限分配，敏感权限受超管严格保护',
    icon: 'lock',
    permissions: ['role:manage'],
    keywords: ['角色', '权限', 'rbac', 'role']
  },
  {
    key: 'system',
    domain: 'governance',
    label: '系统状态',
    description: '实时监测 JVM 堆内存、运行时长、线程数与在线运行概况',
    icon: 'settings',
    permissions: ['system:info'],
    keywords: ['服务器', 'jvm', '内存', '线程', '健康', 'system']
  }
]

const NAV_MAP = Object.fromEntries(NAV_ITEMS.map((item) => [item.key, item])) as Record<Tab, NavItem>

function readStringArray(key: string): string[] {
  try {
    const value = JSON.parse(localStorage.getItem(key) ?? '[]')
    return Array.isArray(value) ? value.filter((item) => typeof item === 'string') : []
  } catch {
    return []
  }
}

export function tabFromHash(hash = window.location.hash): Tab | null {
  const key = hash.replace(/^#\/?/, '')
  return key in NAV_MAP ? (key as Tab) : null
}

export const useAuthStore = defineStore('admin-auth', () => {
  const authed = ref(!!getToken())
  const userId = ref<number>(Number(localStorage.getItem('wz_admin_uid') ?? '0'))
  const nickname = ref(localStorage.getItem('wz_admin_nickname') ?? '')
  const email = ref(localStorage.getItem('wz_admin_email') ?? '')
  const role = ref(localStorage.getItem('wz_admin_role') ?? '')
  const roles = ref<string[]>(readStringArray('wz_admin_roles'))
  const permissions = ref<string[]>(readStringArray('wz_admin_permissions'))
  const adminAllowed = ref(localStorage.getItem('wz_admin') === '1')
  const roleOptions = ref<RoleOption[]>([])

  function can(permission: string): boolean {
    return permissions.value.includes(permission)
  }

  function canAny(...codes: string[]): boolean {
    return codes.some((code) => can(code))
  }

  function canTab(next: Tab): boolean {
    const item = NAV_MAP[next]
    if (!item) return false
    return item.permissions.some((permission) => can(permission))
  }

  function initialTab(): Tab {
    const fromHash = tabFromHash()
    if (fromHash && canTab(fromHash)) return fromHash
    return 'overview'
  }

  const tab = ref<Tab>(initialTab())

  const currentNav = computed(() => NAV_MAP[tab.value] ?? NAV_ITEMS[0])
  const currentDomain = computed(() =>
    NAV_DOMAINS.find((d) => d.id === currentNav.value.domain) ?? NAV_DOMAINS[0]
  )

  const visibleNavItems = computed(() => NAV_ITEMS.filter((item) => canTab(item.key)))

  const visibleDomains = computed(() =>
    NAV_DOMAINS.map((domain) => ({
      ...domain,
      items: NAV_ITEMS.filter((item) => item.domain === domain.id && canTab(item.key))
    })).filter((domain) => domain.items.length > 0)
  )

  function syncTabHash(next: Tab = tab.value) {
    const target = `#${next}`
    if (window.location.hash !== target) {
      window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}${target}`)
    }
  }

  function ensureDefaultTab() {
    const fromHash = tabFromHash()
    if (fromHash && canTab(fromHash)) {
      tab.value = fromHash
      return
    }
    if (canTab(tab.value)) return
    const first = NAV_ITEMS.find((item) => canTab(item.key))
    tab.value = first?.key ?? 'overview'
  }

  function setTab(next: Tab): boolean {
    if (!canTab(next)) return false
    tab.value = next
    syncTabHash(next)
    return true
  }

  function applySession(session: AdminSession) {
    if (session.token) {
      setToken(session.token)
    }
    authed.value = true
    userId.value = session.userId ?? 0
    nickname.value = session.nickname || '管理员'
    email.value = session.email ?? ''
    role.value = session.role || 'PLAYER'
    roles.value = session.roles ?? []
    permissions.value = session.permissions ?? []
    adminAllowed.value = !!session.admin
    localStorage.setItem('wz_admin_uid', String(userId.value))
    localStorage.setItem('wz_admin_nickname', nickname.value)
    localStorage.setItem('wz_admin_email', email.value)
    localStorage.setItem('wz_admin_role', role.value)
    localStorage.setItem('wz_admin_roles', JSON.stringify(roles.value))
    localStorage.setItem('wz_admin_permissions', JSON.stringify(permissions.value))
    localStorage.setItem('wz_admin', adminAllowed.value ? '1' : '0')
    ensureDefaultTab()
  }

  function clearSession() {
    clearToken()
    authed.value = false
    userId.value = 0
    nickname.value = ''
    email.value = ''
    role.value = ''
    roles.value = []
    permissions.value = []
    adminAllowed.value = false
    roleOptions.value = []
    localStorage.removeItem('wz_admin_uid')
    localStorage.removeItem('wz_admin_nickname')
    localStorage.removeItem('wz_admin_email')
    localStorage.removeItem('wz_admin_role')
    localStorage.removeItem('wz_admin_roles')
    localStorage.removeItem('wz_admin_permissions')
    localStorage.removeItem('wz_admin')
    window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}`)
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

  function roleLabel(value: string): string {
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

  return {
    authed,
    userId,
    nickname,
    email,
    role,
    roles,
    permissions,
    adminAllowed,
    roleOptions,
    tab,
    currentNav,
    currentDomain,
    visibleNavItems,
    visibleDomains,
    can,
    canAny,
    canTab,
    setTab,
    syncTabHash,
    ensureDefaultTab,
    applySession,
    clearSession,
    loadRoleOptions,
    roleLabel
  }
})
