<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Client } from '@stomp/stompjs'
import { authState, currentToken, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import coinIcon from '../assets/coin.png'

interface RoundView {
  roundId: string
  roundNo: string
  status: 'BETTING' | 'SPINNING' | 'SETTLED' | string
  betOpenAtMs: number | null
  betCloseAtMs: number | null
  settleAtMs: number | null
  nextRoundAtMs: number | null
  settledAtMs: number | null
  settledAt: string | null
  seedCommit: string
  serverSeed: string | null
  winningNumber: number | null
  winningColor: 'GREEN' | 'RED' | 'BLACK' | null
  betCount: number
  totalBet: number
  totalPayout: number
  winnerCount: number
}

interface RouletteStateView {
  gameCode: string
  name: string
  enabled: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  bettingSeconds?: number
  spinningSeconds?: number
  resultSeconds?: number
  chipPresets: number[]
  wheelOrder: number[]
  serverTimeMs: number
  round: RoundView | null
  areaTotals: Record<string, number>
  recentHistory: RoundView[]
}

interface BetView {
  betId: string
  roundId: string
  roundNo: string
  betType: string
  label: string
  betNumber: number | null
  betKey: string
  betAmount: number
  multiplier: number
  status: 'PENDING' | 'WON' | 'LOST' | string
  payoutAmount: number
  createdAt: string | null
}

interface PlaceBetResult {
  bet: BetView
  balanceAfter: number
  areaTotals: Record<string, number>
}

interface BatchBetResult {
  bets: BetView[]
  balanceAfter: number
  areaTotals: Record<string, number>
}

const DEFAULT_WHEEL = [
  0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10,
  5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26
]
const RED_SET = new Set([1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36])

const router = useRouter()
const state = ref<RouletteStateView | null>(null)
const myBets = ref<BetView[]>([])
const selectedChip = ref(50)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const wsConnected = ref(false)
const clockOffsetMs = ref(0)
const nowMs = ref(Date.now())
const wheelAngle = ref(0)
const spinningRoundNo = ref('')
const verifyOpenId = ref<string | null>(null)
const verifyStatus = ref<Record<string, string>>({})

let stompClient: Client | null = null
let tickTimer: number | undefined
let pollTimer: number | undefined

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const round = computed(() => state.value?.round ?? null)
const wheelNumbers = computed(() => (state.value?.wheelOrder?.length ? state.value.wheelOrder : DEFAULT_WHEEL))
const areaTotals = computed(() => state.value?.areaTotals ?? {})
const recentHistory = computed(() => state.value?.recentHistory ?? [])

const betRemainSec = computed(() => {
  const closeAt = round.value?.betCloseAtMs
  if (!closeAt) return 0
  return Math.max(0, Math.ceil((closeAt - nowMs.value) / 1000))
})

const settleRemainSec = computed(() => {
  const settleAt = round.value?.settleAtMs
  if (!settleAt) return 0
  return Math.max(0, Math.ceil((settleAt - nowMs.value) / 1000))
})

const nextRoundRemainSec = computed(() => {
  const nextAt = round.value?.nextRoundAtMs
  if (!nextAt) return 0
  return Math.max(0, Math.ceil((nextAt - nowMs.value) / 1000))
})

const canBet = computed(() => {
  return !!state.value?.enabled && round.value?.status === 'BETTING' && betRemainSec.value > 0
})

const myCurrentRoundBets = computed(() => {
  const rId = round.value?.roundId
  if (!rId) return {} as Record<string, number>
  const map: Record<string, number> = {}
  for (const bet of myBets.value) {
    if (bet.roundId === rId) {
      map[bet.betKey] = (map[bet.betKey] ?? 0) + bet.betAmount
    }
  }
  return map
})

const lastRoundBets = computed(() => {
  if (!myBets.value.length) return [] as BetView[]
  const curId = round.value?.roundId
  const targetBet = myBets.value.find((b) => b.roundId !== curId)
  if (!targetBet) return [] as BetView[]
  return myBets.value.filter((b) => b.roundId === targetBet.roundId)
})

const colorCounts = computed(() => {
  let red = 0
  let black = 0
  let green = 0
  for (const item of recentHistory.value) {
    if (item.winningColor === 'RED') red++
    else if (item.winningColor === 'BLACK') black++
    else if (item.winningColor === 'GREEN') green++
  }
  return { red, black, green }
})

const wheelSectors = computed(() => {
  const nums = wheelNumbers.value
  const n = nums.length
  const step = 360 / n
  const rOuter = 148
  const rInner = 64
  const rText = 123

  return nums.map((num, idx) => {
    const startDeg = idx * step - step / 2 - 90
    const endDeg = startDeg + step
    const midDeg = idx * step - 90

    const startRad = (startDeg * Math.PI) / 180
    const endRad = (endDeg * Math.PI) / 180
    const midRad = (midDeg * Math.PI) / 180

    const x1 = 160 + rOuter * Math.cos(startRad)
    const y1 = 160 + rOuter * Math.sin(startRad)
    const x2 = 160 + rOuter * Math.cos(endRad)
    const y2 = 160 + rOuter * Math.sin(endRad)
    const x3 = 160 + rInner * Math.cos(endRad)
    const y3 = 160 + rInner * Math.sin(endRad)
    const x4 = 160 + rInner * Math.cos(startRad)
    const y4 = 160 + rInner * Math.sin(startRad)

    const d = `M ${x1.toFixed(2)} ${y1.toFixed(2)} A ${rOuter} ${rOuter} 0 0 1 ${x2.toFixed(2)} ${y2.toFixed(2)} L ${x3.toFixed(2)} ${y3.toFixed(2)} A ${rInner} ${rInner} 0 0 0 ${x4.toFixed(2)} ${y4.toFixed(2)} Z`
    const tx = 160 + rText * Math.cos(midRad)
    const ty = 160 + rText * Math.sin(midRad)
    const fill = num === 0 ? '#1c6b4d' : RED_SET.has(num) ? '#a82d2a' : '#1b242c'
    return { num, d, tx, ty, rotate: idx * step, fill }
  })
})

const boardRows = [
  [3, 6, 9, 12, 15, 18, 21, 24, 27, 30, 33, 36],
  [2, 5, 8, 11, 14, 17, 20, 23, 26, 29, 32, 35],
  [1, 4, 7, 10, 13, 16, 19, 22, 25, 28, 31, 34]
]

const outsideBets = [
  { type: 'LOW', label: '小 1-18', mult: '2×' },
  { type: 'EVEN', label: '双', mult: '2×' },
  { type: 'RED', label: '红', mult: '2×', color: 'red' },
  { type: 'BLACK', label: '黑', mult: '2×', color: 'black' },
  { type: 'ODD', label: '单', mult: '2×' },
  { type: 'HIGH', label: '大 19-36', mult: '2×' }
]

const dozenBets = [
  { type: 'DOZEN_1', label: '第一打 1–12', mult: '3×' },
  { type: 'DOZEN_2', label: '第二打 13–24', mult: '3×' },
  { type: 'DOZEN_3', label: '第三打 25–36', mult: '3×' }
]

function numberColor(n: number | null): 'green' | 'red' | 'black' {
  if (n === null || n === 0) return 'green'
  return RED_SET.has(n) ? 'red' : 'black'
}

function isWinningKey(betKey: string): boolean {
  if (!round.value || round.value.status === 'BETTING' || round.value.winningNumber === null) {
    return false
  }
  const n = round.value.winningNumber
  if (betKey === `STRAIGHT:${n}`) return true
  if (n === 0) return false
  switch (betKey) {
    case 'RED': return RED_SET.has(n)
    case 'BLACK': return !RED_SET.has(n)
    case 'ODD': return n % 2 === 1
    case 'EVEN': return n % 2 === 0
    case 'LOW': return n >= 1 && n <= 18
    case 'HIGH': return n >= 19 && n <= 36
    case 'DOZEN_1': return n >= 1 && n <= 12
    case 'DOZEN_2': return n >= 13 && n <= 24
    case 'DOZEN_3': return n >= 25 && n <= 36
    default: return false
  }
}

function createReqId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `rl-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

function applyState(next: RouletteStateView) {
  const prevStatus = state.value?.round?.status
  const prevRoundNo = state.value?.round?.roundNo
  state.value = next
  clockOffsetMs.value = next.serverTimeMs - Date.now()
  nowMs.value = Date.now() + clockOffsetMs.value
  if (next.chipPresets?.length && !next.chipPresets.includes(selectedChip.value)) {
    selectedChip.value = next.chipPresets[0]
  }

  const r = next.round
  if (r && r.status === 'SPINNING' && r.winningNumber !== null && spinningRoundNo.value !== r.roundNo) {
    spinningRoundNo.value = r.roundNo
    spinWheelTo(r.winningNumber)
  } else if (r && r.status === 'SETTLED' && r.winningNumber !== null && spinningRoundNo.value !== r.roundNo) {
    spinningRoundNo.value = r.roundNo
    spinWheelTo(r.winningNumber)
  }

  if (r && r.status === 'SETTLED' && (prevStatus !== 'SETTLED' || prevRoundNo !== r.roundNo)) {
    refreshPersonalData()
  }
}

function spinWheelTo(winningNumber: number) {
  const nums = wheelNumbers.value
  const idx = nums.indexOf(winningNumber)
  if (idx < 0) return
  const step = 360 / nums.length
  const targetMod = (360 - ((idx * step) % 360)) % 360
  const baseTurns = Math.floor(wheelAngle.value / 360) * 360
  wheelAngle.value = baseTurns + 360 * 3 + targetMod
}

async function fetchState() {
  try {
    const data = await http<RouletteStateView>('/api/roulette/state')
    applyState(data)
  } catch (e) {
    if (!state.value) {
      error.value = e instanceof ApiError ? e.message : '轮盘数据加载失败'
    }
  }
}

async function refreshPersonalData() {
  if (!loggedIn.value) return
  try {
    const [me, bets] = await Promise.all([
      http<{ coin: number }>('/api/auth/me'),
      http<BetView[]>('/api/roulette/bets?limit=30')
    ])
    updateCoinBalance(me.coin)
    myBets.value = bets
  } catch {
    // ignore silent refresh failure
  }
}

async function betOn(betType: string, betNumber: number | null = null) {
  if (!loggedIn.value) {
    router.push({ path: '/login', query: { redirect: '/games/roulette' } })
    return
  }
  if (!canBet.value || busy.value) {
    return
  }
  error.value = ''
  notice.value = ''
  busy.value = true
  try {
    const res = await http<PlaceBetResult>('/api/roulette/bets', {
      body: {
        betType,
        betNumber,
        betAmount: selectedChip.value,
        clientReqId: createReqId()
      }
    })
    updateCoinBalance(res.balanceAfter)
    if (state.value) {
      state.value.areaTotals = res.areaTotals
    }
    myBets.value = [res.bet, ...myBets.value].slice(0, 30)
    notice.value = `已押 ${res.bet.label} ${res.bet.betAmount} 蛙币`
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '押注失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

async function rebetLastRound() {
  if (!loggedIn.value) {
    router.push({ path: '/login', query: { redirect: '/games/roulette' } })
    return
  }
  if (!lastRoundBets.value.length || !canBet.value || busy.value) {
    return
  }
  error.value = ''
  notice.value = ''
  busy.value = true
  try {
    const res = await http<BatchBetResult>('/api/roulette/bets/batch', {
      body: {
        items: lastRoundBets.value.map((b) => ({
          betType: b.betType,
          betNumber: b.betNumber,
          betAmount: b.betAmount,
          clientReqId: createReqId()
        }))
      }
    })
    updateCoinBalance(res.balanceAfter)
    if (state.value) {
      state.value.areaTotals = res.areaTotals
    }
    myBets.value = [...res.bets, ...myBets.value].slice(0, 30)
    notice.value = `已续押上局 ${res.bets.length} 笔押注`
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '续押失败，请稍后重试'
  } finally {
    busy.value = false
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
      client.subscribe('/topic/roulette/state', (frame) => {
        try {
          const payload = JSON.parse(frame.body) as RouletteStateView
          applyState(payload)
        } catch {
          // ignore malformed frame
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

async function verifySeed(item: RoundView) {
  if (!item.serverSeed) return
  if (!window.crypto?.subtle) {
    verifyStatus.value[item.roundId] = '当前浏览器上下文不支持 WebCrypto SHA-256（需 HTTPS 或 localhost）'
    return
  }
  try {
    const hex = item.serverSeed.trim()
    const bytes = new Uint8Array(hex.length / 2)
    for (let i = 0; i < bytes.length; i++) {
      bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16)
    }
    const digest = await window.crypto.subtle.digest('SHA-256', bytes)
    const computed = Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
    verifyStatus.value[item.roundId] =
      computed.toLowerCase() === item.seedCommit.toLowerCase()
        ? '✓ 哈希一致：落点数字由开盘前承诺种子派生'
        : '✗ 哈希不一致'
  } catch {
    verifyStatus.value[item.roundId] = '校验失败'
  }
}

onMounted(async () => {
  await fetchState()
  await refreshPersonalData()
  if (loggedIn.value) {
    connectWs()
  }
  tickTimer = window.setInterval(() => {
    nowMs.value = Date.now() + clockOffsetMs.value
  }, 500)
  pollTimer = window.setInterval(() => {
    if (!wsConnected.value) {
      fetchState()
    }
  }, 2000)
})

watch(loggedIn, (val) => {
  if (val && !stompClient) {
    connectWs()
    refreshPersonalData()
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
  <section class="roulette-page">
    <header class="page-head">
      <div>
        <p class="eyebrow">SHARED TABLE · EUROPEAN SINGLE ZERO</p>
        <h1>幸运轮盘</h1>
        <p class="lede">
          百人同屏欧式 37 格定时场，{{ state?.bettingSeconds ?? 45 }} 秒下注 + {{ state?.spinningSeconds ?? 8 }} 秒旋转开奖 + {{ state?.resultSeconds ?? 8 }} 秒结果展示。
        </p>
      </div>
      <div class="head-actions">
        <span class="ws-pill" :class="{ on: wsConnected }">
          <i></i>{{ wsConnected ? 'WS 实时同步' : '轮询同步中' }}
        </span>
        <router-link class="ghost-link" to="/history">查看战绩与流水</router-link>
        <router-link class="ghost-link" to="/">返回大厅</router-link>
      </div>
    </header>

    <section v-if="round" class="status-bar">
      <div class="status-left">
        <span class="round-tag">第 {{ round.roundNo }} 局</span>
        <strong v-if="round.status === 'BETTING'" class="phase betting">
          下注中 · 剩余 {{ betRemainSec }}s
        </strong>
        <strong v-else-if="round.status === 'SPINNING'" class="phase spinning">
          封盘旋转开奖中 · {{ settleRemainSec }}s
        </strong>
        <strong v-else class="phase settled">
          本局开奖：{{ round.winningNumber }}（{{ round.winningColor === 'RED' ? '红' : round.winningColor === 'BLACK' ? '黑' : '绿 0' }}）· 下一局 {{ nextRoundRemainSec }}s
        </strong>
        <span class="pool-meta">全桌 {{ round.betCount }} 笔 · 总注 {{ round.totalBet }} 蛙币</span>
      </div>
      <div class="status-right">
        <span>余额 <img :src="coinIcon" class="coin-icon" alt="" /><b>{{ loggedIn ? (authState.user?.coin ?? 0) : '未登录' }}</b></span>
        <span class="commit-tag" :title="round.seedCommit">Hash {{ round.seedCommit.slice(0, 14) }}…</span>
      </div>
    </section>

    <div v-if="state && !state.enabled" class="maintenance-banner" role="alert">
      幸运轮盘当前维护暂停中，请稍后再试或先体验其他玩法。
    </div>

    <div class="roulette-layout">
      <div class="wheel-card">
        <div class="wheel-wrap">
          <div class="pointer" aria-hidden="true">▼</div>
          <svg viewBox="0 0 320 320" class="wheel-svg" role="img" aria-label="欧式轮盘">
            <circle cx="160" cy="160" r="154" fill="#182329" stroke="#e8bd70" stroke-width="4" />
            <g
              :style="{
                transform: `rotate(${wheelAngle}deg)`,
                transformOrigin: '160px 160px',
                transition: 'transform 6.8s cubic-bezier(0.12, 0.82, 0.2, 1)'
              }"
            >
              <g v-for="s in wheelSectors" :key="s.num">
                <path :d="s.d" :fill="s.fill" stroke="rgba(242, 212, 154, 0.28)" stroke-width="0.9" />
                <text
                  :x="s.tx"
                  :y="s.ty"
                  fill="#f3f5f1"
                  font-size="9.2"
                  font-weight="700"
                  text-anchor="middle"
                  dominant-baseline="central"
                  :transform="`rotate(${s.rotate}, ${s.tx}, ${s.ty})`"
                >
                  {{ s.num }}
                </text>
              </g>
            </g>
            <circle cx="160" cy="160" r="56" fill="#0f181d" stroke="#e8bd70" stroke-width="2.5" />
          </svg>
          <div class="wheel-center">
            <template v-if="round?.status !== 'BETTING' && round?.winningNumber !== null && round?.winningNumber !== undefined">
              <span class="win-num" :class="numberColor(round.winningNumber)">{{ round.winningNumber }}</span>
              <small>{{ round.status === 'SPINNING' ? '开奖落点' : '已结算' }}</small>
            </template>
            <template v-else>
              <span class="idle-num">{{ betRemainSec }}s</span>
              <small>请押注</small>
            </template>
          </div>
        </div>

        <div class="road-panel">
          <div class="road-head">
            <span>最近 20 期路单</span>
            <small>红 {{ colorCounts.red }} · 黑 {{ colorCounts.black }} · 零 {{ colorCounts.green }}</small>
          </div>
          <div class="road-dots">
            <span
              v-for="item in recentHistory"
              :key="item.roundId"
              class="road-dot"
              :class="numberColor(item.winningNumber)"
              :title="`${item.roundNo} 期`"
            >
              {{ item.winningNumber }}
            </span>
            <span v-if="!recentHistory.length" class="empty">等待首局结算</span>
          </div>
        </div>
      </div>

      <div class="table-card">
        <div class="chip-bar">
          <span class="chip-title">选择筹码</span>
          <div class="chip-list">
            <button
              v-for="chip in state?.chipPresets ?? [10, 50, 100, 200, 500]"
              :key="chip"
              type="button"
              class="chip-btn"
              :class="{ active: selectedChip === chip }"
              @click="selectedChip = chip"
            >
              {{ chip }}
            </button>
          </div>
          <button
            type="button"
            class="rebet-btn"
            :disabled="!lastRoundBets.length || !canBet || busy"
            @click="rebetLastRound"
          >
            续押上局
          </button>
        </div>

        <div class="felt">
          <div class="number-board">
            <button
              type="button"
              class="cell zero"
              :class="{ hit: isWinningKey('STRAIGHT:0') }"
              :disabled="loggedIn ? !canBet || busy : false"
              @click="betOn('STRAIGHT', 0)"
            >
              <strong>0</strong>
              <span v-if="areaTotals['STRAIGHT:0']" class="pool-badge">桌 {{ areaTotals['STRAIGHT:0'] }}</span>
              <span v-if="myCurrentRoundBets['STRAIGHT:0']" class="mine-badge">我 {{ myCurrentRoundBets['STRAIGHT:0'] }}</span>
            </button>

            <div class="grid-3x12">
              <template v-for="(rowNums, rIdx) in boardRows" :key="rIdx">
                <button
                  v-for="num in rowNums"
                  :key="num"
                  type="button"
                  class="cell num"
                  :class="[numberColor(num), { hit: isWinningKey(`STRAIGHT:${num}`) }]"
                  :disabled="loggedIn ? !canBet || busy : false"
                  @click="betOn('STRAIGHT', num)"
                >
                  <strong>{{ num }}</strong>
                  <span v-if="areaTotals[`STRAIGHT:${num}`]" class="pool-badge">{{ areaTotals[`STRAIGHT:${num}`] }}</span>
                  <span v-if="myCurrentRoundBets[`STRAIGHT:${num}`]" class="mine-badge">{{ myCurrentRoundBets[`STRAIGHT:${num}`] }}</span>
                </button>
              </template>
            </div>
          </div>

          <div class="dozen-row">
            <button
              v-for="d in dozenBets"
              :key="d.type"
              type="button"
              class="outside-btn"
              :class="{ hit: isWinningKey(d.type) }"
              :disabled="loggedIn ? !canBet || busy : false"
              @click="betOn(d.type)"
            >
              <strong>{{ d.label }} <em>{{ d.mult }}</em></strong>
              <span class="sub-totals">
                <i v-if="areaTotals[d.type]">桌 {{ areaTotals[d.type] }}</i>
                <b v-if="myCurrentRoundBets[d.type]">我 {{ myCurrentRoundBets[d.type] }}</b>
              </span>
            </button>
          </div>

          <div class="outside-row">
            <button
              v-for="o in outsideBets"
              :key="o.type"
              type="button"
              class="outside-btn"
              :class="[o.color ?? '', { hit: isWinningKey(o.type) }]"
              :disabled="loggedIn ? !canBet || busy : false"
              @click="betOn(o.type)"
            >
              <strong>{{ o.label }} <em>{{ o.mult }}</em></strong>
              <span class="sub-totals">
                <i v-if="areaTotals[o.type]">桌 {{ areaTotals[o.type] }}</i>
                <b v-if="myCurrentRoundBets[o.type]">我 {{ myCurrentRoundBets[o.type] }}</b>
              </span>
            </button>
          </div>
        </div>

        <p v-if="notice" class="notice-ok">{{ notice }}</p>
        <p v-if="error" class="error-box" role="alert">
          {{ error }}
          <router-link v-if="error.includes('不足')" to="/recharge" class="inline-link">去充值 ↗</router-link>
        </p>

        <div class="bottom-grid">
          <section v-if="loggedIn" class="sub-card">
            <header class="sub-head">
              <h3>我的近期押注</h3>
              <span>单局上限 {{ state?.maxBet ?? 1000 }} 币</span>
            </header>
            <p v-if="!myBets.length" class="empty">点击上方盘面任意格子或红黑区即可押注。</p>
            <ul v-else class="bet-list">
              <li v-for="b in myBets.slice(0, 8)" :key="b.betId">
                <span class="b-round">{{ b.roundNo.slice(-4) }}</span>
                <span class="b-label">{{ b.label }}</span>
                <span class="b-amt">押 {{ b.betAmount }}</span>
                <span
                  class="b-status"
                  :class="{ won: b.status === 'WON', lost: b.status === 'LOST', pending: b.status === 'PENDING' }"
                >
                  {{ b.status === 'PENDING' ? '待开' : b.status === 'WON' ? `+${b.payoutAmount}` : '未中' }}
                </span>
              </li>
            </ul>
          </section>

          <section class="sub-card">
            <header class="sub-head">
              <h3>已结算局次与公平验证</h3>
              <span>最近 {{ Math.min(recentHistory.length, 6) }} 局</span>
            </header>
            <p v-if="!recentHistory.length" class="empty">暂无已结算记录。</p>
            <ul v-else class="bet-list">
              <li v-for="item in recentHistory.slice(0, 6)" :key="item.roundId" class="verify-item">
                <div class="v-row">
                  <span class="b-round">{{ item.roundNo.slice(-4) }}</span>
                  <span class="road-dot sm" :class="numberColor(item.winningNumber)">{{ item.winningNumber }}</span>
                  <span class="b-amt">总押 {{ item.totalBet }} · 派 {{ item.totalPayout }}</span>
                  <button
                    type="button"
                    class="verify-toggle"
                    @click="verifyOpenId = verifyOpenId === item.roundId ? null : item.roundId"
                  >
                    {{ verifyOpenId === item.roundId ? '收起' : '验证' }}
                  </button>
                </div>
                <div v-if="verifyOpenId === item.roundId" class="verify-drawer">
                  <p><strong>Commit：</strong><code>{{ item.seedCommit }}</code></p>
                  <p><strong>Seed：</strong><code>{{ item.serverSeed }}</code></p>
                  <div class="verify-actions">
                    <button type="button" class="mini-verify" @click="verifySeed(item)">核验 SHA-256</button>
                    <span v-if="verifyStatus[item.roundId]" class="verify-msg">{{ verifyStatus[item.roundId] }}</span>
                  </div>
                </div>
              </li>
            </ul>
          </section>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.roulette-page { padding: 36px 0 36px; }
.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 18px; margin-bottom: 20px; flex-wrap: wrap; }
.eyebrow { margin: 0 0 8px; color: var(--gold); font-size: 10px; letter-spacing: 0.2em; }
h1 { margin: 0; font-size: clamp(30px, 4.2vw, 42px); letter-spacing: -0.04em; }
.lede { margin: 8px 0 0; color: var(--muted); font-size: 12.5px; }
.head-actions { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.ws-pill {
  display: inline-flex; align-items: center; gap: 6px; padding: 6px 11px;
  border: 1px solid var(--line); border-radius: 999px; font-size: 11px; color: var(--muted);
}
.ws-pill i { width: 7px; height: 7px; border-radius: 50%; background: #d89b6c; }
.ws-pill.on { border-color: rgba(130, 213, 170, 0.35); color: var(--mint); }
.ws-pill.on i { background: var(--mint); }
.ghost-link {
  padding: 8px 14px; border: 1px solid var(--line-strong); border-radius: 8px;
  color: #d2ddd7; font-size: 12px; text-decoration: none;
}
.ghost-link:hover { border-color: var(--gold); color: var(--gold-hi); }

.status-bar {
  display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px;
  margin-bottom: 20px; padding: 14px 18px; border: 1px solid rgba(232, 189, 112, 0.28);
  border-radius: 14px; background: linear-gradient(125deg, rgba(23, 34, 41, 0.96), rgba(18, 42, 33, 0.9));
}
.status-left { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; }
.round-tag {
  padding: 4px 10px; border: 1px solid rgba(232, 189, 112, 0.45); border-radius: 999px;
  background: rgba(232, 189, 112, 0.12); color: var(--gold-hi); font-size: 12px; font-weight: 700;
}
.phase { font-size: 14.5px; font-variant-numeric: tabular-nums; }
.phase.betting { color: var(--mint); }
.phase.spinning { color: var(--gold-hi); }
.phase.settled { color: #a8d7ff; }
.pool-meta { color: var(--muted); font-size: 12px; }
.status-right { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; font-size: 12px; color: var(--muted); }
.status-right b { color: var(--gold-hi); font-variant-numeric: tabular-nums; }
.coin-icon { width: 14px; height: 14px; margin: 0 3px; vertical-align: -2px; }
.commit-tag { font-family: ui-monospace, monospace; font-size: 11px; color: var(--faint); }

.maintenance-banner {
  margin-bottom: 18px; padding: 12px 15px; border: 1px solid rgba(240, 133, 124, 0.4);
  border-radius: 10px; background: rgba(180, 35, 24, 0.14); color: #f4a49d; font-size: 12.5px;
}

.roulette-layout { display: grid; grid-template-columns: 340px minmax(0, 1fr); gap: 20px; align-items: start; }
.wheel-card {
  padding: 20px; border: 1px solid var(--line-strong); border-radius: 16px;
  background: linear-gradient(160deg, #121d24, #0b1318);
}
.wheel-wrap { position: relative; width: 290px; height: 290px; margin: 0 auto; }
.pointer {
  position: absolute; top: -6px; left: 50%; transform: translateX(-50%); z-index: 3;
  color: var(--gold-hi); font-size: 20px; text-shadow: 0 2px 6px rgba(0, 0, 0, 0.7);
}
.wheel-svg { width: 100%; height: 100%; display: block; }
.wheel-center {
  position: absolute; inset: 0; display: flex; flex-direction: column;
  align-items: center; justify-content: center; pointer-events: none;
}
.win-num {
  font-size: 28px; font-weight: 800; line-height: 1; font-variant-numeric: tabular-nums;
}
.win-num.red { color: #ff8e88; }
.win-num.black { color: #e2ebe6; }
.win-num.green { color: var(--mint); }
.idle-num { font-size: 22px; font-weight: 700; color: var(--gold-hi); font-variant-numeric: tabular-nums; }
.wheel-center small { margin-top: 4px; color: var(--muted); font-size: 11px; }

.road-panel { margin-top: 18px; padding-top: 14px; border-top: 1px solid var(--line); }
.road-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; font-size: 12px; }
.road-head small { color: var(--faint); font-size: 11px; }
.road-dots { display: flex; flex-wrap: wrap; gap: 6px; }
.road-dot {
  width: 26px; height: 26px; display: grid; place-items: center; border-radius: 50%;
  font-size: 11px; font-weight: 700; font-variant-numeric: tabular-nums; color: #fff;
}
.road-dot.sm { width: 22px; height: 22px; font-size: 10px; }
.road-dot.red { background: #a82d2a; border: 1px solid #e06a64; }
.road-dot.black { background: #1d2730; border: 1px solid #4c5d6a; }
.road-dot.green { background: #1c6b4d; border: 1px solid #59c496; }

.table-card {
  padding: 20px; border: 1px solid var(--line-strong); border-radius: 16px;
  background: linear-gradient(160deg, #121d24, #0d161b);
}
.chip-bar { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; margin-bottom: 16px; }
.chip-title { color: var(--muted); font-size: 12px; }
.chip-list { display: flex; flex-wrap: wrap; gap: 7px; }
.chip-btn {
  min-width: 46px; height: 36px; padding: 0 10px; border: 2px dashed rgba(232, 189, 112, 0.45);
  border-radius: 999px; background: rgba(232, 189, 112, 0.08); color: var(--gold-hi);
  font-size: 12px; font-weight: 700; font-variant-numeric: tabular-nums; cursor: pointer;
}
.chip-btn.active { border-style: solid; border-color: var(--gold-hi); background: var(--gold-hi); color: var(--ink); }
.rebet-btn {
  margin-left: auto; padding: 8px 14px; border: 1px solid rgba(130, 213, 170, 0.4);
  border-radius: 8px; background: rgba(130, 213, 170, 0.1); color: var(--mint);
  font-size: 12px; font-weight: 600; cursor: pointer;
}
.rebet-btn:disabled { opacity: 0.45; cursor: not-allowed; }

.felt {
  padding: 14px; border: 1px solid rgba(130, 213, 170, 0.2); border-radius: 12px;
  background: linear-gradient(145deg, #113428, #0e2920);
}
.number-board { display: grid; grid-template-columns: 52px minmax(0, 1fr); gap: 6px; }
.grid-3x12 { display: grid; grid-template-columns: repeat(12, minmax(0, 1fr)); gap: 5px; }
.cell {
  position: relative; display: flex; flex-direction: column; align-items: center; justify-content: center;
  min-height: 46px; padding: 4px 2px; border: 1px solid rgba(255, 255, 255, 0.16);
  border-radius: 7px; color: #f4f6f2; font-size: 13px; cursor: pointer;
  transition: transform 120ms ease, border-color 120ms ease;
}
.cell:hover:not(:disabled) { transform: translateY(-1px); border-color: var(--gold-hi); }
.cell:disabled { opacity: 0.72; cursor: not-allowed; }
.cell.zero { background: #1a6648; }
.cell.num.red { background: #9b2a27; }
.cell.num.black { background: #1a232b; }
.cell.hit { border: 2px solid var(--gold-hi); box-shadow: 0 0 14px rgba(242, 212, 154, 0.55); }
.pool-badge, .mine-badge {
  font-size: 9px; line-height: 1.1; padding: 1px 4px; border-radius: 4px; font-variant-numeric: tabular-nums;
}
.pool-badge { background: rgba(0, 0, 0, 0.45); color: #dce6e0; margin-top: 2px; }
.mine-badge { background: var(--gold-hi); color: var(--ink); font-weight: 700; margin-top: 1px; }

.dozen-row { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 6px; margin-top: 8px; }
.outside-row { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 6px; margin-top: 6px; }
.outside-btn {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 3px;
  min-height: 44px; padding: 6px; border: 1px solid rgba(255, 255, 255, 0.18);
  border-radius: 7px; background: rgba(11, 23, 19, 0.55); color: #eef3ef; font-size: 12px; cursor: pointer;
}
.outside-btn.red { background: rgba(155, 42, 39, 0.85); }
.outside-btn.black { background: rgba(24, 33, 41, 0.9); }
.outside-btn em { font-style: normal; color: var(--gold-hi); font-size: 11px; margin-left: 3px; }
.outside-btn.hit { border: 2px solid var(--gold-hi); box-shadow: 0 0 12px rgba(242, 212, 154, 0.45); }
.outside-btn:disabled { opacity: 0.72; cursor: not-allowed; }
.sub-totals { display: flex; gap: 6px; font-size: 10px; }
.sub-totals i { font-style: normal; color: #c7d6ce; }
.sub-totals b { color: var(--gold-hi); }

.notice-ok {
  margin: 12px 0 0; padding: 9px 12px; border: 1px solid rgba(130, 213, 170, 0.35);
  border-radius: 8px; background: rgba(130, 213, 170, 0.1); color: var(--mint); font-size: 12px;
}
.error-box {
  margin: 12px 0 0; padding: 9px 12px; border: 1px solid rgba(240, 133, 124, 0.35);
  border-radius: 8px; background: rgba(180, 35, 24, 0.12); color: #f0857c; font-size: 12px;
}
.inline-link { margin-left: 10px; color: var(--gold-hi); text-decoration: underline; }

.bottom-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 14px; margin-top: 18px; }
.sub-card { padding: 14px; border: 1px solid var(--line); border-radius: 11px; background: rgba(255, 255, 255, 0.02); }
.sub-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.sub-head h3 { margin: 0; font-size: 13px; }
.sub-head span { color: var(--faint); font-size: 11px; }
.empty { color: var(--faint); font-size: 11.5px; margin: 4px 0; }
.bet-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.bet-list li { display: flex; align-items: center; gap: 8px; font-size: 12px; padding: 6px 8px; border-radius: 7px; background: rgba(255, 255, 255, 0.025); }
.bet-list li.verify-item { flex-direction: column; align-items: stretch; }
.v-row { display: flex; align-items: center; gap: 8px; }
.b-round { color: var(--faint); font-family: ui-monospace, monospace; font-size: 11px; }
.b-label { color: var(--text); }
.b-amt { margin-left: auto; color: var(--muted); font-size: 11px; font-variant-numeric: tabular-nums; }
.b-status { font-weight: 700; font-size: 11.5px; }
.b-status.won { color: var(--mint); }
.b-status.lost { color: var(--faint); }
.b-status.pending { color: var(--gold); }
.verify-toggle {
  padding: 2px 7px; border: 1px solid var(--line-strong); border-radius: 5px;
  background: transparent; color: var(--muted); font-size: 10.5px; cursor: pointer;
}
.verify-drawer { margin-top: 6px; padding-top: 6px; border-top: 1px dashed var(--line); font-size: 11px; color: var(--muted); }
.verify-drawer p { margin: 3px 0; word-break: break-all; }
.verify-drawer code { color: #d5e2dc; }
.verify-actions { display: flex; align-items: center; gap: 8px; margin-top: 5px; flex-wrap: wrap; }
.mini-verify {
  padding: 3px 8px; border: 1px solid rgba(232, 189, 112, 0.45); border-radius: 5px;
  background: rgba(232, 189, 112, 0.1); color: var(--gold-hi); font-size: 10.5px; cursor: pointer;
}
.verify-msg { color: var(--mint); }

@media (max-width: 1020px) {
  .roulette-layout { grid-template-columns: 1fr; }
  .number-board { grid-template-columns: 1fr; }
  .grid-3x12 { grid-template-columns: repeat(6, minmax(0, 1fr)); }
  .outside-row { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
</style>
