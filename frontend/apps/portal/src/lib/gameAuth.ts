import type { Router } from 'vue-router'
import { isLoggedIn, updateCoinBalance } from './auth'
import { http } from './http'

/**
 * 同步当前登录玩家的最新蛙币余额。
 */
export async function syncGameBalance(): Promise<number | null> {
  if (!isLoggedIn()) return null
  try {
    const me = await http<{ coin: number }>('/api/auth/me')
    updateCoinBalance(me.coin)
    return me.coin
  } catch {
    return null
  }
}

/**
 * 校验登录状态；未登录时跳转至登录页并附带回跳地址。
 */
export function ensureGameAuth(router: Router, redirectPath = router.currentRoute.value.fullPath): boolean {
  if (isLoggedIn()) return true
  void router.push({ path: '/login', query: { redirect: redirectPath } })
  return false
}

export function formatShortTime(value: string | null | undefined): string {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) {
    return value.replace('T', ' ').slice(5, 16)
  }
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}
