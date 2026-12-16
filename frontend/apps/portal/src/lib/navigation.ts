import { appBaseUrl } from '@wz/ui/appBase'
import type { Router } from 'vue-router'
import { http } from './http'

export const TABLE_ORIGIN = appBaseUrl('table', import.meta.env.VITE_TABLE_ORIGIN, window.location.origin, import.meta.env.DEV)

function isAllowedTableUrl(url: URL): boolean {
  const configured = new URL(TABLE_ORIGIN)
  if (url.origin === configured.origin) {
    return true
  }
  const loopbackHosts = new Set(['127.0.0.1', 'localhost'])
  return url.protocol === configured.protocol
    && url.port === configured.port
    && loopbackHosts.has(url.hostname)
    && loopbackHosts.has(configured.hostname)
}

/**
 * 只允许跳回站内路径或已知的牌桌地址，避免登录后被重定向到外部站点。
 */
export function normalizeRedirect(value: unknown): string {
  const raw = Array.isArray(value) ? value[0] : value
  if (typeof raw !== 'string' || !raw) {
    return '/'
  }
  if (raw.startsWith('/') && !raw.startsWith('//') && !raw.startsWith('/\\')) {
    return raw
  }
  try {
    const targetUrl = new URL(raw)
    if (isAllowedTableUrl(targetUrl)) {
      return targetUrl.toString()
    }
  } catch {
    // ignore malformed URL
  }
  return '/'
}

/**
 * 登录成功后的跳转：去牌桌先换一次性交接码，否则回站内目标页。
 */
export async function afterLogin(router: Router, redirect: unknown): Promise<void> {
  const target = normalizeRedirect(redirect)
  try {
    if (target.startsWith('http')) {
      const url = new URL(target)
      if (isAllowedTableUrl(url)) {
        const tableId = Number(url.searchParams.get('tableId') ?? 0)
        await openTableWithHandoff(tableId > 0 ? tableId : undefined)
        return
      }
    }
  } catch {
    await router.replace('/')
    return
  }
  await router.replace(target)
}

/**
 * 牌桌 URL 只带 30 秒有效、只能兑换一次的 handoff code，不再携带 JWT。
 */
export async function openTableWithHandoff(tableId?: number, signal?: AbortSignal): Promise<void> {
  const data = await http<{ code: string }>('/api/auth/handoff', { method: 'POST', signal })
  if (signal?.aborted) return
  const url = new URL(TABLE_ORIGIN)
  if (tableId && tableId > 0) {
    url.searchParams.set('tableId', String(tableId))
  }
  url.searchParams.delete('token')
  url.searchParams.delete('handoff')
  url.searchParams.set('handoff', data.code)
  window.location.href = url.toString()
}
