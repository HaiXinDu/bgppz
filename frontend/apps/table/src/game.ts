import { appBaseUrl } from '@wz/ui/appBase'
import { findSticker, type NaiwaSticker } from '@wz/ui/naiwa'
import { reactive, watch } from 'vue'
import { Client, type StompSubscription } from '@stomp/stompjs'

export interface SeatView {
  seat: number
  nickname: string | null
  occupied: boolean
  ready: boolean
  online: boolean
  robot: boolean
  score: number
  handSize: number
  cards: string[]
  aiBot?: boolean
}

export interface ActionView {
  type: 'BID' | 'PLAY' | 'PASS' | string
  seat: number
  score: number
  cards: string[]
}

export interface SwapView {
  targetSeat: number
  targetOut: string
  donorSeat: number
  donorIn: string
}

export interface TableView {
  tableId: number
  roomCode: string
  status: string
  baseScore: number
  practice?: boolean
  botLevel?: 'EASY' | 'NORMAL' | 'HARD'
  gameMode?: 'CLASSIC' | 'NO_SHUFFLE'
  seats: SeatView[]
  currentSeat: number
  landlordSeat: number
  lastPlay: string[]
  lastPlayType: number
  lastPlaySeat: number
  deadline: number
  bottomCards: string[]
  multiplier: number | null
  handId: string | null
  winnerSeat: number
  bombCount: number
  spring: string | null
  deltas: number[]
  actions: ActionView[]
  serverTime?: number
  highestBid?: number
  roundNo?: number
  seedCommit?: string | null
  serverSeed?: string | null
  swaps?: SwapView[]
}

interface StompPayload {
  type: string
  payload: unknown
}

interface JoinResponse {
  tableId: number
  roomCode: string
  seat: number
  gameMode?: 'CLASSIC' | 'NO_SHUFFLE'
}

const PORTAL_BASE = appBaseUrl('portal', import.meta.env.VITE_PORTAL_ORIGIN, window.location.origin, import.meta.env.DEV)
const WS_ORIGIN =
  (import.meta.env.VITE_WS_ORIGIN as string | undefined)
  ?? `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`
const WS_TRANSPORT = import.meta.env.VITE_WS_TRANSPORT as string | undefined
const LAST_TABLE_KEY = 'wz_last_table'

interface TokenClaims {
  sub?: string
  nick?: string
  role?: string
  exp?: number
}

function decodeClaims(token: string): TokenClaims | null {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
    const json = decodeURIComponent(
      atob(payload)
        .split('')
        .map((char) => '%' + char.charCodeAt(0).toString(16).padStart(2, '0'))
        .join('')
    )
    return JSON.parse(json) as TokenClaims
  } catch {
    return null
  }
}

/**
 * 牌桌不再接受 URL 里的 token，只读取本站 localStorage。
 * 门户跳转统一使用下面的 handoff code。
 */
function absorbToken(): string {
  return localStorage.getItem('wz_token') ?? ''
}

/**
 * 门户跳转只带一次性 handoff code；先取下来并从地址栏清除，再异步兑换 JWT。
 */
function absorbHandoff(): string {
  const params = new URLSearchParams(location.search)
  const code = params.get('handoff')
  if (!code) {
    return ''
  }
  params.delete('handoff')
  const query = params.toString()
  history.replaceState({}, '', location.pathname + (query ? `?${query}` : ''))
  return code
}

let pendingHandoff = absorbHandoff()
let token = absorbToken()
let userId = Number(localStorage.getItem('wz_uid') ?? 0)
let nickname = localStorage.getItem('wz_nickname') ?? ''

export function redirectToLogin(): void {
  const back = location.href
  window.location.href = `${PORTAL_BASE}#/login?redirect=${encodeURIComponent(back)}`
}

function tokenExpired(value: string): boolean {
  const claims = decodeClaims(value)
  if (!claims?.exp) {
    return false
  }
  return claims.exp * 1000 < Date.now()
}

