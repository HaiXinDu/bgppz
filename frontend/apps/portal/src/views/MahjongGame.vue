<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Client } from '@stomp/stompjs'
import { authState, currentToken, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import coinIcon from '../assets/coin.png'

interface FanGuideItem {
  name: string
  fan: string
  rule: string
}

interface MahjongConfigView {
  gameCode: string
  name: string
  enabled: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  basePresets: number[]
  fanGuide: FanGuideItem[]
}

interface WaitingTableSummary {
  tableId: string
  roomCode: string
  baseScore: number
  seated: number
  humans: number
}

interface MeldView {
  type: string
  tile: string
  fromSeat: number
}

interface SeatView {
  seat: number
  occupied: boolean
  nickname: string | null
  robot: boolean
  ready: boolean
  score: number
  handSize: number
  hand: string[]
  melds: MeldView[]
  discards: string[]
  delta: number
}

interface MahjongTableView {
  tableId: string
  roomCode: string
  status: 'WAITING' | 'PLAYING' | 'SETTLED' | string
  baseScore: number
  practice: boolean
  roundNo: number
  mySeat: number
  dealerSeat: number
  matchId: string | null
  phase: 'WAITING' | 'PLAYING' | 'CLAIMING' | 'SETTLED' | string
  currentSeat: number
  wallRemaining: number
  lastDrawnTile: string | null
  lastDiscardSeat: number | null
  lastDiscardTile: string | null
  canZimo: boolean
  legalKongs: string[]
  pendingActions: string[]
  tingTiles: string[]
  winnerSeat: number | null
  loserSeat: number | null
  winType: string | null
  fanNames: string[]
  multiplier: number
  turnDeadlineMs: number
  serverTimeMs: number
  seedCommit: string | null
  serverSeed: string | null
  myCoin: number | null
  seats: SeatView[]
}

const CN_NUMS = ['一', '二', '三', '四', '五', '六', '七', '八', '九']
const SUIT_LABEL: Record<string, string> = { W: '万', T: '条', B: '筒' }

const router = useRouter()
const config = ref<MahjongConfigView | null>(null)
const waitingTables = ref<WaitingTableSummary[]>([])
const table = ref<MahjongTableView | null>(null)
const baseScore = ref(5)
const roomCodeInput = ref('')
const selectedIndex = ref<number | null>(null)
const busy = ref(false)
const error = ref('')
const wsConnected = ref(false)
const clockOffsetMs = ref(0)
const nowMs = ref(Date.now())
const verifyMessage = ref('')

let stompClient: Client | null = null
let tickTimer: number | undefined
let pollTimer: number | undefined

const loggedIn = computed(() => isLoggedIn() && !!authState.user)

const turnRemainSec = computed(() => {
  if (!table.value || !table.value.turnDeadlineMs) return 0
  return Math.max(0, Math.ceil((table.value.turnDeadlineMs - nowMs.value) / 1000))
})

function relativeSeat(offset: number): SeatView | null {
  if (!table.value || table.value.mySeat < 0) return null
  const idx = (table.value.mySeat + offset) % 4
  return table.value.seats[idx] ?? null
}

const mySeatView = computed(() => relativeSeat(0))
const rightSeat = computed(() => relativeSeat(1))
const topSeat = computed(() => relativeSeat(2))
const leftSeat = computed(() => relativeSeat(3))

const isMyTurn = computed(() => {
  return !!table.value && table.value.phase === 'PLAYING' && table.value.currentSeat === table.value.mySeat
})

const myHandEntries = computed(() => {
  const hand = mySeatView.value?.hand ?? []
  const drawn = isMyTurn.value ? table.value?.lastDrawnTile : null
  let markedDrawn = false
  return hand.map((code, idx) => {
    const isDrawn = !!drawn && !markedDrawn && code === drawn && idx === hand.lastIndexOf(drawn)
    if (isDrawn) markedDrawn = true
    return { code, idx, isDrawn }
  })
})

function suitClass(code: string): string {
  if (code.startsWith('W')) return 'suit-w'
  if (code.startsWith('T')) return 'suit-t'
  if (code.startsWith('B')) return 'suit-b'
  return ''
}

function tileRankText(code: string): string {
  const n = Number(code.slice(1))
  return CN_NUMS[n - 1] ?? code.slice(1)
}

function tileSuitText(code: string): string {
  return SUIT_LABEL[code[0]] ?? code[0]
}

function tileFullLabel(code: string): string {
  return tileRankText(code) + tileSuitText(code)
}

function meldTypeLabel(type: string): string {
  switch (type) {
    case 'PONG': return '碰'
    case 'CONCEALED_KONG': return '暗杠'
    case 'ADD_KONG': return '补杠'
    case 'EXPOSED_KONG': return '明杠'
    default: return type
  }
}

function applyTableView(next: MahjongTableView | null) {
  table.value = next
  if (next) {
    clockOffsetMs.value = next.serverTimeMs - Date.now()
    nowMs.value = Date.now() + clockOffsetMs.value
    if (next.myCoin !== null && next.myCoin !== undefined) {
      updateCoinBalance(next.myCoin)
    }
    selectedIndex.value = null
  }
}

async function loadLobby() {
  try {
    const [cfg, waiting] = await Promise.all([
      http<MahjongConfigView>('/api/mahjong/config'),
      http<WaitingTableSummary[]>('/api/mahjong/tables').catch(() => [])
    ])
    config.value = cfg
    waitingTables.value = waiting
    if (cfg.basePresets.length && !cfg.basePresets.includes(baseScore.value)) {
      baseScore.value = cfg.basePresets[Math.min(1, cfg.basePresets.length - 1)]
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载麻将信息失败'
  }

  if (loggedIn.value) {
    try {
      const [me, active] = await Promise.all([
        http<{ coin: number }>('/api/auth/me'),
        http<MahjongTableView | null>('/api/mahjong/tables/active')
      ])
      updateCoinBalance(me.coin)
      if (active) {
        applyTableView(active)
      }
    } catch {
      // ignore if not in table
    }
  }
}

async function enterTable(call: () => Promise<MahjongTableView>) {
  if (!loggedIn.value) {
    router.push({ path: '/login', query: { redirect: '/games/mahjong' } })
    return
  }
  error.value = ''
  verifyMessage.value = ''
  busy.value = true
  try {
    const view = await call()
    applyTableView(view)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '进入麻将桌失败'
  } finally {
    busy.value = false
  }
}

function startPractice() {
  return enterTable(() => http<MahjongTableView>('/api/mahjong/practice', { body: { baseScore: baseScore.value } }))
}

function quickJoin() {
  return enterTable(() => http<MahjongTableView>('/api/mahjong/quick-join', { body: { baseScore: baseScore.value } }))
}

function createFriendRoom() {
  return enterTable(() => http<MahjongTableView>('/api/mahjong/friend-room', { body: { baseScore: baseScore.value } }))
}

function joinByCode(codeOverride?: string) {
  const code = (codeOverride ?? roomCodeInput.value).trim()
  if (!/^\d{6}$/.test(code)) {
    error.value = '请输入 6 位数字房号'
    return
  }
  return enterTable(() => http<MahjongTableView>('/api/mahjong/join-by-code', { body: { roomCode: code } }))
}

async function fillBotsAndStart() {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/fill-bots`, { body: {} }))
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '操作失败'
  } finally {
    busy.value = false
  }
}

async function readyNextRound() {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  verifyMessage.value = ''
  try {
    applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/ready`, { body: {} }))
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '准备失败'
  } finally {
    busy.value = false
  }
}

