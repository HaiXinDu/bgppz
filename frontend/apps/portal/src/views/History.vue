<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ApiError, http } from '../lib/http'

interface HandHistory {
  handId: number
  tableId: number
  baseScore: number
  multiplier: number
  landlordSeat: number
  seat: number
  won: boolean
  finalScore: number | null
  role: 'LANDLORD' | 'FARMER'
  startedAt: string | null
  endedAt: string | null
}

interface SlotHistoryItem {
  spinId: string
  betAmount: number
  payoutAmount: number
  netAmount: number
  multiplier: number
  grid: string[][]
  createdAt: string | null
}

interface LotteryTicketItem {
  ticketId: string
  issueNo: string
  redBalls: number[]
  blueBall: number
  multiple: number
  betAmount: number
  status: string
  prizeName: string
  redHits: number
  blueHit: boolean
  payoutAmount: number
  createdAt: string | null
}

interface RouletteBetItem {
  betId: string
  roundNo: string
  label: string
  betAmount: number
  multiplier: number
  status: string
  payoutAmount: number
  createdAt: string | null
}

interface MahjongHistoryItem {
  id: number
  roomCode: string
  practice: boolean
  baseScore: number
  winType: string
  fanSummary: string | null
  won: boolean
  delta: number
  createdAt: string | null
}

interface BlackjackHistoryItem {
  handId: string
  status: string
  betAmount: number
  doubled: boolean
  playerTotal: number
  dealerTotal: number
  outcome: string | null
  payoutAmount: number
  netAmount: number
  createdAt: string | null
}

interface BaccaratHistoryItem {
  roundId: string
  totalBet: number
  totalPayout: number
  netAmount: number
  playerPoints: number
  bankerPoints: number
  winner: 'PLAYER' | 'BANKER' | 'TIE'
  playerPair: boolean
  bankerPair: boolean
  bankerSix: boolean
  createdAt: string | null
}

interface HoldemHistoryItem {
  handId: string
  status: string
  street: string
  outcome: string | null
  anteAmount: number
  playerInvested: number
  potAmount: number
  playerHandLabel: string | null
  dealerHandLabel: string | null
  netAmount: number
  createdAt: string | null
}

interface LedgerEntry {
  id: string
  delta: number
  balanceAfter: number
  source: string
  gameCode: string | null
  remark: string | null
  createdAt: string | null
}

type Mode = 'ddzz' | 'slot' | 'lottery' | 'roulette' | 'mahjong' | 'blackjack' | 'baccarat' | 'holdem' | 'ledger'
type Filter = 'ALL' | 'LANDLORD' | 'FARMER'
type LedgerFilter = 'ALL' | 'ddzz' | 'slot' | 'lottery' | 'roulette' | 'mahjong' | 'blackjack' | 'baccarat' | 'holdem' | 'platform'

const mode = ref<Mode>('ddzz')
const rows = ref<HandHistory[]>([])
const slotRows = ref<SlotHistoryItem[]>([])
const lotteryRows = ref<LotteryTicketItem[]>([])
const rouletteRows = ref<RouletteBetItem[]>([])
const mahjongRows = ref<MahjongHistoryItem[]>([])
const blackjackRows = ref<BlackjackHistoryItem[]>([])
const baccaratRows = ref<BaccaratHistoryItem[]>([])
const holdemRows = ref<HoldemHistoryItem[]>([])
const ledgerRows = ref<LedgerEntry[]>([])
const walletBalance = ref<number | null>(null)
const loading = ref(true)
const error = ref('')
const filter = ref<Filter>('ALL')
const ledgerFilter = ref<LedgerFilter>('ALL')

const filtered = computed(() => {
  if (filter.value === 'ALL') return rows.value
  return rows.value.filter((row) => row.role === filter.value)
})

const filteredLedger = computed(() => {
  if (ledgerFilter.value === 'ALL') return ledgerRows.value
  return ledgerRows.value.filter((row) => (row.gameCode ?? 'platform') === ledgerFilter.value)
})