function initialTableId(): number {
  const value = Number(new URLSearchParams(location.search).get('tableId') ?? 0)
  return Number.isFinite(value) && value > 0 ? value : 0
}

export const game = reactive({
  authenticated: (!!token && !tokenExpired(token)) || !!pendingHandoff,
  userId,
  nickname,
  connected: false,
  reconnecting: false,
  tableId: initialTableId(),
  seat: -1,
  coin: 0,
  status: 'IDLE',
  view: null as TableView | null,
  hand: [] as string[],
  selected: [] as string[],
  message: '',
  error: '',
  dissolved: false,
  hintOptions: [] as string[][],
  hintIndex: 0,
  hintKey: '',
  bubbles: {} as Record<number, { text: string; until: number }>,
  stickers: {} as Partial<Record<number, { sticker: NaiwaSticker; sequence: number }>>,
  stickerReadyAt: 0,
  stickerSound: localStorage.getItem('ddzz-sticker-sound') !== '0',
  hideOtherStickers: localStorage.getItem('ddzz-hide-stickers') === '1',
  lockedCommits: {} as Record<string, string>,
  serverOffset: 0
})

watch(() => game.stickerSound, enabled => {
  localStorage.setItem('ddzz-sticker-sound', enabled ? '1' : '0')
})

watch(() => game.hideOtherStickers, hidden => {
  if (hidden) {
    for (const seat of Object.keys(game.stickers).map(Number)) {
      if (seat !== game.seat) delete game.stickers[seat]
    }
  }
  localStorage.setItem('ddzz-hide-stickers', hidden ? '1' : '0')
})

let stickerSequence = 0
export const STICKER_COOLDOWN_MS = 3000

function receiveSticker(seat: number, id: string) {
  if (!Number.isInteger(seat) || !game.view?.seats[seat]?.occupied) return
  if (seat !== game.seat && game.hideOtherStickers) return
  const sticker = findSticker(id)
  if (!sticker) return
  if (seat === game.seat) game.stickerReadyAt = Date.now() + STICKER_COOLDOWN_MS
  game.stickers[seat] = { sticker, sequence: ++stickerSequence }
}

function applyToken(incoming: string) {
  token = incoming
  localStorage.setItem('wz_token', incoming)
  const claims = decodeClaims(incoming)
  if (claims?.sub) {
    userId = Number(claims.sub)
    localStorage.setItem('wz_uid', claims.sub)
  }
  if (claims?.nick) {
    nickname = claims.nick
    localStorage.setItem('wz_nickname', claims.nick)
  }
  game.authenticated = !tokenExpired(incoming)
  game.userId = userId
  game.nickname = nickname
}

async function ensureToken(): Promise<boolean> {
  if (pendingHandoff) {
    const code = pendingHandoff
    pendingHandoff = ''
    try {
      const response = await fetch('/api/auth/handoff/exchange', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ code })
      })
      const payload = await response.json()
      if (payload.code !== 0 || !payload.data?.token) {
        throw new Error(payload.message ?? '进入牌桌失败')
      }
      applyToken(payload.data.token)
    } catch (error) {
      game.authenticated = false
      game.error = error instanceof Error ? error.message : '进入牌桌失败，请重新登录'
      window.setTimeout(() => redirectToLogin(), 1500)
      return false
    }
  }
  if (!token || tokenExpired(token)) {
    game.authenticated = false
    game.error = '登录已失效，请重新登录'
    return false
  }
  return true
}

let client: Client | null = null
let tableSubscription: StompSubscription | null = null
let handSubscription: StompSubscription | null = null
/** 只有“最近一桌”失效时才自动换桌；显式链接加入失败要保留错误提示。 */
let retryJoin = game.tableId === 0
/**
 * 广播是「至少一次」语义，重复投递的同一条状态直接丢弃，避免重复渲染。
 * 状态本身是幂等的，所以用内容指纹判断即可，不需要额外引入序号协议。
 */