async function leaveTable() {
  if (!table.value) return
  try {
    await http(`/api/mahjong/tables/${table.value.tableId}/leave`, { body: {} })
  } catch {
    // ignore
  }
  table.value = null
  verifyMessage.value = ''
  await loadLobby()
}

function onTileClick(idx: number, code: string) {
  if (!isMyTurn.value || busy.value) return
  if (selectedIndex.value === idx) {
    doDiscard(code)
  } else {
    selectedIndex.value = idx
  }
}

async function doDiscard(code: string) {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(
      await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/discard`, {
        body: { tile: code }
      })
    )
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '出牌失败'
  } finally {
    busy.value = false
  }
}

async function doZimo() {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/zimo`, { body: {} }))
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '操作失败'
  } finally {
    busy.value = false
  }
}

async function doKong(tile: string) {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(
      await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/kong`, { body: { tile } })
    )
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '杠牌失败'
  } finally {
    busy.value = false
  }
}

async function doClaim(action: string) {
  if (!table.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    applyTableView(
      await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}/claim`, { body: { action } })
    )
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '操作失败'
  } finally {
    busy.value = false
  }
}

async function verifySeed() {
  if (!table.value?.serverSeed || !table.value?.seedCommit) return
  if (!window.crypto?.subtle) {
    verifyMessage.value = '当前环境不支持 WebCrypto SHA-256（需 HTTPS 或 localhost）'
    return
  }
  try {
    const hex = table.value.serverSeed.trim()
    const bytes = new Uint8Array(hex.length / 2)
    for (let i = 0; i < bytes.length; i++) {
      bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16)
    }
    const digest = await window.crypto.subtle.digest('SHA-256', bytes)
    const computed = Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
    verifyMessage.value =
      computed.toLowerCase() === table.value.seedCommit.toLowerCase()
        ? '✓ 牌墙种子核验通过：SHA-256(serverSeed) == seedCommit'
        : '✗ 哈希不一致'
  } catch {
    verifyMessage.value = '核验失败'
  }
}

function connectWs() {
  const token = currentToken()
  if (!token) return
  const wsProto = window.location.protocol === 'https:' ? 'wss' : 'ws'
  const client = new Client({
    brokerURL: `${wsProto}://${window.location.host}/ws`,
    connectHeaders: {
      Authorization: `Bearer ${token}`
    },
    reconnectDelay: 4000,
    onConnect: () => {
      wsConnected.value = true
      client.subscribe('/user/queue/mahjong', (frame) => {
        try {
          const payload = JSON.parse(frame.body) as MahjongTableView
          applyTableView(payload)
        } catch {
          // ignore
        }
      })
    },
    onWebSocketClose: () => {
      wsConnected.value = false
    },
    onStompError: () => {
      wsConnected.value = false
    }
  })
  client.activate()
  stompClient = client
}

