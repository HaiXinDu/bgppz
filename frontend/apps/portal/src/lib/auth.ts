import { reactive } from 'vue'

const KEYS = {
  token: 'wz_token',
  uid: 'wz_uid',
  nickname: 'wz_nickname',
  email: 'wz_email',
  role: 'wz_role',
  coin: 'wz_coin'
} as const

export interface Session {
  token: string
  userId: number
  nickname: string
  email?: string
  role?: string
  coin?: number
}

export interface AuthUser {
  userId: number
  nickname: string
  email?: string
  role?: string
  coin?: number
}

function readStorage(key: string): string {
  return sessionStorage.getItem(key) ?? localStorage.getItem(key) ?? ''
}

function readUser(): AuthUser | null {
  const raw = readStorage(KEYS.uid)
  if (!raw) return null
  return {
    userId: Number(raw),
    nickname: readStorage(KEYS.nickname),
    email: readStorage(KEYS.email) || undefined,
    role: readStorage(KEYS.role) || undefined,
    coin: Number(readStorage(KEYS.coin)) || 0
  }
}

/**
 * 登录态放进响应式对象，而不是每次去读 localStorage——
 * 否则组件里的 computed 无法感知登录成功，头部会一直停留在未登录状态。
 */
export const authState = reactive<{ token: string; user: AuthUser | null }>({
  token: readStorage(KEYS.token),
  user: readUser()
})

if (authState.token && isExpired(authState.token)) {
  clearSession()
}

export function currentToken(): string {
  return authState.token
}

export function decodeExpiry(token: string): number | null {
  try {
    const payload = token.split('.')[1]
    const normalized = payload.replace(/-/g, '+').replace(/_/g, '/')
    const padded = normalized + '='.repeat((4 - (normalized.length % 4)) % 4)
    const json = decodeURIComponent(
      atob(padded)
        .split('')
        .map((char) => '%' + char.charCodeAt(0).toString(16).padStart(2, '0'))
        .join('')
    )
    const claims = JSON.parse(json) as { exp?: number }
    return claims.exp ? claims.exp * 1000 : null
  } catch {
    return null
  }
}

export function isExpired(token: string): boolean {
  const expiry = decodeExpiry(token)
  return expiry === null || expiry < Date.now()
}

export function isLoggedIn(): boolean {
  return !!authState.token && !isExpired(authState.token)
}

/**
 * 勾选「记住我」写 localStorage（关闭浏览器仍保留），否则写 sessionStorage（关标签即失效）。
 */
export function saveSession(session: Session, remember: boolean): void {
  clearSession()
  const store = remember ? localStorage : sessionStorage
  store.setItem(KEYS.token, session.token)
  store.setItem(KEYS.uid, String(session.userId))
  store.setItem(KEYS.nickname, session.nickname)
  if (session.email) store.setItem(KEYS.email, session.email)
  if (session.role) store.setItem(KEYS.role, session.role)
  if (session.coin !== undefined) store.setItem(KEYS.coin, String(session.coin))

  authState.token = session.token
  authState.user = {
    userId: session.userId,
    nickname: session.nickname,
    email: session.email,
    role: session.role,
    coin: session.coin
  }
}

export function clearSession(): void {
  for (const key of Object.values(KEYS)) {
    localStorage.removeItem(key)
    sessionStorage.removeItem(key)
  }
  authState.token = ''
  authState.user = null
}

export function updateCoinBalance(coin: number): void {
  if (!authState.user) return
  authState.user.coin = coin
  if (sessionStorage.getItem(KEYS.token)) {
    sessionStorage.setItem(KEYS.coin, String(coin))
  } else if (localStorage.getItem(KEYS.token)) {
    localStorage.setItem(KEYS.coin, String(coin))
  }
}

export function logout(): void {
  clearSession()
}