let lastTableFingerprint = ''
const bubbleTimers: Record<number, number> = {}

function showBubble(seat: number, text: string) {
  const until = Date.now() + 4000
  game.bubbles[seat] = { text, until }
  window.clearTimeout(bubbleTimers[seat])
  bubbleTimers[seat] = window.setTimeout(() => {
    if ((game.bubbles[seat]?.until ?? 0) <= Date.now()) {
      delete game.bubbles[seat]
    }
  }, 4200)
}

function hintKey(): string {
  const view = game.view
  return view ? `${view.handId ?? ''}:${view.currentSeat}:${view.actions.length}` : ''
}

function authHeaders(): Record<string, string> {
  return token ? { Authorization: `Bearer ${token}` } : {}
}

async function refreshCoin(): Promise<void> {
  try {
    const response = await fetch('/api/auth/me', { headers: authHeaders() })
    if (!response.ok) {
      return
    }
    const payload = (await response.json()) as { code?: number; data?: { coin?: number } }
    if (payload.code === 0 && typeof payload.data?.coin === 'number') {
      game.coin = payload.data.coin
    }
  } catch {
    // 余额刷新失败不阻塞牌桌操作
  }
}

function setError(message: string) {
  game.error = message
  window.setTimeout(() => {
    if (game.error === message) {
      game.error = ''
    }
  }, 2500)
}

function send(destination: string, body: unknown): boolean {
  if (!client || !client.connected) {
    setError('连接已断开，请稍候重试')
    return false
  }
  client.publish({ destination, body: JSON.stringify(body) })
  return true
}

async function post<T>(path: string, body: unknown): Promise<T> {
  const response = await fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...authHeaders() },
    body: JSON.stringify(body)
  })
  let payload: { code?: number; message?: string; data?: T }
  try {
    payload = (await response.json()) as { code?: number; message?: string; data?: T }
  } catch {
    throw new Error('服务暂时不可用，请稍后重试')
  }
  if (payload.code !== 0) {
    throw new Error(payload.message ?? '请求失败')
  }
  return payload.data as T
}

async function quickJoin(): Promise<JoinResponse> {
  const response = await fetch('/api/games')
  const catalog: { data?: { gameCode: string; minBet: number; enabled: boolean; comingSoon: boolean }[] } = await response.json()
  const game = catalog.data?.find(g => g.gameCode === 'ddzz')
  if (!game?.enabled || game.comingSoon) throw new Error('斗地主暂未开放')
  const baseScore = game.minBet
  const rawMode = new URLSearchParams(location.search).get('mode')?.trim().toUpperCase()
  const gameMode: 'CLASSIC' | 'NO_SHUFFLE' = rawMode === 'NO_SHUFFLE' ? 'NO_SHUFFLE' : 'CLASSIC'
  return post<JoinResponse>('/api/tables/quick-join', { baseScore, gameMode }).catch((error) => {
    if (error instanceof Error && error.message.includes('牌桌已满')) {
      return post<JoinResponse>('/api/tables/quick-join', { baseScore, gameMode })
    }
    throw error
  })
}

function rememberTable(tableId: number) {
  localStorage.setItem(LAST_TABLE_KEY, String(tableId))
  const url = new URL(location.href)
  url.searchParams.set('tableId', String(tableId))
  url.searchParams.delete('roomCode')
  history.replaceState({}, '', url.toString())
}

function applyJoin(joined: JoinResponse): number {
  game.tableId = joined.tableId
  game.seat = joined.seat
  rememberTable(joined.tableId)
  return joined.tableId
}

function clearBubbleTimers() {
  for (const key of Object.keys(bubbleTimers)) {
    window.clearTimeout(bubbleTimers[Number(key)])
    delete bubbleTimers[Number(key)]
  }
}