onMounted(async () => {
  await loadLobby()
  if (loggedIn.value) {
    connectWs()
  }
  tickTimer = window.setInterval(() => {
    nowMs.value = Date.now() + clockOffsetMs.value
  }, 500)
  pollTimer = window.setInterval(async () => {
    if (table.value && !wsConnected.value && loggedIn.value) {
      try {
        applyTableView(await http<MahjongTableView>(`/api/mahjong/tables/${table.value.tableId}`))
      } catch {
        // ignore
      }
    } else if (!table.value) {
      try {
        waitingTables.value = await http<WaitingTableSummary[]>('/api/mahjong/tables')
      } catch {
        // ignore
      }
    }
  }, 1500)
})

watch(loggedIn, (val) => {
  if (val && !stompClient) {
    connectWs()
  }
})

onUnmounted(() => {
  if (tickTimer) window.clearInterval(tickTimer)
  if (pollTimer) window.clearInterval(pollTimer)
  if (stompClient) {
    stompClient.deactivate()
    stompClient = null
  }
})
</script>

<template>
  <section class="mj-page">
    <header class="page-head">
      <div>
        <p class="eyebrow">FOUR-PLAYER MAHJONG · TUI DAO HU</p>
        <h1>欢乐麻将 · 经典推倒胡</h1>
        <p class="lede">
          108 张万条筒纯推倒胡，支持自摸、点炮、碰杠、门前清/七对/碰碰胡/清一色番型与人机补位。
        </p>
      </div>
      <div class="head-actions">
        <span v-if="loggedIn" class="coin-chip">
          <img :src="coinIcon" class="coin-icon" alt="" />{{ authState.user?.coin ?? 0 }} 蛙币
        </span>
        <router-link class="ghost-link" to="/history">查看战绩与流水</router-link>
        <router-link class="ghost-link" to="/">返回大厅</router-link>
      </div>
    </header>

    <div v-if="config && !config.enabled" class="maintenance-banner" role="alert">
      欢乐麻将当前维护暂停中，请稍后再试。
    </div>

    <p v-if="error" class="error-box" role="alert">
      {{ error }}
      <router-link v-if="error.includes('不足')" to="/recharge" class="inline-link">去充值 ↗</router-link>
    </p>

    <!-- 大厅入口模式 -->
    <div v-if="!table" class="mj-lobby">
      <div class="lobby-main">
        <div class="entry-card">
          <div class="entry-head">
            <div>
              <p class="kicker">选择底分 · 4 人开桌</p>
              <h2>经典推倒胡（108 张）</h2>
            </div>
            <span class="seat-tag">●●●● 4人桌</span>
          </div>

          <div class="base-picker">
            <span>底分</span>
            <button
              v-for="b in config?.basePresets ?? [1, 2, 5, 10, 20, 50]"
              :key="b"
              type="button"
              class="base-pill"
              :class="{ active: baseScore === b }"
              @click="baseScore = b"
            >
              {{ b }}
            </button>
            <small>蛙币 / 番</small>
          </div>

          <div class="entry-actions">
            <button type="button" class="cta primary" :disabled="busy" @click="startPractice">
              <strong>人机练习 · 秒开</strong>
              <small>1 人 + 3 智能机器人，不扣蛙币</small>
            </button>
            <button type="button" class="cta gold" :disabled="busy" @click="quickJoin">
              <strong>快速匹配 · 真人场</strong>
              <small>底分 {{ baseScore }} 蛙币 · 自动匹配牌友</small>
            </button>
          </div>

          <div class="friend-row">
            <div class="code-box">
              <input
                v-model="roomCodeInput"
                maxlength="6"
                inputmode="numeric"
                placeholder="输入 6 位麻将房号"
                @keyup.enter="joinByCode()"
              />
              <button type="button" class="mini-btn" :disabled="busy" @click="joinByCode()">加入房间</button>
            </div>
            <button type="button" class="mini-btn outline" :disabled="busy" @click="createFriendRoom">
              创建好友房
            </button>
          </div>
        </div>

        <div class="panel" style="margin-top: 16px;">
          <div class="panel-head">
            <h3>正在等人的麻将桌</h3>
            <span>{{ waitingTables.length }} 桌</span>
          </div>
          <p v-if="!waitingTables.length" class="empty">暂无等待中的真人麻将桌，可直接开一局或选人机练习。</p>
          <ul v-else class="wait-list">
            <li v-for="w in waitingTables" :key="w.tableId">
              <span class="room-code">{{ w.roomCode }}</span>
              <span>{{ w.seated }}/4 人 · 底分 {{ w.baseScore }} 蛙币</span>
              <button type="button" class="mini-btn" :disabled="busy" @click="joinByCode(w.roomCode)">加入</button>
            </li>
          </ul>
        </div>
      </div>

      <aside class="lobby-side">
        <div class="panel">
          <h3>推倒胡番型表</h3>
          <ul class="fan-list">
            <li v-for="f in config?.fanGuide ?? []" :key="f.name">
              <div class="fan-top">
                <strong>{{ f.name }}</strong>
                <span>{{ f.fan }}</span>
              </div>
              <p>{{ f.rule }}</p>
            </li>
          </ul>
        </div>
      </aside>
    </div>

    <!-- 牌桌对战模式 -->
    <div v-else class="mj-table-wrap">
      <div class="table-top-bar">
        <div class="t-meta">
          <span class="room-pill">房号 {{ table.roomCode }}</span>
          <span v-if="table.practice" class="mode-pill practice">人机练习（免蛙币）</span>
          <span v-else class="mode-pill real">真人蛙币场 · 底分 {{ table.baseScore }}</span>
          <span class="wall-pill">第 {{ Math.max(1, table.roundNo) }} 局 · 余牌 {{ table.wallRemaining }} 张</span>
          <span class="ws-pill" :class="{ on: wsConnected }">{{ wsConnected ? '实时' : '轮询' }}</span>
        </div>
        <div class="t-ops">
          <button
            v-if="table.status === 'WAITING'"
            type="button"
            class="mini-btn gold"
            :disabled="busy"
            @click="fillBotsAndStart"
          >
            补齐人机立即开局
          </button>
          <button type="button" class="mini-btn danger" @click="leaveTable">离开牌桌</button>
        </div>
      </div>

      <div class="felt-table">
        <!-- 对家（上） -->
        <div class="seat-box seat-top" :class="{ active: table.phase === 'PLAYING' && table.currentSeat === topSeat?.seat }">
          <div class="seat-head">
            <strong>{{ topSeat?.occupied ? topSeat.nickname : '等待入座…' }}</strong>
            <span v-if="topSeat?.seat === table.dealerSeat" class="dealer-tag">庄</span>
            <span class="score-tag">{{ topSeat?.score ?? 0 }}</span>
          </div>
          <div class="opp-backs">
            <i v-for="n in topSeat?.handSize ?? 0" :key="n" class="tile-back sm"></i>
          </div>
          <div v-if="topSeat?.melds.length" class="meld-row">
            <span v-for="(m, i) in topSeat.melds" :key="i" class="meld-chip">
              {{ meldTypeLabel(m.type) }} {{ tileFullLabel(m.tile) }}
            </span>
          </div>
          <div class="river">
            <span v-for="(d, i) in topSeat?.discards ?? []" :key="i" class="river-tile" :class="suitClass(d)">
              {{ tileFullLabel(d) }}
            </span>
          </div>
        </div>

        <div class="middle-row">
          <!-- 上家（左） -->
          <div class="seat-box seat-side" :class="{ active: table.phase === 'PLAYING' && table.currentSeat === leftSeat?.seat }">
            <div class="seat-head">
              <strong>{{ leftSeat?.occupied ? leftSeat.nickname : '等待入座…' }}</strong>
              <span v-if="leftSeat?.seat === table.dealerSeat" class="dealer-tag">庄</span>
              <span class="score-tag">{{ leftSeat?.score ?? 0 }}</span>
            </div>
            <div class="opp-backs">
              <i v-for="n in leftSeat?.handSize ?? 0" :key="n" class="tile-back sm"></i>
            </div>
            <div v-if="leftSeat?.melds.length" class="meld-row">
              <span v-for="(m, i) in leftSeat.melds" :key="i" class="meld-chip">
                {{ meldTypeLabel(m.type) }} {{ tileFullLabel(m.tile) }}
              </span>
            </div>
            <div class="river">
              <span v-for="(d, i) in leftSeat?.discards ?? []" :key="i" class="river-tile" :class="suitClass(d)">
                {{ tileFullLabel(d) }}
              </span>
            </div>
          </div>

          <!-- 中央指示区 -->
          <div class="center-compass">
            <template v-if="table.status === 'WAITING'">
              <p class="compass-title">等待牌友就位（{{ table.seats.filter((s) => s.occupied).length }}/4）</p>
              <p class="compass-sub">把房号 <b>{{ table.roomCode }}</b> 分享给好友，或点击上方「补齐人机立即开局」</p>
            </template>
            <template v-else-if="table.phase === 'PLAYING'">
              <span class="turn-badge">
                {{ isMyTurn ? '轮到你出牌' : `等待 ${table.seats[table.currentSeat]?.nickname ?? ''} 出牌` }}
              </span>
              <strong class="timer">{{ turnRemainSec }}s</strong>
              <div v-if="table.lastDiscardTile" class="last-discard">
                <span>最新出牌</span>
                <div class="mj-tile md" :class="suitClass(table.lastDiscardTile)">
                  <b>{{ tileRankText(table.lastDiscardTile) }}</b>
                  <small>{{ tileSuitText(table.lastDiscardTile) }}</small>
                </div>
              </div>
            </template>
            <template v-else-if="table.phase === 'CLAIMING'">
              <span class="turn-badge claim">碰 / 杠 / 胡 响应中</span>
              <strong class="timer">{{ turnRemainSec }}s</strong>
              <div v-if="table.lastDiscardTile" class="last-discard">
                <span>{{ table.seats[table.lastDiscardSeat ?? 0]?.nickname }} 打出</span>
                <div class="mj-tile md" :class="suitClass(table.lastDiscardTile)">
                  <b>{{ tileRankText(table.lastDiscardTile) }}</b>
                  <small>{{ tileSuitText(table.lastDiscardTile) }}</small>
                </div>
              </div>
            </template>
            <template v-else>
              <span class="turn-badge settled">本局已结算</span>
              <p class="compass-sub">
                {{
                  table.winType === 'DRAW'
                    ? '流局和牌'
                    : `${table.seats[table.winnerSeat ?? 0]?.nickname} ${table.winType === 'ZIMO' ? '自摸' : '接炮胡牌'} · ${table.fanNames.join(' ')} (×${table.multiplier})`
                }}
              </p>
            </template>
          </div>

          <!-- 下家（右） -->
          <div class="seat-box seat-side" :class="{ active: table.phase === 'PLAYING' && table.currentSeat === rightSeat?.seat }">
            <div class="seat-head">
              <strong>{{ rightSeat?.occupied ? rightSeat.nickname : '等待入座…' }}</strong>
              <span v-if="rightSeat?.seat === table.dealerSeat" class="dealer-tag">庄</span>
              <span class="score-tag">{{ rightSeat?.score ?? 0 }}</span>
            </div>
            <div class="opp-backs">
              <i v-for="n in rightSeat?.handSize ?? 0" :key="n" class="tile-back sm"></i>
            </div>
            <div v-if="rightSeat?.melds.length" class="meld-row">
              <span v-for="(m, i) in rightSeat.melds" :key="i" class="meld-chip">
                {{ meldTypeLabel(m.type) }} {{ tileFullLabel(m.tile) }}
              </span>
            </div>
            <div class="river">
              <span v-for="(d, i) in rightSeat?.discards ?? []" :key="i" class="river-tile" :class="suitClass(d)">
                {{ tileFullLabel(d) }}
              </span>
            </div>
          </div>
        </div>

        <!-- 自己（下） -->
        <div class="my-area" :class="{ active: isMyTurn }">
          <div class="my-head">
            <div class="my-info">
              <strong>{{ mySeatView?.nickname ?? '我' }}</strong>
              <span v-if="mySeatView?.seat === table.dealerSeat" class="dealer-tag">庄</span>
              <span class="score-tag">局累计 {{ mySeatView?.score ?? 0 }}</span>
              <span v-if="table.tingTiles.length" class="ting-tag">
                听牌：{{ table.tingTiles.map(tileFullLabel).join('、') }}
              </span>
            </div>

            <div v-if="mySeatView?.melds.length" class="meld-row">
              <span v-for="(m, i) in mySeatView.melds" :key="i" class="meld-chip">
                {{ meldTypeLabel(m.type) }} {{ tileFullLabel(m.tile) }}
              </span>
            </div>
          </div>

          <div v-if="mySeatView?.discards.length" class="river mine">
            <span v-for="(d, i) in mySeatView.discards" :key="i" class="river-tile" :class="suitClass(d)">
              {{ tileFullLabel(d) }}
            </span>
          </div>

          <!-- 行动按钮 -->
          <div v-if="isMyTurn && (table.canZimo || table.legalKongs.length || selectedIndex !== null)" class="action-bar">
            <button v-if="table.canZimo" type="button" class="act-btn hu" :disabled="busy" @click="doZimo">
              自摸胡
            </button>
            <button
              v-for="k in table.legalKongs"
              :key="k"
              type="button"
              class="act-btn kong"
              :disabled="busy"
              @click="doKong(k)"
            >
              杠 {{ tileFullLabel(k) }}
            </button>
            <button
              v-if="selectedIndex !== null && myHandEntries[selectedIndex]"
              type="button"
              class="act-btn discard"
              :disabled="busy"
              @click="doDiscard(myHandEntries[selectedIndex].code)"
            >
              打出 {{ tileFullLabel(myHandEntries[selectedIndex].code) }}
            </button>
          </div>

          <div v-if="table.phase === 'CLAIMING' && table.pendingActions.length" class="action-bar">
            <button
              v-for="act in table.pendingActions"
              :key="act"
              type="button"
              class="act-btn"
              :class="{
                hu: act === 'HU',
                kong: act === 'KONG',
                pong: act === 'PONG',
                pass: act === 'PASS'
              }"
              :disabled="busy"
              @click="doClaim(act)"
            >
              {{ act === 'HU' ? '胡' : act === 'KONG' ? '明杠' : act === 'PONG' ? '碰' : '过' }}
            </button>
          </div>

          <!-- 我的手牌 -->
          <div class="hand-rack">
            <button
              v-for="entry in myHandEntries"
              :key="`${entry.idx}-${entry.code}`"
              type="button"
              class="mj-tile lg"
              :class="[
                suitClass(entry.code),
                { selected: selectedIndex === entry.idx, drawn: entry.isDrawn, clickable: isMyTurn }
              ]"
              :disabled="!isMyTurn || busy"
              @click="onTileClick(entry.idx, entry.code)"
            >
              <b>{{ tileRankText(entry.code) }}</b>
              <small>{{ tileSuitText(entry.code) }}</small>
              <em v-if="entry.isDrawn">摸</em>
            </button>
          </div>
        </div>
      </div>

      <!-- 结算面板 -->
      <section v-if="table.status === 'SETTLED'" class="settle-panel">
        <div class="settle-head">
          <div>
            <h3>
              {{
                table.winType === 'DRAW'
                  ? '本局流局'
                  : `${table.seats[table.winnerSeat ?? 0]?.nickname} 获胜（${table.winType === 'ZIMO' ? '自摸' : '接炮'}）`
              }}
            </h3>
            <p class="settle-sub">
              番型：{{ table.fanNames.join(' · ') || '平胡' }} · 倍数 ×{{ table.multiplier }}
            </p>
          </div>
          <div class="settle-btns">
            <button
              type="button"
              class="mini-btn gold"
              :disabled="busy || !!mySeatView?.ready"
              @click="readyNextRound"
            >
              {{ mySeatView?.ready ? '已准备，等待其他玩家…' : '再来一局' }}
            </button>
            <button type="button" class="mini-btn" @click="leaveTable">返回大厅</button>
          </div>
        </div>

        <ul class="settle-seats">
          <li v-for="s in table.seats" :key="s.seat">
            <div class="ss-top">
              <strong>{{ s.nickname }}</strong>
              <span v-if="s.seat === table.winnerSeat" class="win-tag">胜出</span>
              <span class="ss-delta" :class="{ plus: s.delta > 0, minus: s.delta < 0 }">
                {{ s.delta > 0 ? `+${s.delta}` : s.delta }}
              </span>
            </div>
            <div class="ss-hand">
              <span v-for="(m, mi) in s.melds" :key="`m-${mi}`" class="meld-chip">
                {{ meldTypeLabel(m.type) }} {{ tileFullLabel(m.tile) }}
              </span>
              <span v-for="(c, ci) in s.hand" :key="`h-${ci}`" class="river-tile" :class="suitClass(c)">
                {{ tileFullLabel(c) }}
              </span>
            </div>
          </li>
        </ul>

        <div v-if="table.serverSeed" class="seed-box">
          <span>Commit：<code>{{ table.seedCommit }}</code></span>
          <span>Seed：<code>{{ table.serverSeed }}</code></span>
          <button type="button" class="mini-btn" @click="verifySeed">核验发牌种子</button>
          <span v-if="verifyMessage" class="verify-ok">{{ verifyMessage }}</span>
        </div>
      </section>
    </div>
  </section>
