<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { WzCoinBadge, WzEmpty, WzIcon } from '@wz/ui'
import { updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'

interface HandHistory {
  handId: number
  tableId: number
  gameMode?: 'CLASSIC' | 'NO_SHUFFLE'
  baseScore: number
  multiplier: number
  landlordSeat: number
  seat: number
  won: boolean
  practice: boolean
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
type ModeFilter = 'ALL' | 'CLASSIC' | 'NO_SHUFFLE'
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
const modeFilter = ref<ModeFilter>('ALL')
const ledgerFilter = ref<LedgerFilter>('ALL')

const modes: { key: Mode; label: string }[] = [
  { key: 'ddzz', label: '斗地主战绩' },
  { key: 'slot', label: '老虎机记录' },
  { key: 'lottery', label: '双色球记录' },
  { key: 'roulette', label: '轮盘记录' },
  { key: 'mahjong', label: '麻将记录' },
  { key: 'blackjack', label: '21点记录' },
  { key: 'baccarat', label: '百家乐记录' },
  { key: 'holdem', label: '德州扑克' },
  { key: 'ledger', label: '蛙币流水' }
]

const filtered = computed(() =>
  rows.value.filter((row) => {
    const roleMatch = filter.value === 'ALL' || row.role === filter.value
    const rowMode = row.gameMode === 'NO_SHUFFLE' ? 'NO_SHUFFLE' : 'CLASSIC'
    const modeMatch = modeFilter.value === 'ALL' || rowMode === modeFilter.value
    return roleMatch && modeMatch
  })
)

const filteredLedger = computed(() => {
  if (ledgerFilter.value === 'ALL') return ledgerRows.value
  return ledgerRows.value.filter((row) => (row.gameCode ?? 'platform') === ledgerFilter.value)
})

const total = computed(() => rows.value.length)
const wins = computed(() => rows.value.filter((row) => row.won).length)
const winRate = computed(() => (total.value ? Math.round((wins.value / total.value) * 100) : 0))
const bestMultiplier = computed(() => rows.value.reduce((best, row) => Math.max(best, row.multiplier), 1))
const netScore = computed(() => rows.value.reduce(
  (sum, row) => row.practice ? sum : sum + (row.finalScore ?? 0), 0
))

const slotTotal = computed(() => slotRows.value.length)
const slotWins = computed(() => slotRows.value.filter((s) => s.payoutAmount > 0).length)
const slotTotalBet = computed(() => slotRows.value.reduce((sum, s) => sum + s.betAmount, 0))
const slotNet = computed(() => slotRows.value.reduce((sum, s) => sum + s.netAmount, 0))

const lotteryTotal = computed(() => lotteryRows.value.length)
const lotteryWins = computed(() => lotteryRows.value.filter((t) => t.status === 'WON').length)
const lotteryTotalBet = computed(() => lotteryRows.value.reduce((sum, t) => sum + t.betAmount, 0))
const lotteryNet = computed(() =>
  lotteryRows.value
    .filter((t) => t.status !== 'PENDING')
    .reduce((sum, t) => sum + (t.payoutAmount - t.betAmount), 0)
)

const rouletteTotal = computed(() => rouletteRows.value.length)
const rouletteWins = computed(() => rouletteRows.value.filter((b) => b.status === 'WON').length)
const rouletteTotalBet = computed(() => rouletteRows.value.reduce((sum, b) => sum + b.betAmount, 0))
const rouletteNet = computed(() =>
  rouletteRows.value
    .filter((b) => b.status !== 'PENDING')
    .reduce((sum, b) => sum + (b.payoutAmount - b.betAmount), 0)
)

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

const modeFilters: { key: ModeFilter; label: string }[] = [
  { key: 'ALL', label: '全部模式' },
  { key: 'CLASSIC', label: '经典模式' },
  { key: 'NO_SHUFFLE', label: '不洗牌模式' }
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

const SYMBOL_LABEL: Record<string, string> = {
  CHERRY: '樱桃',
  LEMON: '柠檬',
  BELL: '金铃',
  CLOVER: '四叶草',
  DIAMOND: '钻石',
  SEVEN: '777',
  WILD: '皇冠'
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
    case 'DAILY_CHECKIN': return '每日签到'
    case 'REGISTER_BONUS': return '注册赠送'
    case 'ADMIN_ADJUST': return '后台调整'
    default: return source
  }
}

const loadedModes = new Set<Mode>()

async function loadMode(target: Mode, force = false) {
  if (!force && loadedModes.has(target)) return
  loading.value = true
  error.value = ''
  try {
    switch (target) {
      case 'ddzz':
        rows.value = await http<HandHistory[]>('/api/hands/recent?limit=40')
        break
      case 'slot':
        slotRows.value = await http<SlotHistoryItem[]>('/api/slot/history?limit=40')
        break
      case 'lottery':
        lotteryRows.value = await http<LotteryTicketItem[]>('/api/lottery/tickets?limit=40')
        break
      case 'roulette':
        rouletteRows.value = await http<RouletteBetItem[]>('/api/roulette/bets?limit=40')
        break
      case 'mahjong':
        mahjongRows.value = await http<MahjongHistoryItem[]>('/api/mahjong/history?limit=40')
        break
      case 'blackjack':
        blackjackRows.value = await http<BlackjackHistoryItem[]>('/api/blackjack/history?limit=40')
        break
      case 'baccarat':
        baccaratRows.value = await http<BaccaratHistoryItem[]>('/api/baccarat/history?limit=40')
        break
      case 'holdem':
        holdemRows.value = await http<HoldemHistoryItem[]>('/api/holdem/history?limit=40')
        break
      case 'ledger': {
        const walletData = await http<{ balance: number; items: LedgerEntry[] }>('/api/wallet/ledger?limit=60')
        ledgerRows.value = walletData.items
        walletBalance.value = walletData.balance
        updateCoinBalance(walletData.balance)
        break
      }
    }
    loadedModes.add(target)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '战绩加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function load() {
  loadedModes.delete(mode.value)
  await loadMode(mode.value, true)
}

watch(mode, (next) => {
  void loadMode(next)
})

function roleLabel(row: HandHistory) {
  return row.role === 'LANDLORD' ? '地主' : '农民'
}

function ddzzModeLabel(row: HandHistory) {
  return row.gameMode === 'NO_SHUFFLE' ? '不洗牌模式' : '经典模式'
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
        <p class="lede">统一追踪全平台 8 款玩法战绩与蛙币收支明细，每一局都有据可查。</p>
      </div>
      <div class="head-right">
        <WzCoinBadge v-if="walletBalance !== null" :value="walletBalance" />
        <router-link class="back" to="/">
          <WzIcon name="arrow-left" :size="14" />
          <span>返回大厅</span>
        </router-link>
      </div>
    </header>

    <div class="mode-switch" role="tablist" aria-label="记录分类">
      <button
        v-for="item in modes"
        :key="item.key"
        type="button"
        role="tab"
        :aria-selected="mode === item.key"
        :class="{ active: mode === item.key }"
        @click="mode = item.key"
      >
        {{ item.label }}
      </button>
    </div>

    <p v-if="error" class="form-alert" role="alert">{{ error }}</p>

    <template v-if="mode === 'ddzz'">
      <div class="stats">
        <article>
          <span>总局数</span>
          <b class="tabular">{{ total }}</b>
        </article>
        <article>
          <span>胜率</span>
          <b class="tabular">{{ winRate }}%</b>
          <small class="tabular">{{ wins }} 胜</small>
        </article>
        <article>
          <span>最高倍数</span>
          <b class="tabular">×{{ bestMultiplier }}</b>
        </article>
        <article>
          <span>真人场净盈亏</span>
          <b class="tabular" :class="{ minus: netScore < 0 }">{{ netScore > 0 ? '+' : '' }}{{ netScore }} 蛙币</b>
        </article>
      </div>

      <div class="toolbar">
        <div class="toolbar-filters">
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
          <span class="toolbar-sep" aria-hidden="true"></span>
          <div class="tabs" role="tablist" aria-label="玩法模式筛选">
            <button
              v-for="item in modeFilters"
              :key="item.key"
              type="button"
              role="tab"
              :aria-selected="modeFilter === item.key"
              :class="{ active: modeFilter === item.key }"
              @click="modeFilter = item.key"
            >
              {{ item.label }}
            </button>
          </div>
        </div>
        <button class="refresh" type="button" :disabled="loading" @click="load">
          <WzIcon name="refresh" :size="13" />
          <span>刷新</span>
        </button>
      </div>

      <p v-if="loading" class="state">正在读取战绩…</p>
      <WzEmpty
        v-else-if="!filtered.length"
        icon="history"
        :title="rows.length ? '该筛选下暂无记录' : '还没有已结算的斗地主牌局'"
      />
      <ul v-else class="list">
        <li v-for="row in filtered" :key="row.handId" class="ddzz-row">
          <span class="date tabular">{{ formatDate(row.endedAt ?? row.startedAt) }}</span>
          <span class="hand-tags">
            <span class="mode-tag" :class="{ 'no-shuffle': row.gameMode === 'NO_SHUFFLE' }">{{ ddzzModeLabel(row) }}</span>
            <span class="mode-tag">{{ row.practice ? '练习' : '真人局' }}</span>
          </span>
          <span class="role-tag" :class="{ landlord: row.role === 'LANDLORD' }">{{ roleLabel(row) }}</span>
          <span class="result" :class="{ win: row.won }">{{ row.won ? '胜' : '负' }}</span>
          <span class="meta tabular">底分 {{ row.baseScore }} · 倍数 ×{{ row.multiplier }}</span>
          <span class="delta tabular" :class="{ minus: (row.finalScore ?? 0) < 0 }">
            {{ (row.finalScore ?? 0) > 0 ? '+' : '' }}{{ row.finalScore ?? 0 }} {{ row.practice ? '分（不计蛙币）' : '蛙币' }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'slot'">
      <div class="stats">
        <article><span>旋转次数</span><b class="tabular">{{ slotTotal }}</b></article>
        <article>
          <span>中奖次数</span><b class="tabular">{{ slotWins }}</b>
          <small class="tabular">{{ slotTotal ? Math.round((slotWins / slotTotal) * 100) : 0 }}%</small>
        </article>
        <article><span>累计下注</span><b class="tabular">{{ slotTotalBet }}</b></article>
        <article><span>净盈亏</span><b class="tabular" :class="{ minus: slotNet < 0 }">{{ slotNet > 0 ? '+' : '' }}{{ slotNet }}</b></article>
      </div>

      <div class="toolbar">
        <span>最近 {{ slotRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load"><WzIcon name="refresh" :size="13" /><span>刷新</span></button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <WzEmpty v-else-if="!slotRows.length" icon="slot" title="还没有老虎机记录" />
      <ul v-else class="list">
        <li v-for="item in slotRows" :key="item.spinId">
          <span class="date tabular">{{ formatDate(item.createdAt) }}</span>
          <span class="role-tag tabular">×{{ item.multiplier }}</span>
          <span class="result" :class="{ win: item.payoutAmount > 0 }">{{ item.payoutAmount > 0 ? '中奖' : '未中' }}</span>
          <span class="meta">
            {{ item.grid.map((r) => r.map((c) => SYMBOL_LABEL[c] ?? c).join('·')).join(' / ') }} · 押 {{ item.betAmount }}
          </span>
          <span class="delta tabular" :class="{ minus: item.netAmount < 0 }">
            {{ item.netAmount > 0 ? '+' : '' }}{{ item.netAmount }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'lottery'">
      <div class="stats">
        <article><span>投注注数</span><b class="tabular">{{ lotteryTotal }}</b></article>
        <article>
          <span>中奖注数</span><b class="tabular">{{ lotteryWins }}</b>
          <small class="tabular">{{ lotteryTotal ? Math.round((lotteryWins / lotteryTotal) * 100) : 0 }}%</small>
        </article>
        <article><span>累计投注</span><b class="tabular">{{ lotteryTotalBet }}</b></article>
        <article><span>已结算净盈亏</span><b class="tabular" :class="{ minus: lotteryNet < 0 }">{{ lotteryNet > 0 ? '+' : '' }}{{ lotteryNet }}</b></article>
      </div>

      <div class="toolbar">
        <span>最近 {{ lotteryRows.length }} 笔投注</span>
        <button class="refresh" type="button" :disabled="loading" @click="load"><WzIcon name="refresh" :size="13" /><span>刷新</span></button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <WzEmpty v-else-if="!lotteryRows.length" icon="lottery" title="还没有双色球投注记录" />
      <ul v-else class="list">
        <li v-for="t in lotteryRows" :key="t.ticketId">
          <span class="date tabular">{{ formatDate(t.createdAt) }}</span>
          <span class="role-tag tabular">{{ t.issueNo }}</span>
          <span class="result" :class="{ win: t.status === 'WON', pending: t.status === 'PENDING' }">
            {{ t.status === 'PENDING' ? '待开奖' : t.status === 'WON' ? '中奖' : '未中' }}
          </span>
          <span class="meta tabular">
            红 {{ t.redBalls.map((n) => String(n).padStart(2, '0')).join(' ') }} · 蓝 {{ String(t.blueBall).padStart(2, '0') }} · {{ t.multiple }}倍
          </span>
          <span
            class="delta tabular"
            :class="{ minus: t.status !== 'WON' && t.status !== 'PENDING', pending: t.status === 'PENDING' }"
          >
            {{ t.status === 'PENDING' ? `-${t.betAmount} (待开)` : t.payoutAmount > 0 ? `+${t.payoutAmount - t.betAmount}` : `-${t.betAmount}` }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'roulette'">
      <div class="stats">
        <article><span>押注笔数</span><b class="tabular">{{ rouletteTotal }}</b></article>
        <article>
          <span>命中笔数</span><b class="tabular">{{ rouletteWins }}</b>
          <small class="tabular">{{ rouletteTotal ? Math.round((rouletteWins / rouletteTotal) * 100) : 0 }}%</small>
        </article>
        <article><span>累计押注</span><b class="tabular">{{ rouletteTotalBet }}</b></article>
        <article><span>已结算净盈亏</span><b class="tabular" :class="{ minus: rouletteNet < 0 }">{{ rouletteNet > 0 ? '+' : '' }}{{ rouletteNet }}</b></article>
      </div>

      <div class="toolbar">
        <span>最近 {{ rouletteRows.length }} 笔押注</span>
        <button class="refresh" type="button" :disabled="loading" @click="load"><WzIcon name="refresh" :size="13" /><span>刷新</span></button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <WzEmpty v-else-if="!rouletteRows.length" icon="roulette" title="还没有轮盘押注记录" />
      <ul v-else class="list">
        <li v-for="b in rouletteRows" :key="b.betId">
          <span class="date tabular">{{ formatDate(b.createdAt) }}</span>
          <span class="role-tag tabular">{{ b.roundNo.slice(-4) }}</span>
          <span class="result" :class="{ win: b.status === 'WON', pending: b.status === 'PENDING' }">
            {{ b.status === 'PENDING' ? '待开' : b.status === 'WON' ? '命中' : '未中' }}
          </span>
          <span class="meta tabular">{{ b.label }} · 赔率 ×{{ b.multiplier }} · 押 {{ b.betAmount }}</span>
          <span
            class="delta tabular"
            :class="{ minus: b.status !== 'WON' && b.status !== 'PENDING', pending: b.status === 'PENDING' }"
          >
            {{ b.status === 'PENDING' ? `-${b.betAmount} (待开)` : b.payoutAmount > 0 ? `+${b.payoutAmount - b.betAmount}` : `-${b.betAmount}` }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'mahjong'">
      <div class="stats">
        <article><span>对局数</span><b class="tabular">{{ mjTotal }}</b></article>
        <article>
          <span>胡牌胜率</span><b class="tabular">{{ mjTotal ? Math.round((mjWins / mjTotal) * 100) : 0 }}%</b>
          <small class="tabular">{{ mjWins }} 胜</small>
        </article>
        <article><span>真人场净盈亏</span><b class="tabular" :class="{ minus: mjNet < 0 }">{{ mjNet > 0 ? '+' : '' }}{{ mjNet }}</b></article>
        <article><span>练习场次数</span><b class="tabular">{{ mahjongRows.filter((m) => m.practice).length }}</b></article>
      </div>

      <div class="toolbar">
        <span>最近 {{ mahjongRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load"><WzIcon name="refresh" :size="13" /><span>刷新</span></button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <WzEmpty v-else-if="!mahjongRows.length" icon="mahjong" title="还没有麻将对局记录" />
      <ul v-else class="list">
        <li v-for="m in mahjongRows" :key="m.id">
          <span class="date tabular">{{ formatDate(m.createdAt) }}</span>
          <span class="role-tag">{{ m.practice ? '练习' : m.roomCode }}</span>
          <span class="result" :class="{ win: m.won }">
            {{ m.winType === 'DRAW' ? '流局' : m.won ? '胡' : '负' }}
          </span>
          <span class="meta tabular">底分 {{ m.baseScore }} · {{ m.fanSummary || '平胡' }}</span>
          <span class="delta tabular" :class="{ minus: m.delta < 0 }">
            {{ m.delta > 0 ? '+' : '' }}{{ m.delta }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'blackjack'">
      <div class="stats">
        <article><span>总手数</span><b class="tabular">{{ bjTotal }}</b></article>
        <article><span>胜场</span><b class="tabular">{{ bjWins }}</b></article>
        <article><span>净盈亏</span><b class="tabular" :class="{ minus: bjNet < 0 }">{{ bjNet > 0 ? '+' : '' }}{{ bjNet }}</b></article>
        <article><span>胜率</span><b class="tabular">{{ bjTotal ? Math.round((bjWins / bjTotal) * 100) : 0 }}%</b></article>
      </div>

      <div class="toolbar">
        <span>最近 {{ blackjackRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load"><WzIcon name="refresh" :size="13" /><span>刷新</span></button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <WzEmpty v-else-if="!blackjackRows.length" icon="blackjack" title="还没有 21 点对局记录" />
      <ul v-else class="list">
        <li v-for="b in blackjackRows" :key="b.handId">
          <span class="date tabular">{{ formatDate(b.createdAt) }}</span>
          <span class="role-tag">{{ b.doubled ? '双倍' : '标准' }}</span>
          <span class="result" :class="{ win: b.outcome === 'BLACKJACK' || b.outcome === 'WIN' }">
            {{ b.outcome === 'BLACKJACK' ? '黑杰克' : b.outcome === 'WIN' ? '胜' : b.outcome === 'PUSH' ? '和' : b.status === 'PLAYING' ? '进行中' : '负' }}
          </span>
          <span class="meta tabular">我方 {{ b.playerTotal }} 点 vs 庄家 {{ b.status === 'PLAYING' ? '?' : b.dealerTotal }} 点 · 押 {{ b.betAmount }}</span>
          <span class="delta tabular" :class="{ minus: b.netAmount < 0 }">
            {{ b.netAmount > 0 ? '+' : '' }}{{ b.netAmount }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'baccarat'">
      <div class="stats">
        <article><span>总局数</span><b class="tabular">{{ baccTotal }}</b></article>
        <article><span>净赢局</span><b class="tabular">{{ baccProfitRounds }}</b></article>
        <article><span>净盈亏</span><b class="tabular" :class="{ minus: baccNet < 0 }">{{ baccNet > 0 ? '+' : '' }}{{ baccNet }}</b></article>
        <article><span>盈利占比</span><b class="tabular">{{ baccTotal ? Math.round((baccProfitRounds / baccTotal) * 100) : 0 }}%</b></article>
      </div>

      <div class="toolbar">
        <span>最近 {{ baccaratRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load"><WzIcon name="refresh" :size="13" /><span>刷新</span></button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <WzEmpty v-else-if="!baccaratRows.length" icon="baccarat" title="还没有百家乐对局记录" />
      <ul v-else class="list">
        <li v-for="r in baccaratRows" :key="r.roundId">
          <span class="date tabular">{{ formatDate(r.createdAt) }}</span>
          <span class="role-tag">{{ r.winner === 'BANKER' ? (r.bankerSix ? '庄6' : '庄胜') : r.winner === 'PLAYER' ? '闲胜' : '和局' }}</span>
          <span class="result" :class="{ win: r.netAmount > 0 }">
            {{ r.netAmount > 0 ? '赢' : r.netAmount === 0 ? '平' : '负' }}
          </span>
          <span class="meta tabular">闲 {{ r.playerPoints }} 点 vs 庄 {{ r.bankerPoints }} 点 · 押 {{ r.totalBet }}</span>
          <span class="delta tabular" :class="{ minus: r.netAmount < 0 }">
            {{ r.netAmount > 0 ? '+' : '' }}{{ r.netAmount }}
          </span>
        </li>
      </ul>
    </template>

    <template v-else-if="mode === 'holdem'">
      <div class="stats">
        <article><span>总手数</span><b class="tabular">{{ holdemTotal }}</b></article>
        <article><span>胜场</span><b class="tabular">{{ holdemWins }}</b></article>
        <article><span>净盈亏</span><b class="tabular" :class="{ minus: holdemNet < 0 }">{{ holdemNet > 0 ? '+' : '' }}{{ holdemNet }}</b></article>
        <article><span>胜率</span><b class="tabular">{{ holdemTotal ? Math.round((holdemWins / holdemTotal) * 100) : 0 }}%</b></article>
      </div>

      <div class="toolbar">
        <span>最近 {{ holdemRows.length }} 局</span>
        <button class="refresh" type="button" :disabled="loading" @click="load"><WzIcon name="refresh" :size="13" /><span>刷新</span></button>
      </div>

      <p v-if="loading" class="state">正在读取记录…</p>
      <WzEmpty v-else-if="!holdemRows.length" icon="holdem" title="还没有德州扑克对局记录" />
      <ul v-else class="list">
        <li v-for="h in holdemRows" :key="h.handId">
          <span class="date tabular">{{ formatDate(h.createdAt) }}</span>
          <span class="role-tag">{{ h.playerHandLabel || '未摊牌' }}</span>
          <span class="result" :class="{ win: h.outcome === 'WIN' || h.outcome === 'DEALER_FOLD' }">
            {{ h.outcome === 'WIN' || h.outcome === 'DEALER_FOLD' ? '胜' : h.outcome === 'SPLIT' ? '平' : h.outcome === 'FOLD' ? '弃' : h.status === 'PLAYING' ? '进行中' : '负' }}
          </span>
          <span class="meta tabular">底池 {{ h.potAmount }} · 投入 {{ h.playerInvested }}</span>
          <span class="delta tabular" :class="{ minus: h.netAmount < 0 }">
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
            role="tab"
            :aria-selected="ledgerFilter === item.key"
            :class="{ active: ledgerFilter === item.key }"
            @click="ledgerFilter = item.key"
          >
            {{ item.label }}
          </button>
        </div>
        <button class="refresh" type="button" :disabled="loading" @click="load">
          <WzIcon name="refresh" :size="13" />
          <span>刷新</span>
        </button>
      </div>

      <p v-if="loading" class="state">正在读取流水…</p>
      <WzEmpty v-else-if="!filteredLedger.length" icon="wallet" title="该分类下暂无蛙币收支记录" />
      <ul v-else class="list">
        <li v-for="item in filteredLedger" :key="item.id" class="ledger-row">
          <span class="date tabular">{{ formatDate(item.createdAt) }}</span>
          <span class="role-tag">{{ gameLabel(item.gameCode) }}</span>
          <span class="meta tabular">{{ sourceLabel(item.source) }} · {{ item.remark ?? '—' }}（余额 {{ item.balanceAfter }}）</span>
          <span class="delta tabular" :class="{ minus: item.delta < 0 }">
            {{ item.delta > 0 ? '+' : '' }}{{ item.delta }}
          </span>
        </li>
      </ul>
    </template>
  </section>
</template>

<style scoped>
.history {
  max-width: 1000px;
  margin: 0 auto;
  padding: 28px 0 44px;
  animation: wz-fade-up 220ms var(--ease-snappy);
}

.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 18px;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

.head-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.eyebrow {
  margin: 0 0 6px;
  color: var(--accent-gold);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.18em;
}

h1 {
  margin: 0;
  font-size: clamp(26px, 4vw, 36px);
  font-weight: 700;
  letter-spacing: -0.03em;
}

.lede {
  margin: 8px 0 0;
  color: var(--text-secondary);
  font-size: 13px;
}

.back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  text-decoration: none;
}

.back:hover {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.mode-switch {
  display: flex;
  gap: 8px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.mode-switch button {
  height: 34px;
  padding: 0 14px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.mode-switch button.active {
  border-color: var(--accent-gold);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
}

.stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  overflow: hidden;
}

.stats article {
  min-width: 0;
  padding: 16px 18px;
  border-right: 1px solid var(--border-subtle);
}

.stats article:last-child {
  border-right: 0;
}

.stats span {
  display: block;
  color: var(--text-muted);
  font-size: 11px;
}

.stats b {
  display: inline-block;
  margin-top: 6px;
  color: var(--text-primary);
  font-size: 24px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.stats b.minus {
  color: var(--accent-loss);
}

.stats small {
  margin-left: 6px;
  color: var(--text-muted);
  font-size: 11px;
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 18px 0 10px;
  color: var(--text-secondary);
  font-size: 12px;
  flex-wrap: wrap;
}

.toolbar-filters {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.toolbar-sep {
  width: 1px;
  height: 16px;
  background: var(--border-subtle);
}

.tabs {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.tabs button,
.refresh {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 30px;
  padding: 0 11px;
  border-radius: var(--radius-sm);
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.tabs button:hover,
.refresh:hover:not(:disabled) {
  color: var(--text-primary);
  background: rgba(255, 255, 255, 0.05);
}

.tabs button.active {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
}

.refresh:disabled {
  opacity: 0.5;
  cursor: wait;
}

.state {
  margin: 0;
  padding: 36px 16px;
  border: 1px dashed var(--border-default);
  border-radius: var(--radius-md);
  color: var(--text-secondary);
  text-align: center;
  font-size: 13px;
}

.list {
  margin: 0;
  padding: 0;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  list-style: none;
  overflow: hidden;
}

.list li {
  display: grid;
  grid-template-columns: 92px 68px 46px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border-subtle);
  font-size: 12.5px;
}

.list li.ddzz-row {
  grid-template-columns: 92px auto 64px 42px minmax(0, 1fr) auto;
}

.list li.ledger-row {
  grid-template-columns: 92px 72px minmax(0, 1fr) auto;
}

.list li:last-child {
  border-bottom: 0;
}

.date {
  color: var(--text-muted);
  font-size: 11.5px;
}

.role-tag {
  justify-self: start;
  padding: 2px 8px;
  border-radius: 6px;
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-size: 11px;
  font-weight: 600;
}

.role-tag.landlord {
  border-color: var(--border-gold);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
}

.hand-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.mode-tag {
  justify-self: start;
  padding: 2px 7px;
  border-radius: 6px;
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-secondary);
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}

.mode-tag.no-shuffle {
  border-color: rgba(245, 196, 105, 0.45);
  background: linear-gradient(90deg, rgba(245, 196, 105, 0.16), rgba(229, 72, 77, 0.12));
  color: var(--accent-gold-hi);
}

.result {
  color: var(--accent-loss);
  font-weight: 700;
}

.result.win {
  color: var(--accent-win);
}

.result.pending {
  color: var(--accent-gold-hi);
}

.meta {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
}

.delta {
  color: var(--accent-win);
  font-weight: 700;
  text-align: right;
}

.delta.minus {
  color: var(--accent-loss);
}

.delta.pending {
  color: var(--text-muted);
  font-weight: 500;
}

@media (max-width: 720px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .stats article {
    border-bottom: 1px solid var(--border-subtle);
  }
  .list li,
  .list li.ledger-row {
    grid-template-columns: 82px auto 1fr auto;
  }
  .list li.ddzz-row {
    grid-template-columns: 1fr auto auto;
  }
  .ddzz-row .hand-tags, .ddzz-row .delta {
    grid-column: 1 / -1;
  }
  .ddzz-row .hand-tags { grid-row: 1; }
  .list li .meta {
    grid-column: 1 / -1;
    white-space: normal;
  }
}
</style>