const total = computed(() => rows.value.length)
const wins = computed(() => rows.value.filter((row) => row.won).length)
const winRate = computed(() => (total.value ? Math.round((wins.value / total.value) * 100) : 0))
const bestMultiplier = computed(() => rows.value.reduce((best, row) => Math.max(best, row.multiplier), 1))
const netScore = computed(() => rows.value.reduce((sum, row) => sum + (row.finalScore ?? 0), 0))

const slotTotal = computed(() => slotRows.value.length)
const slotWins = computed(() => slotRows.value.filter((s) => s.payoutAmount > 0).length)
const slotTotalBet = computed(() => slotRows.value.reduce((sum, s) => sum + s.betAmount, 0))
const slotNet = computed(() => slotRows.value.reduce((sum, s) => sum + s.netAmount, 0))

const lotteryTotal = computed(() => lotteryRows.value.length)
const lotteryWins = computed(() => lotteryRows.value.filter((t) => t.status === 'WON').length)
const lotteryTotalBet = computed(() => lotteryRows.value.reduce((sum, t) => sum + t.betAmount, 0))
const lotteryNet = computed(() => lotteryRows.value.reduce((sum, t) => sum + (t.payoutAmount - t.betAmount), 0))

const rouletteTotal = computed(() => rouletteRows.value.length)
const rouletteWins = computed(() => rouletteRows.value.filter((b) => b.status === 'WON').length)
const rouletteTotalBet = computed(() => rouletteRows.value.reduce((sum, b) => sum + b.betAmount, 0))
const rouletteNet = computed(() => rouletteRows.value.reduce((sum, b) => sum + (b.payoutAmount - b.betAmount), 0))

const mjTotal = computed(() => mahjongRows.value.length)
const mjWins = computed(() => mahjongRows.value.filter((m) => m.won).length)
const mjNet = computed(() => mahjongRows.value.filter((m) => !m.practice).reduce((sum, m) => sum + m.delta, 0))

const bjTotal = computed(() => blackjackRows.value.length)
const bjWins = computed(() => blackjackRows.value.filter((b) => b.outcome === 'BLACKJACK' || b.outcome === 'WIN').length)
const bjNet = computed(() => blackjackRows.value.reduce((sum, b) => sum + b.netAmount, 0))

const baccTotal = computed(() => baccaratRows.value.length)
const baccProfitRounds = computed(() => baccaratRows.value.filter((b) => b.netAmount > 0).length)
const baccNet = computed(() => baccaratRows.value.reduce((sum, b) => sum + b.netAmount, 0))

const holdemTotal = computed(() => holdemRows.value.length)
const holdemWins = computed(() => holdemRows.value.filter((h) => h.outcome === 'WIN' || h.outcome === 'DEALER_FOLD').length)
const holdemNet = computed(() => holdemRows.value.reduce((sum, h) => sum + h.netAmount, 0))

const filters: { key: Filter; label: string }[] = [
  { key: 'ALL', label: '全部' },
  { key: 'LANDLORD', label: '地主' },
  { key: 'FARMER', label: '农民' }
]

const ledgerFilters: { key: LedgerFilter; label: string }[] = [
  { key: 'ALL', label: '全部流水' },
  { key: 'ddzz', label: '斗地主' },
  { key: 'slot', label: '老虎机' },
  { key: 'lottery', label: '双色球' },
  { key: 'roulette', label: '轮盘' },
  { key: 'mahjong', label: '麻将' },
  { key: 'blackjack', label: '21点' },
  { key: 'baccarat', label: '百家乐' },
  { key: 'holdem', label: '德州扑克' },
  { key: 'platform', label: '充值/系统' }
]

const ICON_MAP: Record<string, string> = {
  CHERRY: '🍒',
  LEMON: '🍋',
  BELL: '🔔',
  CLOVER: '🍀',
  DIAMOND: '💎',
  SEVEN: '7️⃣',
  WILD: '👑'
}

function gameLabel(code: string | null): string {
  switch (code) {
    case 'ddzz': return '斗地主'
    case 'slot': return '老虎机'
    case 'lottery': return '双色球'
    case 'roulette': return '轮盘'
    case 'mahjong': return '麻将'
    case 'blackjack': return '21点'
    case 'baccarat': return '百家乐'
    case 'holdem': return '德州扑克'
    default: return '平台'
  }
}