</template>

<style scoped>
.mj-page { padding: 34px 0 36px; }
.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 18px; margin-bottom: 20px; flex-wrap: wrap; }
.eyebrow { margin: 0 0 8px; color: var(--gold); font-size: 10px; letter-spacing: 0.2em; }
h1 { margin: 0; font-size: clamp(28px, 4vw, 40px); letter-spacing: -0.04em; }
.lede { margin: 8px 0 0; color: var(--muted); font-size: 12.5px; }
.head-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.coin-chip {
  display: inline-flex; align-items: center; gap: 5px; padding: 7px 12px;
  border: 1px solid var(--line); border-radius: 8px; background: rgba(255, 255, 255, 0.03);
  color: var(--gold-hi); font-size: 12px; font-variant-numeric: tabular-nums;
}
.coin-icon { width: 14px; height: 14px; }
.ghost-link {
  padding: 8px 14px; border: 1px solid var(--line-strong); border-radius: 8px;
  color: #d2ddd7; font-size: 12px; text-decoration: none;
}
.ghost-link:hover { border-color: var(--gold); color: var(--gold-hi); }

.maintenance-banner {
  margin-bottom: 16px; padding: 11px 14px; border: 1px solid rgba(240, 133, 124, 0.4);
  border-radius: 9px; background: rgba(180, 35, 24, 0.14); color: #f4a49d; font-size: 12.5px;
}
.error-box {
  margin: 0 0 16px; padding: 10px 13px; border: 1px solid rgba(240, 133, 124, 0.35);
  border-radius: 8px; background: rgba(180, 35, 24, 0.12); color: #f0857c; font-size: 12.5px;
}
.inline-link { margin-left: 10px; color: var(--gold-hi); text-decoration: underline; }