function clearTable() {
  game.tableId = 0
  game.seat = -1
  game.status = 'IDLE'
  game.view = null
  game.hand = []
  game.selected = []
  game.message = ''
  game.dissolved = false
  game.bubbles = {}
  game.stickers = {}
  game.stickerReadyAt = 0
  clearBubbleTimers()
  resetHint()
  lastTableFingerprint = ''
  localStorage.removeItem(LAST_TABLE_KEY)
  const url = new URL(location.href)
  url.searchParams.delete('tableId')
  url.searchParams.delete('roomCode')
  history.replaceState({}, '', url.toString())
}

export async function ensureTable(): Promise<number> {
  if (game.tableId) {
    rememberTable(game.tableId)
    return game.tableId
  }

  const roomCode = new URLSearchParams(location.search).get('roomCode')
  if (roomCode) {
    retryJoin = false
    return applyJoin(await post<JoinResponse>('/api/tables/join-by-code', { roomCode }))
  }

  const last = Number(localStorage.getItem(LAST_TABLE_KEY) ?? 0)
  if (Number.isFinite(last) && last > 0) {
    retryJoin = true
    game.tableId = last
    rememberTable(last)
    return last
  }

  retryJoin = false
  return applyJoin(await quickJoin())
}

function subscribeTable(tableId: number) {
  if (!client?.connected) {
    return
  }
  tableSubscription?.unsubscribe()
  lastTableFingerprint = ''
  tableSubscription = client.subscribe(`/topic/table/${tableId}`, (frame) => {
    if (tableId !== game.tableId) return
    const rawBody = frame.body
    if (rawBody === lastTableFingerprint) {
      return
    }
    let event: StompPayload
    try {
      event = JSON.parse(rawBody) as StompPayload
    } catch {
      return
    }
    if (event.type === 'DISSOLVED') {
      game.stickers = {}
      game.dissolved = true
      game.error = '牌桌已被管理员解散'
      return
    }
    if (event.type === 'SYSTEM') {
      game.message = (event.payload as { message: string }).message
      window.setTimeout(() => {
        if (game.message === (event.payload as { message: string }).message) {
          game.message = ''
        }
      }, 3000)
      return
    }
    if (event.type === 'STICKER') {
      const payload = event.payload as { seat: number; id: string }
      if (payload) receiveSticker(payload.seat, payload.id)
      return
    }
    if (event.type === 'CHAT') {
      const payload = event.payload as { seat: number; text: string }
      showBubble(payload.seat, payload.text)
      return
    }
    if (event.type === 'TABLE') {
      lastTableFingerprint = rawBody
      const previous = game.view
      game.view = event.payload as TableView
      for (const seat of game.view.seats) {
        if (!seat.occupied || previous?.seats[seat.seat]?.nickname !== seat.nickname) {
          delete game.stickers[seat.seat]
        }
      }
      if (typeof game.view.serverTime === 'number' && game.view.serverTime > 0) {
        game.serverOffset = game.view.serverTime - Date.now()
      }
      game.status = game.view.status
      if (previous?.status !== game.view.status
        && (game.view.status === 'BIDDING' || game.view.status === 'SETTLE')) {
        void refreshCoin()
      }
      if (
        game.view.handId
        && game.view.seedCommit
        && game.view.status !== 'SETTLE'
        && !game.lockedCommits[game.view.handId]
      ) {
        game.lockedCommits[game.view.handId] = game.view.seedCommit
      }
      // 仅在新开一局、退出出牌阶段或刚结束己方回合时清空选牌；
      // 别人出牌期间提前选好的牌会保留到轮到自己时，方便直接点击出牌。
      const newHand = previous?.handId !== game.view.handId
      const leftPlaying = game.view.status !== 'PLAYING'
      const myTurnJustEnded =
        previous?.status === 'PLAYING'
        && previous?.currentSeat === game.seat
        && game.view.currentSeat !== game.seat
      if (newHand || leftPlaying || myTurnJustEnded) {
        game.selected = []
      }
      if (previous?.currentSeat !== game.view.currentSeat || newHand) {
        resetHint()
      }
      // 结算时后端会公开各家剩余手牌，顺带用手牌区展示自己的真实余牌。
      if (game.view.status === 'SETTLE' && game.seat >= 0) {
        const mine = game.view.seats[game.seat]
        if (mine) {
          game.hand = [...(mine.cards ?? [])]
          game.selected = []
          resetHint()
        }
      }
    }
  })
}