function sourceLabel(source: string): string {
  switch (source) {
    case 'ENTRY': return '牌桌底注'
    case 'SETTLE': return '对局结算'
    case 'REFUND': return '底注退回'
    case 'GAME_BET': return '游戏下注'
    case 'GAME_WIN': return '游戏派奖'
    case 'BLACKJACK_BET': return '21点下注'
    case 'BLACKJACK_DOUBLE': return '21点双倍'
    case 'BLACKJACK_WIN': return '21点派奖'
    case 'HOLDEM_ANTE': return '德州盲注'
    case 'HOLDEM_BET': return '德州加注'
    case 'HOLDEM_WIN': return '德州派奖'
    case 'RECHARGE': return '充值到账'
    case 'REGISTER_BONUS': return '注册赠送'
    case 'ADMIN_ADJUST': return '后台调整'
    default: return source
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [handData, slotData, lotteryData, rouletteData, mjData, bjData, baccData, holdemData, walletData] = await Promise.all([
      http<HandHistory[]>('/api/hands/recent?limit=40'),
      http<SlotHistoryItem[]>('/api/slot/history?limit=40').catch(() => []),
      http<LotteryTicketItem[]>('/api/lottery/tickets?limit=40').catch(() => []),
      http<RouletteBetItem[]>('/api/roulette/bets?limit=40').catch(() => []),
      http<MahjongHistoryItem[]>('/api/mahjong/history?limit=40').catch(() => []),
      http<BlackjackHistoryItem[]>('/api/blackjack/history?limit=40').catch(() => []),
      http<BaccaratHistoryItem[]>('/api/baccarat/history?limit=40').catch(() => []),
      http<HoldemHistoryItem[]>('/api/holdem/history?limit=40').catch(() => []),
      http<{ balance: number; items: LedgerEntry[] }>('/api/wallet/ledger?limit=60').catch(() => ({ balance: 0, items: [] }))
    ])
    rows.value = handData
    slotRows.value = slotData
    lotteryRows.value = lotteryData
    rouletteRows.value = rouletteData
    mahjongRows.value = mjData
    blackjackRows.value = bjData
    baccaratRows.value = baccData
    holdemRows.value = holdemData
    ledgerRows.value = walletData.items
    walletBalance.value = walletData.balance
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '战绩加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function roleLabel(row: HandHistory) {
  return row.role === 'LANDLORD' ? '地主' : '农民'
}

function formatDate(value: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value.replace('T', ' ').slice(5, 16)
  }
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

onMounted(load)
</script>

<template>
  <section class="history">
    <header class="head">
      <div>
        <p class="eyebrow">UNIFIED RECORDS & LEDGER</p>
        <h1>我的战绩与流水</h1>
        <p class="lede">统一查看斗地主牌局、老虎机旋转与全部蛙币收支明细。</p>
      </div>
      <router-link class="back" to="/">返回大厅</router-link>
    </header>

    <div class="mode-switch" role="tablist" aria-label="记录分类">
      <button type="button" :class="{ active: mode === 'ddzz' }" @click="mode = 'ddzz'">斗地主战绩</button>
      <button type="button" :class="{ active: mode === 'slot' }" @click="mode = 'slot'">老虎机记录</button>
      <button type="button" :class="{ active: mode === 'lottery' }" @click="mode = 'lottery'">双色球记录</button>
      <button type="button" :class="{ active: mode === 'roulette' }" @click="mode = 'roulette'">轮盘记录</button>
      <button type="button" :class="{ active: mode === 'mahjong' }" @click="mode = 'mahjong'">麻将记录</button>
      <button type="button" :class="{ active: mode === 'blackjack' }" @click="mode = 'blackjack'">21点记录</button>
      <button type="button" :class="{ active: mode === 'baccarat' }" @click="mode = 'baccarat'">百家乐记录</button>
      <button type="button" :class="{ active: mode === 'holdem' }" @click="mode = 'holdem'">德州扑克</button>
      <button type="button" :class="{ active: mode === 'ledger' }" @click="mode = 'ledger'">蛙币流水</button>
    </div>

    <template v-if="mode === 'ddzz'">
      <div class="stats">
        <article>
          <span>总局数</span>
          <b>{{ total }}</b>
        </article>
        <article>
          <span>胜率</span>
          <b>{{ winRate }}%</b>
          <small>{{ wins }} 胜</small>
        </article>
        <article>
          <span>最高倍数</span>
          <b>×{{ bestMultiplier }}</b>
        </article>
        <article>
          <span>累计增减</span>
          <b :class="{ minus: netScore < 0 }">{{ netScore > 0 ? '+' : '' }}{{ netScore }}</b>
        </article>
      </div>

      <div class="toolbar">
        <div class="tabs" role="tablist" aria-label="战绩筛选">
          <button
            v-for="item in filters"
            :key="item.key"
            type="button"
            role="tab"
            :aria-selected="filter === item.key"
            :class="{ active: filter === item.key }"
            @click="filter = item.key"
          >
            {{ item.label }}
          </button>
        </div>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取战绩…</p>
      <p v-else-if="error" class="state error">{{ error }}</p>
      <p v-else-if="!filtered.length" class="state">
        {{ rows.length ? '这个筛选下还没有记录。' : '还没有已结算的牌局，先回大厅打一局。' }}
      </p>
      <ul v-else class="list">
        <li v-for="row in filtered" :key="row.handId">
          <span class="date">{{ formatDate(row.endedAt ?? row.startedAt) }}</span>
          <span class="role-tag" :class="{ landlord: row.role === 'LANDLORD' }">{{ roleLabel(row) }}</span>
          <span class="result" :class="{ win: row.won }">{{ row.won ? '胜' : '负' }}</span>
          <span class="meta">底分 {{ row.baseScore }} · 倍数 ×{{ row.multiplier }}</span>
          <span class="delta" :class="{ minus: (row.finalScore ?? 0) < 0 }">
            {{ (row.finalScore ?? 0) > 0 ? '+' : '' }}{{ row.finalScore ?? 0 }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'slot'">
      <div class="stats">
        <article>
          <span>旋转次数</span>
          <b>{{ slotTotal }}</b>
        </article>
        <article>
          <span>中奖次数</span>
          <b>{{ slotWins }}</b>
          <small>{{ slotTotal ? Math.round((slotWins / slotTotal) * 100) : 0 }}%</small>
        </article>
        <article>
          <span>累计下注</span>
          <b>{{ slotTotalBet }}</b>
        </article>
        <article>
          <span>净盈亏</span>
          <b :class="{ minus: slotNet < 0 }">{{ slotNet > 0 ? '+' : '' }}{{ slotNet }}</b>
        </article>
      </div>

      <div class="toolbar">
        <span>最近 {{ slotRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <p v-else-if="!slotRows.length" class="state">还没有老虎机记录，去体验一下吧。</p>
      <ul v-else class="list">
        <li v-for="item in slotRows" :key="item.spinId" class="slot-row">
          <span class="date">{{ formatDate(item.createdAt) }}</span>
          <span class="role-tag">×{{ item.multiplier }}</span>
          <span class="result" :class="{ win: item.payoutAmount > 0 }">{{ item.payoutAmount > 0 ? '中奖' : '未中' }}</span>
          <span class="meta">
            {{ item.grid.map((r) => r.map((c) => ICON_MAP[c] ?? c).join('')).join(' / ') }} · 押 {{ item.betAmount }}
          </span>
          <span class="delta" :class="{ minus: item.netAmount < 0 }">
            {{ item.netAmount > 0 ? '+' : '' }}{{ item.netAmount }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'lottery'">
      <div class="stats">
        <article>
          <span>投注注数</span>
          <b>{{ lotteryTotal }}</b>
        </article>
        <article>
          <span>中奖注数</span>
          <b>{{ lotteryWins }}</b>
          <small>{{ lotteryTotal ? Math.round((lotteryWins / lotteryTotal) * 100) : 0 }}%</small>
        </article>
        <article>
          <span>累计投注</span>
          <b>{{ lotteryTotalBet }}</b>
        </article>
        <article>
          <span>已结算净盈亏</span>
          <b :class="{ minus: lotteryNet < 0 }">{{ lotteryNet > 0 ? '+' : '' }}{{ lotteryNet }}</b>
        </article>
      </div>

      <div class="toolbar">
        <span>最近 {{ lotteryRows.length }} 笔投注</span>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <p v-else-if="!lotteryRows.length" class="state">还没有双色球投注记录。</p>
      <ul v-else class="list">
        <li v-for="t in lotteryRows" :key="t.ticketId">
          <span class="date">{{ formatDate(t.createdAt) }}</span>
          <span class="role-tag">{{ t.issueNo }}</span>
          <span class="result" :class="{ win: t.status === 'WON' }">
            {{ t.status === 'PENDING' ? '待开奖' : t.status === 'WON' ? '中奖' : '未中' }}
          </span>
          <span class="meta">
            红 {{ t.redBalls.map((n) => String(n).padStart(2, '0')).join(' ') }} · 蓝 {{ String(t.blueBall).padStart(2, '0') }} · {{ t.multiple }}倍
          </span>
          <span class="delta" :class="{ minus: t.status !== 'WON' && t.status !== 'PENDING' }">
            {{ t.status === 'PENDING' ? `-${t.betAmount}` : t.payoutAmount > 0 ? `+${t.payoutAmount - t.betAmount}` : `-${t.betAmount}` }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'roulette'">
      <div class="stats">
        <article>
          <span>押注笔数</span>
          <b>{{ rouletteTotal }}</b>
        </article>
        <article>
          <span>命中笔数</span>
          <b>{{ rouletteWins }}</b>
          <small>{{ rouletteTotal ? Math.round((rouletteWins / rouletteTotal) * 100) : 0 }}%</small>
        </article>
        <article>
          <span>累计押注</span>
          <b>{{ rouletteTotalBet }}</b>
        </article>
        <article>
          <span>净盈亏</span>
          <b :class="{ minus: rouletteNet < 0 }">{{ rouletteNet > 0 ? '+' : '' }}{{ rouletteNet }}</b>
        </article>
      </div>

      <div class="toolbar">
        <span>最近 {{ rouletteRows.length }} 笔押注</span>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <p v-else-if="!rouletteRows.length" class="state">还没有轮盘押注记录。</p>
      <ul v-else class="list">
        <li v-for="b in rouletteRows" :key="b.betId">
          <span class="date">{{ formatDate(b.createdAt) }}</span>
          <span class="role-tag">{{ b.roundNo.slice(-4) }}</span>
          <span class="result" :class="{ win: b.status === 'WON' }">
            {{ b.status === 'PENDING' ? '待开' : b.status === 'WON' ? '命中' : '未中' }}
          </span>
          <span class="meta">{{ b.label }} · 赔率 ×{{ b.multiplier }} · 押 {{ b.betAmount }}</span>
          <span class="delta" :class="{ minus: b.status !== 'WON' && b.status !== 'PENDING' }">
            {{ b.status === 'PENDING' ? `-${b.betAmount}` : b.payoutAmount > 0 ? `+${b.payoutAmount - b.betAmount}` : `-${b.betAmount}` }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'mahjong'">
      <div class="stats">
        <article>
          <span>对局数</span>
          <b>{{ mjTotal }}</b>
        </article>
        <article>
          <span>胡牌胜率</span>
          <b>{{ mjTotal ? Math.round((mjWins / mjTotal) * 100) : 0 }}%</b>
          <small>{{ mjWins }} 胜</small>
        </article>
        <article>
          <span>真人场净盈亏</span>
          <b :class="{ minus: mjNet < 0 }">{{ mjNet > 0 ? '+' : '' }}{{ mjNet }}</b>
        </article>
        <article>
          <span>练习场次数</span>
          <b>{{ mahjongRows.filter((m) => m.practice).length }}</b>
        </article>
      </div>

      <div class="toolbar">
        <span>最近 {{ mahjongRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <p v-else-if="!mahjongRows.length" class="state">还没有麻将对局记录。</p>
      <ul v-else class="list">
        <li v-for="m in mahjongRows" :key="m.id">
          <span class="date">{{ formatDate(m.createdAt) }}</span>
          <span class="role-tag">{{ m.practice ? '练习' : m.roomCode }}</span>
          <span class="result" :class="{ win: m.won }">
            {{ m.winType === 'DRAW' ? '流局' : m.won ? '胡' : '负' }}
          </span>
          <span class="meta">底分 {{ m.baseScore }} · {{ m.fanSummary || '平胡' }}</span>
          <span class="delta" :class="{ minus: m.delta < 0 }">
            {{ m.delta > 0 ? '+' : '' }}{{ m.delta }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'blackjack'">
      <div class="stats">
        <article>
          <span>总手数</span>
          <b>{{ bjTotal }}</b>
        </article>
        <article>
          <span>胜场</span>
          <b>{{ bjWins }}</b>
        </article>
        <article>
          <span>净盈亏</span>
          <b :class="{ minus: bjNet < 0 }">{{ bjNet > 0 ? '+' : '' }}{{ bjNet }}</b>
        </article>
        <article>
          <span>胜率</span>
          <b>{{ bjTotal ? Math.round((bjWins / bjTotal) * 100) : 0 }}%</b>
        </article>
      </div>

      <div class="toolbar">
        <span>最近 {{ blackjackRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <p v-else-if="!blackjackRows.length" class="state">还没有 21 点对局记录。</p>
      <ul v-else class="list">
        <li v-for="b in blackjackRows" :key="b.handId">
          <span class="date">{{ formatDate(b.createdAt) }}</span>
          <span class="role-tag">{{ b.doubled ? '双倍' : '标准' }}</span>
          <span class="result" :class="{ win: b.outcome === 'BLACKJACK' || b.outcome === 'WIN' }">
            {{ b.outcome === 'BLACKJACK' ? '天胡' : b.outcome === 'WIN' ? '胜' : b.outcome === 'PUSH' ? '和' : b.status === 'PLAYING' ? '进行中' : '负' }}
          </span>
          <span class="meta">我方 {{ b.playerTotal }} 点 vs 庄家 {{ b.status === 'PLAYING' ? '?' : b.dealerTotal }} 点 · 押 {{ b.betAmount }}</span>
          <span class="delta" :class="{ minus: b.netAmount < 0 }">
            {{ b.netAmount > 0 ? '+' : '' }}{{ b.netAmount }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'baccarat'">
      <div class="stats">
        <article>
          <span>总局数</span>
          <b>{{ baccTotal }}</b>
        </article>
        <article>
          <span>净赢局</span>
          <b>{{ baccProfitRounds }}</b>
        </article>
        <article>
          <span>净盈亏</span>
          <b :class="{ minus: baccNet < 0 }">{{ baccNet > 0 ? '+' : '' }}{{ baccNet }}</b>
        </article>
        <article>
          <span>盈利占比</span>
          <b>{{ baccTotal ? Math.round((baccProfitRounds / baccTotal) * 100) : 0 }}%</b>
        </article>
      </div>

      <div class="toolbar">
        <span>最近 {{ baccaratRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <p v-else-if="!baccaratRows.length" class="state">还没有百家乐对局记录。</p>
      <ul v-else class="list">
        <li v-for="r in baccaratRows" :key="r.roundId">
          <span class="date">{{ formatDate(r.createdAt) }}</span>
          <span class="role-tag">{{ r.winner === 'BANKER' ? (r.bankerSix ? '庄6' : '庄胜') : r.winner === 'PLAYER' ? '闲胜' : '和局' }}</span>
          <span class="result" :class="{ win: r.netAmount > 0 }">
            {{ r.netAmount > 0 ? '赢' : r.netAmount === 0 ? '平' : '负' }}
          </span>
          <span class="meta">闲 {{ r.playerPoints }} 点 vs 庄 {{ r.bankerPoints }} 点 · 押 {{ r.totalBet }}</span>
          <span class="delta" :class="{ minus: r.netAmount < 0 }">
            {{ r.netAmount > 0 ? '+' : '' }}{{ r.netAmount }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'holdem'">
      <div class="stats">
        <article>
          <span>总手数</span>
          <b>{{ holdemTotal }}</b>
        </article>
        <article>
          <span>胜场</span>
          <b>{{ holdemWins }}</b>
        </article>
        <article>
          <span>净盈亏</span>
          <b :class="{ minus: holdemNet < 0 }">{{ holdemNet > 0 ? '+' : '' }}{{ holdemNet }}</b>
        </article>
        <article>
          <span>胜率</span>
          <b>{{ holdemTotal ? Math.round((holdemWins / holdemTotal) * 100) : 0 }}%</b>
        </article>
      </div>

      <div class="toolbar">
        <span>最近 {{ holdemRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load">刷新</button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <p v-else-if="!holdemRows.length" class="state">还没有德州扑克对局记录。</p>
      <ul v-else class="list">
        <li v-for="h in holdemRows" :key="h.handId">
          <span class="date">{{ formatDate(h.createdAt) }}</span>
          <span class="role-tag">{{ h.playerHandLabel || '未摊牌' }}</span>
          <span class="result" :class="{ win: h.outcome === 'WIN' || h.outcome === 'DEALER_FOLD' }">
            {{ h.outcome === 'WIN' || h.outcome === 'DEALER_FOLD' ? '胜' : h.outcome === 'SPLIT' ? '平' : h.outcome === 'FOLD' ? '弃' : h.status === 'PLAYING' ? '进行中' : '负' }}
          </span>
          <span class="meta">底池 {{ h.potAmount }} · 投入 {{ h.playerInvested }}</span>
          <span class="delta" :class="{ minus: h.netAmount < 0 }">
            {{ h.netAmount > 0 ? '+' : '' }}{{ h.netAmount }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else>
      <div class="toolbar">
        <div class="tabs" role="tablist" aria-label="流水筛选">
          <button
            v-for="item in ledgerFilters"
            :key="item.key"
            type="button"
            :class="{ active: ledgerFilter === item.key }"
            @click="ledgerFilter = item.key"
          >
            {{ item.label }}
          </button>
        </div>
        <span v-if="walletBalance !== null" class="balance-note">当前余额 {{ walletBalance }} 蛙币</span>
      </div>

      <p v-if="loading" class="state">正在读取流水…</p>
      <p v-else-if="!filteredLedger.length" class="state">该分类下暂无蛙币收支记录。</p>
      <ul v-else class="list">
        <li v-for="item in filteredLedger" :key="item.id" class="ledger-row">
          <span class="date">{{ formatDate(item.createdAt) }}</span>
          <span class="role-tag">{{ gameLabel(item.gameCode) }}</span>
          <span class="meta">{{ sourceLabel(item.source) }} · {{ item.remark ?? '—' }}（余额 {{ item.balanceAfter }}）</span>
          <span class="delta" :class="{ minus: item.delta < 0 }">
            {{ item.delta > 0 ? '+' : '' }}{{ item.delta }}
          </span>
        </li>
      </ul>
    </template>
  </section>
</template>

<style scoped>
.history {
  max-width: 980px;
  margin: 0 auto;
  padding: 52px 0 24px;
}

.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 22px;
}

.eyebrow {
  margin: 0 0 10px;
  color: var(--gold);
  font-size: 10px;
  letter-spacing: 0.22em;
}

h1 {
  margin: 0;
  font-size: clamp(32px, 4.4vw, 44px);
  font-weight: 650;
  letter-spacing: -0.045em;
}

.lede {
  margin: 10px 0 0;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.7;
}

.back {
  flex: none;
  padding: 8px 14px;
  border: 1px solid var(--line-strong);
  border-radius: 8px;
  color: #cfdad4;
  font-size: 11.5px;
  text-decoration: none;
}

.back:hover {
  border-color: var(--gold);
  color: var(--gold-hi);
}

.mode-switch {
  display: flex;
  gap: 8px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.mode-switch button {
  padding: 8px 15px;
  border: 1px solid var(--line-strong);
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.025);
  color: var(--muted);
  font-size: 12.5px;
  cursor: pointer;
}

.mode-switch button.active {
  border-color: var(--gold);
  background: rgba(232, 189, 112, 0.14);
  color: var(--gold-hi);
  font-weight: 650;
}

.stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  border: 1px solid var(--line);
  border-radius: 12px;
  background: rgba(17, 26, 32, 0.82);
  overflow: hidden;
}

.stats article {
  min-width: 0;
  padding: 16px 18px;
  border-right: 1px solid var(--line);
}

.stats article:last-child {
  border-right: 0;
}

.stats span {
  display: block;
  color: var(--faint);
  font-size: 10px;
}

.stats b {
  display: inline-block;
  margin-top: 6px;
  color: #e8eee9;
  font-size: 23px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.02em;
}

.stats b.minus {
  color: #f0857c;
}

.stats small {
  margin-left: 6px;
  color: var(--faint);
  font-size: 10px;
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 22px 0 10px;
  color: var(--muted);
  font-size: 12px;
}

.balance-note {
  color: var(--gold-hi);
  font-variant-numeric: tabular-nums;
}

.tabs {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}

.tabs button,
.refresh {
  padding: 6px 12px;
  border: 1px solid transparent;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  font-size: 11px;
  cursor: pointer;
}

.tabs button:hover,
.refresh:hover:not(:disabled) {
  color: var(--text);
  background: rgba(205, 222, 214, 0.07);
}

.tabs button.active {
  border-color: rgba(232, 189, 112, 0.32);
  background: rgba(232, 189, 112, 0.1);
  color: var(--gold-hi);
}

.refresh:disabled {
  opacity: 0.5;
  cursor: wait;
}

.state {
  margin: 0;
  padding: 40px 16px;
  border: 1px dashed var(--line-strong);
  border-radius: 10px;
  color: var(--muted);
  text-align: center;
  font-size: 12px;
}

.state.error {
  color: #f0857c;
  border-color: rgba(240, 133, 124, 0.3);
}

.list {
  margin: 0;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: rgba(17, 26, 32, 0.82);
  list-style: none;
  overflow: hidden;
}

.list li {
  display: grid;
  grid-template-columns: 86px 58px 36px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid rgba(205, 222, 214, 0.06);
  font-size: 12px;
}

.list li.ledger-row {
  grid-template-columns: 86px 64px minmax(0, 1fr) auto;
}

.list li:last-child {
  border-bottom: 0;
}

.date {
  color: var(--faint);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.role-tag {
  justify-self: start;
  padding: 2px 7px;
  border: 1px solid rgba(130, 213, 170, 0.24);
  border-radius: 5px;
  color: #a9dcc2;
  font-size: 10px;
}

.role-tag.landlord {
  border-color: rgba(232, 189, 112, 0.4);
  color: var(--gold-hi);
  background: rgba(232, 189, 112, 0.08);
}

.result {
  justify-self: start;
  color: #f0857c;
  font-size: 12px;
  font-weight: 700;
}

.result.win {
  color: var(--mint);
}

.meta {
  color: var(--muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.delta {
  color: var(--mint);
  font-size: 13px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}

.delta.minus {
  color: #f0857c;
}

@media (max-width: 720px) {
  .history {
    padding-top: 34px;
  }

  .head {
    align-items: flex-start;
    flex-direction: column;
  }

  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stats article:nth-child(2) {
    border-right: 0;
  }

  .stats article:nth-child(1),
  .stats article:nth-child(2) {
    border-bottom: 1px solid var(--line);
  }

  .list li,
  .list li.ledger-row {
    grid-template-columns: 1fr auto;
    row-gap: 4px;
    padding: 12px 14px;
  }

  .date {
    grid-column: 1;
  }

  .role-tag {
    grid-column: 1;
  }

  .result {
    grid-column: 2;
    grid-row: 1;
  }

  .meta {
    grid-column: 1;
  }

  .delta {
    grid-column: 2;
    grid-row: 2 / span 2;
    align-self: end;
  }
}
</style>