.mj-lobby { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(260px, 0.8fr); gap: 22px; align-items: start; }
.entry-card {
  padding: 24px; border: 1px solid rgba(130, 213, 170, 0.24); border-radius: 16px;
  background: linear-gradient(135deg, #13281f, #112228);
}
.entry-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; }
.kicker { margin: 0 0 5px; color: var(--mint); font-size: 11px; }
.entry-head h2 { margin: 0; font-size: 20px; }
.seat-tag { color: var(--gold-hi); font-size: 11px; }
.base-picker { display: flex; align-items: center; flex-wrap: wrap; gap: 7px; margin: 16px 0; font-size: 12px; color: var(--muted); }
.base-pill {
  min-width: 38px; height: 32px; padding: 0 10px; border: 1px solid var(--line-strong); border-radius: 8px;
  background: rgba(255, 255, 255, 0.03); color: var(--text); font-size: 12px; cursor: pointer;
}
.base-pill.active { border-color: var(--gold-hi); background: var(--gold-hi); color: var(--ink); font-weight: 700; }
.entry-actions { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.cta {
  display: flex; flex-direction: column; gap: 4px; padding: 14px 16px; border-radius: 10px;
  text-align: left; cursor: pointer; border: 1px solid transparent;
}
.cta.primary { background: rgba(130, 213, 170, 0.14); border-color: rgba(130, 213, 170, 0.45); color: var(--text); }
.cta.gold { background: var(--gold-hi); border-color: var(--gold-hi); color: var(--ink); }
.cta strong { font-size: 14px; }
.cta small { font-size: 11px; opacity: 0.8; }
.cta:disabled { opacity: 0.55; cursor: not-allowed; }
.friend-row { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 16px; padding-top: 14px; border-top: 1px solid var(--line); }
.code-box { display: flex; flex: 1; gap: 7px; min-width: 220px; }
.code-box input {
  flex: 1; height: 36px; padding: 0 11px; border: 1px solid var(--line-strong); border-radius: 8px;
  background: rgba(7, 13, 17, 0.72); color: var(--text); font-size: 12.5px;
}

.panel { padding: 18px; border: 1px solid var(--line); border-radius: 12px; background: rgba(17, 26, 32, 0.85); }
.panel h3 { margin: 0 0 10px; font-size: 14px; }
.panel-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.panel-head span { color: var(--faint); font-size: 11px; }
.empty { color: var(--faint); font-size: 12px; margin: 4px 0; }
.wait-list, .fan-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 8px; }
.wait-list li { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 8px 10px; border: 1px solid var(--line); border-radius: 8px; font-size: 12px; }
.room-code { color: var(--gold-hi); font-weight: 700; font-family: ui-monospace, monospace; }
.fan-list li { padding: 8px 10px; border-radius: 8px; background: rgba(255, 255, 255, 0.025); }
.fan-top { display: flex; justify-content: space-between; font-size: 12.5px; }
.fan-top span { color: var(--gold-hi); font-weight: 700; }
.fan-list p { margin: 3px 0 0; color: var(--muted); font-size: 11px; }