async function enterTable() {
  try {
    const tableId = await ensureTable()
    subscribeTable(tableId)
    send('/app/table/join', { tableId })
    reportPresence()
  } catch (error) {
    game.error = error instanceof Error ? error.message : String(error)
    window.setTimeout(() => (game.error = ''), 2500)
  }
}

let presenceTimer: number | undefined
function reportPresence() {
  if (game.connected && game.tableId && !document.hidden) {
    void post('/api/lobby/presence?gameCode=ddzz', {}).catch(() => undefined)
  }
}

export async function connect(): Promise<void> {
  if (!(await ensureToken())) {
    return
  }

  let transport: { webSocketFactory?: () => WebSocket; brokerURL?: string }
  if (WS_TRANSPORT === 'sockjs') {
    const { default: SockJS } = await import('sockjs-client')
    transport = { webSocketFactory: () => new SockJS(`${location.origin}/ws-sockjs`) as unknown as WebSocket }
  } else {
    transport = { brokerURL: WS_ORIGIN }
  }

  client = new Client({
    ...transport,
    beforeConnect: () => {
      if (client) {
        client.connectHeaders = { Authorization: `Bearer ${token}` }
      }
    },
    connectHeaders: { Authorization: `Bearer ${token}` },
    reconnectDelay: 3000,
    onConnect: () => {
      game.connected = true
      window.clearInterval(presenceTimer)
      presenceTimer = window.setInterval(reportPresence, 30_000)
      game.reconnecting = false
      game.error = ''
      void refreshCoin()

      handSubscription?.unsubscribe()
      handSubscription = client!.subscribe('/user/queue/hand', (frame) => {
        let event: StompPayload
        try {
          event = JSON.parse(frame.body) as StompPayload
        } catch {
          return
        }
        if (event.type === 'HAND') {
          const payload = event.payload as { seat: number; cards: string[] }
          game.hand = payload.cards
          game.seat = payload.seat
          game.selected = game.selected.filter((code) => payload.cards.includes(code))
        }
        if (event.type === 'HINT') {
          const payload = event.payload as { options: string[][] }
          const options = payload.options ?? []
          game.hintOptions = options
          game.hintIndex = 0
          game.hintKey = hintKey()
          if (options.length) {
            game.selected = [...options[0]]
          } else {
            game.message = '没有能压过上家的牌，只能选择不出'
            window.setTimeout(() => {
              if (game.message.startsWith('没有能压过')) {
                game.message = ''
              }
            }, 2500)
          }
        }
        if (event.type === 'JOINED') {
          game.seat = (event.payload as { seat: number }).seat
        }
        if (event.type === 'ERROR') {
          handleError((event.payload as { message: string }).message)
        }
      })

      if (!game.dissolved) {
        void enterTable()
      }
    },
    onStompError: (frame) => {
      const msg = frame.headers?.message ?? frame.body ?? '鉴权已失效，请重新登录'
      game.connected = false
      game.reconnecting = false
      if (msg.includes('令牌') || msg.includes('封禁') || msg.includes('过期') || msg.includes('登录')) {
        game.authenticated = false
        game.error = msg
        void client?.deactivate()
      } else {
        setError(msg)
      }
    },
    onDisconnect: () => {
      game.connected = false
      game.reconnecting = true
    },
    onWebSocketClose: () => {
      game.stickers = {}
      game.connected = false
      game.reconnecting = true
    },
    onWebSocketError: () => {
      game.connected = false
      game.reconnecting = true
    }
  })

  client.activate()
}

function isJoinFailure(message: string): boolean {
  return message.includes('牌桌不存在')
    || message.includes('房号不存在')
    || message.includes('对局已开始')
    || message.includes('牌桌已满')
}

/**
 * 牌桌已不存在 / 已开局 / 已满时自动换一张桌，避免玩家卡死在空页面。
 */
export function disconnect(): void {
  game.stickers = {}
  window.clearInterval(presenceTimer)
  tableSubscription?.unsubscribe()
  tableSubscription = null
  handSubscription?.unsubscribe()
  handSubscription = null
  clearBubbleTimers()
  if (client) {
    void client.deactivate()
    client = null
  }
  game.connected = false
  game.reconnecting = false
}

function handleError(message: string) {
  setError(message)
  if (retryJoin && game.seat < 0 && isJoinFailure(message)) {
    clearTable()
    void enterTable()
  }
}

export function toggleReady(): void {
  const seat = game.view?.seats[game.seat]
  const next = !seat?.ready
  send('/app/table/ready', { tableId: game.tableId, seat: game.seat, ready: next })
}

export function bid(score: number): void {
  send('/app/table/bid', { tableId: game.tableId, seat: game.seat, score })
}

export function toggleCard(code: string): void {
  const index = game.selected.indexOf(code)
  if (index >= 0) {
    game.selected.splice(index, 1)
  } else {
    game.selected.push(code)
  }
}

export function playSelected(): void {
  if (!game.selected.length) {
    setError('请先选牌')
    return
  }
  send('/app/table/play', { tableId: game.tableId, seat: game.seat, cards: [...game.selected] })
}

export function pass(): void {
  if (send('/app/table/pass', { tableId: game.tableId, seat: game.seat })) {
    game.selected = []
    resetHint()
  }
}

function resetHint() {
  game.hintOptions = []
  game.hintIndex = 0
  game.hintKey = ''
}

/**
 * 提示：首次点击向服务端要候选，之后同一回合内轮换候选，不重复请求。
 */
export function requestHint(): void {
  if (!canAct()) {
    return
  }
  const key = hintKey()
  if (key && game.hintKey === key && game.hintOptions.length) {
    game.hintIndex = (game.hintIndex + 1) % game.hintOptions.length
    game.selected = [...game.hintOptions[game.hintIndex]]
    return
  }
  resetHint()
  send('/app/table/hint', { tableId: game.tableId, seat: game.seat })
}

export function startTrustee(): void {
  send('/app/table/trustee', { tableId: game.tableId, seat: game.seat })
}

export function sendChat(text: string): boolean {
  const sticker = findSticker(text)
  if (sticker && Date.now() < game.stickerReadyAt) return false
  if (!send('/app/table/chat', { tableId: game.tableId, seat: game.seat, text })) return false
  if (sticker) game.stickerReadyAt = Date.now() + STICKER_COOLDOWN_MS
  return true
}

export function cancelTrustee(): void {
  send('/app/table/cancel-trustee', { tableId: game.tableId, seat: game.seat })
}

export function leaveTable(): void {
  if (game.seat >= 0) {
    send('/app/table/leave', { tableId: game.tableId, seat: game.seat })
  }
  clearTable()
  window.setTimeout(() => {
    disconnect()
    window.location.href = PORTAL_BASE
  }, 150)
}

export function inviteLink(): string {
  const code = game.view?.roomCode
  return code ? `${PORTAL_BASE}#/join?code=${encodeURIComponent(code)}` : PORTAL_BASE
}

export function isMyTurn(): boolean {
  return !!game.view && game.view.currentSeat === game.seat && game.status !== 'SETTLE'
}

export function canAct(): boolean {
  return game.view?.status === 'PLAYING' && isMyTurn()
}