.mini-btn {
  padding: 7px 12px; border: 1px solid var(--line-strong); border-radius: 8px;
  background: rgba(255, 255, 255, 0.05); color: var(--text); font-size: 12px; cursor: pointer;
}
.mini-btn.gold { border-color: var(--gold-hi); background: var(--gold-hi); color: var(--ink); font-weight: 700; }
.mini-btn.danger { border-color: rgba(240, 133, 124, 0.45); color: #f4a49d; }
.mini-btn:disabled { opacity: 0.5; cursor: not-allowed; }

.table-top-bar {
  display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px;
  margin-bottom: 14px; padding: 12px 16px; border: 1px solid var(--line); border-radius: 12px; background: rgba(17, 26, 32, 0.9);
}
.t-meta, .t-ops { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.room-pill { padding: 4px 10px; border-radius: 999px; background: rgba(232, 189, 112, 0.14); color: var(--gold-hi); font-size: 12px; font-weight: 700; }
.mode-pill { padding: 4px 10px; border-radius: 999px; font-size: 11px; }
.mode-pill.practice { background: rgba(130, 213, 170, 0.14); color: var(--mint); }
.mode-pill.real { background: rgba(124, 199, 255, 0.14); color: var(--ice); }
.wall-pill { color: var(--muted); font-size: 12px; }
.ws-pill { padding: 3px 8px; border-radius: 999px; border: 1px solid var(--line); font-size: 10.5px; color: var(--muted); }
.ws-pill.on { border-color: rgba(130, 213, 170, 0.4); color: var(--mint); }

.felt-table {
  display: flex; flex-direction: column; gap: 12px; padding: 16px;
  border: 1px solid rgba(130, 213, 170, 0.22); border-radius: 16px;
  background: radial-gradient(circle at 50% 45%, #164434, #0d271e);
}
.seat-box {
  padding: 10px 12px; border: 1px solid rgba(255, 255, 255, 0.12); border-radius: 11px;
  background: rgba(8, 17, 14, 0.56);
}
.seat-box.active, .my-area.active { border-color: var(--gold-hi); box-shadow: 0 0 18px rgba(242, 212, 154, 0.2); }
.seat-top { width: min(100%, 480px); margin: 0 auto; }
.middle-row { display: grid; grid-template-columns: minmax(0, 1fr) 240px minmax(0, 1fr); gap: 12px; align-items: stretch; }
.seat-head { display: flex; align-items: center; gap: 6px; font-size: 12.5px; margin-bottom: 6px; }
.dealer-tag { padding: 1px 6px; border-radius: 4px; background: var(--gold-hi); color: var(--ink); font-size: 10px; font-weight: 700; }
.score-tag { margin-left: auto; color: var(--gold); font-size: 11px; font-variant-numeric: tabular-nums; }

.opp-backs { display: flex; flex-wrap: wrap; gap: 3px; min-height: 18px; }
.tile-back.sm {
  width: 12px; height: 18px; border-radius: 3px; display: inline-block;
  background: linear-gradient(145deg, #277355, #184e39); border: 1px solid rgba(255, 255, 255, 0.25);
}
.meld-row { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 6px; }
.meld-chip {
  padding: 2px 7px; border: 1px solid rgba(232, 189, 112, 0.35); border-radius: 5px;
  background: rgba(232, 189, 112, 0.1); color: var(--gold-hi); font-size: 11px;
}
.river { display: flex; flex-wrap: wrap; gap: 4px; margin-top: 7px; }
.river-tile {
  padding: 2px 5px; border-radius: 4px; background: #f1efe7; font-size: 10.5px; font-weight: 700;
}

.center-compass {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 6px;
  padding: 14px; border: 1px solid rgba(232, 189, 112, 0.25); border-radius: 12px;
  background: rgba(7, 15, 13, 0.72); text-align: center;
}
.compass-title { margin: 0; font-size: 13px; color: var(--gold-hi); }
.compass-sub { margin: 0; font-size: 11.5px; color: var(--muted); line-height: 1.5; }
.turn-badge { padding: 3px 10px; border-radius: 999px; background: rgba(130, 213, 170, 0.15); color: var(--mint); font-size: 11.5px; }
.turn-badge.claim { background: rgba(232, 189, 112, 0.18); color: var(--gold-hi); }
.turn-badge.settled { background: rgba(124, 199, 255, 0.15); color: var(--ice); }
.timer { font-size: 24px; color: var(--gold-hi); font-variant-numeric: tabular-nums; }
.last-discard { display: flex; flex-direction: column; align-items: center; gap: 4px; font-size: 11px; color: var(--muted); }

.my-area {
  padding: 14px; border: 1px solid rgba(255, 255, 255, 0.14); border-radius: 12px;
  background: rgba(8, 17, 14, 0.68);
}
.my-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; margin-bottom: 8px; }
.my-info { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; font-size: 13px; }
.ting-tag { padding: 2px 9px; border-radius: 999px; background: rgba(232, 189, 112, 0.16); color: var(--gold-hi); font-size: 11.5px; }

.action-bar { display: flex; flex-wrap: wrap; gap: 8px; margin: 10px 0; }
.act-btn {
  padding: 8px 16px; border: 0; border-radius: 8px; font-size: 13px; font-weight: 700; cursor: pointer;
}
.act-btn.hu { background: linear-gradient(135deg, #ff7d75, #cf342e); color: #fff; }
.act-btn.kong { background: #3b82f6; color: #fff; }
.act-btn.pong { background: #10b981; color: #0b1e16; }
.act-btn.discard { background: var(--gold-hi); color: var(--ink); }
.act-btn.pass { background: rgba(255, 255, 255, 0.12); color: var(--text); }

.hand-rack { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; }
.mj-tile {
  position: relative; display: flex; flex-direction: column; align-items: center; justify-content: center;
  border: 1px solid #c9c3b4; border-bottom: 4px solid #b3ad9c; border-radius: 7px;
  background: linear-gradient(180deg, #faf8f2, #e9e4d5); user-select: none;
}
.mj-tile.md { width: 42px; height: 56px; }
.mj-tile.lg { width: 46px; height: 64px; cursor: default; transition: transform 120ms ease; }
.mj-tile.lg.clickable { cursor: pointer; }
.mj-tile.lg.clickable:hover { transform: translateY(-4px); }
.mj-tile.lg.selected { transform: translateY(-12px); border-color: var(--gold-deep); box-shadow: 0 8px 18px rgba(0, 0, 0, 0.45); }
.mj-tile.lg.drawn { margin-left: 10px; }
.mj-tile b { font-size: 16px; line-height: 1.05; }
.mj-tile small { font-size: 11.5px; font-weight: 700; }
.mj-tile em {
  position: absolute; top: -7px; right: -4px; padding: 0 4px; border-radius: 4px;
  background: var(--gold); color: var(--ink); font-style: normal; font-size: 9px; font-weight: 700;
}
.suit-w { color: #b92424; }
.suit-t { color: #197343; }
.suit-b { color: #1c5ea8; }

.settle-panel {
  margin-top: 16px; padding: 18px; border: 1px solid rgba(232, 189, 112, 0.35);
  border-radius: 14px; background: rgba(17, 26, 32, 0.92);
}
.settle-head { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px; margin-bottom: 14px; }
.settle-head h3 { margin: 0; font-size: 17px; color: var(--gold-hi); }
.settle-sub { margin: 4px 0 0; color: var(--muted); font-size: 12px; }
.settle-btns { display: flex; gap: 8px; }
.settle-seats { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.settle-seats li { padding: 10px 12px; border: 1px solid var(--line); border-radius: 10px; background: rgba(255, 255, 255, 0.02); }
.ss-top { display: flex; align-items: center; gap: 8px; margin-bottom: 7px; font-size: 13px; }
.win-tag { padding: 1px 6px; border-radius: 4px; background: rgba(130, 213, 170, 0.16); color: var(--mint); font-size: 10.5px; }
.ss-delta { margin-left: auto; font-weight: 700; font-variant-numeric: tabular-nums; }
.ss-delta.plus { color: var(--mint); }
.ss-delta.minus { color: #f0857c; }
.ss-hand { display: flex; flex-wrap: wrap; gap: 4px; }
.seed-box {
  margin-top: 12px; padding-top: 10px; border-top: 1px dashed var(--line);
  display: flex; flex-wrap: wrap; align-items: center; gap: 10px; font-size: 11px; color: var(--muted);
}
.seed-box code { color: #d5e2dc; word-break: break-all; }
.verify-ok { color: var(--mint); }

@media (max-width: 960px) {
  .mj-lobby { grid-template-columns: 1fr; }
  .middle-row { grid-template-columns: 1fr; }
  .entry-actions { grid-template-columns: 1fr; }
  .settle-seats { grid-template-columns: 1fr; }
}
</style>
