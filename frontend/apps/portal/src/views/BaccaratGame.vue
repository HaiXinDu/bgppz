<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import coinIcon from '../assets/coin.png'

type BetSpot = 'PLAYER' | 'BANKER' | 'TIE' | 'PLAYER_PAIR' | 'BANKER_PAIR'

interface BaccaratConfig {
  enabled: boolean
  comingSoon: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  chipOptions: number[]
  ruleSummary: string
}

interface SettledBet {
  betType: BetSpot | string
  betAmount: number
  payoutAmount: number
  status: 'WON' | 'PUSH' | 'LOST' | string
}

interface RoundView {
  roundId: string
  bets: SettledBet[]
  totalBet: number
  totalPayout: number
  netAmount: number
  playerCards: string[]
  bankerCards: string[]
  playerPoints: number
  bankerPoints: number
  winner: 'PLAYER' | 'BANKER' | 'TIE'
  playerPair: boolean
  bankerPair: boolean
  bankerSix: boolean
  balanceAfter: number
  seedCommit: string
  serverSeed: string
  createdAt: string | null
}

interface RoadCell {
  winner: 'BANKER' | 'PLAYER'
  ties: number
  playerPair: boolean
  bankerPair: boolean
  bankerSix: boolean
}

const router = useRouter()

const config = ref<BaccaratConfig | null>(null)
const currentRound = ref<RoundView | null>(null)
const history = ref<RoundView[]>([])
const selectedChip = ref(20)
const lastBets = ref<Partial<Record<BetSpot, number>>>({})
const loading = ref(true)
const dealing = ref(false)
const error = ref('')
const verifyResult = ref('')

const stakes = reactive<Record<BetSpot, number>>({
  PLAYER: 0,
  BANKER: 0,
  TIE: 0,
  PLAYER_PAIR: 0,
  BANKER_PAIR: 0
})

const loggedIn = computed(() => isLoggedIn())

const totalStake = computed(() =>
  stakes.PLAYER + stakes.BANKER + stakes.TIE + stakes.PLAYER_PAIR + stakes.BANKER_PAIR
)

const hasLastBets = computed(() => Object.values(lastBets.value).some((v) => (v ?? 0) > 0))

// 按时间正序用于路单展示（history 接口为倒序）
const chronoRounds = computed(() => [...history.value].reverse())

const roadCounts = computed(() => {
  let banker = 0
  let player = 0
  let tie = 0
  let pairs = 0
  for (const r of history.value) {
    if (r.winner === 'BANKER') banker++
    else if (r.winner === 'PLAYER') player++
    else tie++
    if (r.playerPair || r.bankerPair) pairs++
  }
  return { banker, player, tie, pairs }
})

const bigRoadCols = computed<RoadCell[][]>(() => {
  const cols: RoadCell[][] = []
  let prevSide: 'BANKER' | 'PLAYER' | null = null
  let pendingTies = 0

  for (const r of chronoRounds.value) {
    if (r.winner === 'TIE') {
      if (cols.length) {
        const lastCol = cols[cols.length - 1]
        lastCol[lastCol.length - 1].ties += 1
      } else {
        pendingTies += 1
      }
      continue
    }
    const side = r.winner
    const cell: RoadCell = {
      winner: side,
      ties: pendingTies,
      playerPair: r.playerPair,
      bankerPair: r.bankerPair,
      bankerSix: r.bankerSix
    }
    pendingTies = 0
    if (side === prevSide && cols.length) {
      cols[cols.length - 1].push(cell)
    } else {
      cols.push([cell])
      prevSide = side
    }
  }
  return cols.slice(-18)
})

function parseCard(code: string): { suitSymbol: string; rank: string; red: boolean } {
  const suit = code.charAt(0)
  const rank = code.slice(1)
  const map: Record<string, { symbol: string; red: boolean }> = {
    S: { symbol: '♠', red: false },
    H: { symbol: '♥', red: true },
    D: { symbol: '♦', red: true },
    C: { symbol: '♣', red: false }
  }
  const meta = map[suit] ?? { symbol: '♠', red: false }
  return { suitSymbol: meta.symbol, rank, red: meta.red }
}

function spotLabel(spot: string): string {
  switch (spot) {
    case 'PLAYER':
      return '闲赢'
    case 'BANKER':
      return '庄赢'
    case 'TIE':
      return '和局'
    case 'PLAYER_PAIR':
      return '闲对'
    case 'BANKER_PAIR':
      return '庄对'
    default:
      return spot
  }
}

function winnerHeadline(r: RoundView): string {
  if (r.winner === 'TIE') return `和局 ${r.playerPoints} : ${r.bankerPoints}（庄闲下注退回本金）`
  if (r.winner === 'BANKER') {
    return r.bankerSix
      ? `庄家 6 点胜出！免佣按 0.5 倍赔付（庄 ${r.bankerPoints} vs 闲 ${r.playerPoints}）`
      : `庄家胜出！（庄 ${r.bankerPoints} vs 闲 ${r.playerPoints}）`
  }
  return `闲家胜出！（闲 ${r.playerPoints} vs 庄 ${r.bankerPoints}）`
}

function makeReqId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID()
  }
  return `bacc-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

async function loadInitial() {
  loading.value = true
  error.value = ''
  try {
    const cfg = await http<BaccaratConfig>('/api/baccarat/config')
    config.value = cfg
    if (cfg.chipOptions.length && !cfg.chipOptions.includes(selectedChip.value)) {
      selectedChip.value = cfg.chipOptions[0]
    }
    if (loggedIn.value) {
      history.value = await http<RoundView[]>('/api/baccarat/history?limit=40').catch(() => [])
      if (history.value.length) {
        currentRound.value = history.value[0]
      }
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载百家乐配置失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function ensureAuth(): boolean {
  if (!loggedIn.value) {
    router.push({ name: 'login', query: { redirect: '/games/baccarat' } })
    return false
  }
  return true
}

function addStake(spot: BetSpot) {
  if (dealing.value) return
  const next = stakes[spot] + selectedChip.value
  const maxBet = config.value?.maxBet ?? 1000
  if (next > maxBet) {
    error.value = `${spotLabel(spot)} 单区上限为 ${maxBet} 蛙币`
    return
  }
  error.value = ''
  stakes[spot] = next
}

function clearStakes() {
  if (dealing.value) return
  stakes.PLAYER = 0
  stakes.BANKER = 0
  stakes.TIE = 0
  stakes.PLAYER_PAIR = 0
  stakes.BANKER_PAIR = 0
  error.value = ''
}

function repeatLast() {
  if (dealing.value || !hasLastBets.value) return
  clearStakes()
  for (const spot of Object.keys(lastBets.value) as BetSpot[]) {
    stakes[spot] = lastBets.value[spot] ?? 0
  }
}

async function dealRound() {
  if (!ensureAuth() || dealing.value) return
  const payloadBets = (Object.keys(stakes) as BetSpot[])
    .filter((spot) => stakes[spot] > 0)
    .map((spot) => ({ betType: spot, amount: stakes[spot] }))

  if (!payloadBets.length) {
    error.value = '请先点击下方投注区域放置筹码'
    return
  }

  const minBet = config.value?.minBet ?? 10
  for (const item of payloadBets) {
    if (item.amount < minBet) {
      error.value = `${spotLabel(item.betType)} 至少下注 ${minBet} 蛙币`
      return
    }
  }

  dealing.value = true
  error.value = ''
  verifyResult.value = ''
  try {
    const res = await http<RoundView>('/api/baccarat/deal', {
      method: 'POST',
      body: { bets: payloadBets, clientReqId: makeReqId() }
    })
    currentRound.value = res
    updateCoinBalance(res.balanceAfter)
    lastBets.value = {
      PLAYER: stakes.PLAYER,
      BANKER: stakes.BANKER,
      TIE: stakes.TIE,
      PLAYER_PAIR: stakes.PLAYER_PAIR,
      BANKER_PAIR: stakes.BANKER_PAIR
    }
    history.value = await http<RoundView[]>('/api/baccarat/history?limit=40').catch(() => [res, ...history.value])
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '发牌开奖失败，请稍后重试'
  } finally {
    dealing.value = false
  }
}

async function verifySeed() {
  if (!currentRound.value?.serverSeed || !currentRound.value.seedCommit) return
  try {
    const buf = new TextEncoder().encode(currentRound.value.serverSeed)
    const digest = await crypto.subtle.digest('SHA-256', buf)
    const hex = Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
    verifyResult.value = hex === currentRound.value.seedCommit
      ? '校验通过：SHA-256(ServerSeed) 与开局承诺一致'
      : '校验不一致！'
  } catch {
    verifyResult.value = '当前浏览器不支持 WebCrypto SHA-256'
  }
}

function formatTime(value: string | null): string {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return value.replace('T', ' ').slice(5, 16)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

onMounted(loadInitial)
</script>

<template>
  <section class="bacc-page">
    <header class="bacc-head">
      <div>
        <p class="eyebrow">BACCARAT · 8 DECKS · NO COMMISSION</p>
        <h1>经典百家乐</h1>
        <p class="lede">{{ config?.ruleSummary || '八副牌免佣经典百家乐，支持庄/闲/和/对子多区投注与珠盘大路走势。' }}</p>
      </div>
      <div class="head-right">
        <div v-if="loggedIn" class="wallet-pill">
          <img :src="coinIcon" alt="蛙币" />
          <span>余额 <b>{{ authState.user?.coin ?? 0 }}</b></span>
        </div>
        <button v-else class="btn-login" type="button" @click="ensureAuth">登录后下注</button>
        <router-link class="back" to="/">返回大厅</router-link>
      </div>
    </header>

    <p v-if="error" class="err-banner">{{ error }}</p>

    <div v-if="loading" class="loading-box">正在洗牌布置牌桌…</div>

    <div v-else class="table-shell">
      <div class="table-meta">
        <span>单区限额 {{ config?.minBet ?? 10 }} ~ {{ config?.maxBet ?? 1000 }} 蛙币</span>
        <span>免佣规则：庄 6 点赢赔 0.5 倍</span>
        <span>和局自动退回庄/闲本金</span>
      </div>

      <!-- 闲庄开牌区 -->
      <div class="hands-grid">
        <div class="hand-box player-box" :class="{ won: currentRound?.winner === 'PLAYER' }">
          <div class="hand-top">
            <span class="side-name">闲 PLAYER</span>
            <span v-if="currentRound?.playerPair" class="pair-pill">闲对 1:11</span>
            <span v-if="currentRound" class="pts-pill">{{ currentRound.playerPoints }} 点</span>
          </div>
          <div class="cards-row">
            <template v-if="currentRound">
              <div
                v-for="(c, idx) in currentRound.playerCards"
                :key="`p-${idx}-${c}`"
                class="card"
                :class="{ red: parseCard(c).red, third: idx === 2 }"
              >
                <span class="rank">{{ parseCard(c).rank }}</span>
                <span v-if="idx === 2" class="third-tag">补</span>
                <span class="suit">{{ parseCard(c).suitSymbol }}</span>
              </div>
            </template>
            <div v-else class="empty-slot">等待发牌</div>
          </div>
        </div>

        <div class="vs-mid">VS</div>

        <div class="hand-box banker-box" :class="{ won: currentRound?.winner === 'BANKER' }">
          <div class="hand-top">
            <span class="side-name">庄 BANKER</span>
            <span v-if="currentRound?.bankerPair" class="pair-pill">庄对 1:11</span>
            <span v-if="currentRound" class="pts-pill">{{ currentRound.bankerPoints }} 点</span>
          </div>
          <div class="cards-row">
            <template v-if="currentRound">
              <div
                v-for="(c, idx) in currentRound.bankerCards"
                :key="`b-${idx}-${c}`"
                class="card"
                :class="{ red: parseCard(c).red, third: idx === 2 }"
              >
                <span class="rank">{{ parseCard(c).rank }}</span>
                <span v-if="idx === 2" class="third-tag">补</span>
                <span class="suit">{{ parseCard(c).suitSymbol }}</span>
              </div>
            </template>
            <div v-else class="empty-slot">等待发牌</div>
          </div>
        </div>
      </div>

      <!-- 本局开奖横幅 -->
      <div v-if="currentRound" class="result-bar" :class="currentRound.winner.toLowerCase()">
        <strong>{{ winnerHeadline(currentRound) }}</strong>
        <span>
          投入 {{ currentRound.totalBet }} · 返还 {{ currentRound.totalPayout }} ·
          <b>{{ currentRound.netAmount >= 0 ? `+${currentRound.netAmount}` : currentRound.netAmount }}</b>
        </span>
      </div>

      <!-- 五区投注桌垫 -->
      <div class="bet-mat">
        <div class="mat-top">
          <button
            type="button"
            class="spot pair-p"
            :class="{ active: stakes.PLAYER_PAIR > 0 }"
            @click="addStake('PLAYER_PAIR')"
          >
            <span class="spot-name">闲对</span>
            <span class="spot-odds">1 : 11</span>
            <span v-if="stakes.PLAYER_PAIR" class="chip-badge">{{ stakes.PLAYER_PAIR }}</span>
          </button>

          <button
            type="button"
            class="spot tie"
            :class="{ active: stakes.TIE > 0 }"
            @click="addStake('TIE')"
          >
            <span class="spot-name">和局 TIE</span>
            <span class="spot-odds">1 : 8</span>
            <span v-if="stakes.TIE" class="chip-badge">{{ stakes.TIE }}</span>
          </button>

          <button
            type="button"
            class="spot pair-b"
            :class="{ active: stakes.BANKER_PAIR > 0 }"
            @click="addStake('BANKER_PAIR')"
          >
            <span class="spot-name">庄对</span>
            <span class="spot-odds">1 : 11</span>
            <span v-if="stakes.BANKER_PAIR" class="chip-badge">{{ stakes.BANKER_PAIR }}</span>
          </button>
        </div>

        <div class="mat-main">
          <button
            type="button"
            class="spot player"
            :class="{ active: stakes.PLAYER > 0 }"
            @click="addStake('PLAYER')"
          >
            <span class="spot-name">闲 PLAYER</span>
            <span class="spot-odds">1 : 1（和局退本）</span>
            <span v-if="stakes.PLAYER" class="chip-badge">{{ stakes.PLAYER }}</span>
          </button>

          <button
            type="button"
            class="spot banker"
            :class="{ active: stakes.BANKER > 0 }"
            @click="addStake('BANKER')"
          >
            <span class="spot-name">庄 BANKER</span>
            <span class="spot-odds">1 : 1（6点赢赔半）</span>
            <span v-if="stakes.BANKER" class="chip-badge">{{ stakes.BANKER }}</span>
          </button>
        </div>
      </div>

      <!-- 筹码与操作栏 -->
      <div class="controls">
        <div class="chips">
          <button
            v-for="chip in config?.chipOptions ?? [10, 20, 50, 100, 200, 500, 1000]"
            :key="chip"
            type="button"
            class="chip"
            :class="{ active: selectedChip === chip }"
            @click="selectedChip = chip"
          >
            {{ chip }}
          </button>
        </div>

        <div class="actions">
          <button type="button" class="btn-sub" :disabled="dealing || totalStake === 0" @click="clearStakes">
            清空
          </button>
          <button type="button" class="btn-sub" :disabled="dealing || !hasLastBets" @click="repeatLast">
            续押
          </button>
          <button
            type="button"
            class="btn-deal"
            :disabled="dealing || config?.enabled === false"
            @click="dealRound"
          >
            {{ dealing ? '开牌中…' : `发牌开奖（共 ${totalStake}）` }}
          </button>
        </div>
      </div>

      <!-- 公平性校验 -->
      <div v-if="currentRound" class="fair-box">
        <div class="fair-row">
          <span>种子承诺 (SHA-256)：</span>
          <code>{{ currentRound.seedCommit }}</code>
        </div>
        <div class="fair-row">
          <span>明文种子 (ServerSeed)：</span>
          <code>{{ currentRound.serverSeed }}</code>
          <button class="btn-verify" type="button" @click="verifySeed">本地验算</button>
        </div>
        <p v-if="verifyResult" class="verify-ok">{{ verifyResult }}</p>
      </div>
    </div>

    <!-- 路单走势（珠盘路 + 大路） -->
    <section v-if="loggedIn" class="road-card">
      <div class="road-head">
        <h2>路单走势</h2>
        <div class="road-stats">
          <span class="rs-b">庄 {{ roadCounts.banker }}</span>
          <span class="rs-p">闲 {{ roadCounts.player }}</span>
          <span class="rs-t">和 {{ roadCounts.tie }}</span>
          <span class="rs-pair">对子 {{ roadCounts.pairs }}</span>
        </div>
      </div>

      <p v-if="!chronoRounds.length" class="empty-note">开牌后自动记录珠盘路与大路走势。</p>
      <div v-else class="roads-wrap">
        <div>
          <p class="road-label">珠盘路（近期 {{ chronoRounds.length }} 局）</p>
          <div class="bead-plate">
            <div
              v-for="r in chronoRounds.slice(-24)"
              :key="`bead-${r.roundId}`"
              class="bead"
              :class="r.winner.toLowerCase()"
              :title="`闲${r.playerPoints} vs 庄${r.bankerPoints}`"
            >
              {{ r.winner === 'BANKER' ? '庄' : r.winner === 'PLAYER' ? '闲' : '和' }}
              <i v-if="r.bankerPair" class="dot-b" />
              <i v-if="r.playerPair" class="dot-p" />
            </div>
          </div>
        </div>

        <div>
          <p class="road-label">大路（连庄 / 连闲列）</p>
          <div class="big-road">
            <div v-for="(col, cIdx) in bigRoadCols" :key="`col-${cIdx}`" class="road-col">
              <div
                v-for="(cell, rIdx) in col"
                :key="`cell-${cIdx}-${rIdx}`"
                class="road-ring"
                :class="cell.winner.toLowerCase()"
              >
                <span v-if="cell.ties > 0" class="tie-slash">{{ cell.ties }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- 最近记录 -->
    <section v-if="loggedIn" class="hist-card">
      <div class="hist-head">
        <h2>最近百家乐对局</h2>
        <router-link to="/history">查看全部战绩 →</router-link>
      </div>
      <p v-if="!history.length" class="empty-note">暂无对局记录，选择筹码开始第一手！</p>
      <ul v-else class="hist-list">
        <li v-for="r in history.slice(0, 12)" :key="r.roundId">
          <span class="h-time">{{ formatTime(r.createdAt) }}</span>
          <span class="h-tag" :class="r.winner.toLowerCase()">
            {{ r.winner === 'BANKER' ? (r.bankerSix ? '庄6' : '庄胜') : r.winner === 'PLAYER' ? '闲胜' : '和局' }}
          </span>
          <span class="h-info">
            闲 {{ r.playerPoints }} 点 vs 庄 {{ r.bankerPoints }} 点 ·
            {{ r.bets.map((b) => `${spotLabel(b.betType)} ${b.betAmount}`).join(' / ') }}
          </span>
          <span class="h-delta" :class="{ minus: r.netAmount < 0, plus: r.netAmount > 0 }">
            {{ r.netAmount > 0 ? `+${r.netAmount}` : r.netAmount }}
          </span>
        </li>
      </ul>
    </section>
  </section>
</template>

<style scoped>
.bacc-page {
  max-width: 1020px;
  margin: 0 auto;
  padding: 40px 0 32px;
}

.bacc-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 18px;
  margin-bottom: 20px;
}

.eyebrow {
  margin: 0 0 6px;
  font-size: 11px;
  letter-spacing: 0.16em;
  color: var(--gold);
  font-weight: 700;
}

h1 {
  margin: 0;
  font-size: 30px;
}

.lede {
  margin: 6px 0 0;
  color: var(--muted);
  font-size: 14px;
}

.head-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.wallet-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 14px;
  border-radius: 999px;
  background: var(--surface-raised);
  border: 1px solid var(--line-strong);
  font-size: 13px;
}

.wallet-pill img {
  width: 18px;
  height: 18px;
}

.wallet-pill b {
  color: var(--gold-hi);
}

.btn-login, .back {
  padding: 9px 16px;
  border-radius: 10px;
  border: 1px solid var(--line-strong);
  background: var(--surface);
  color: var(--text);
  text-decoration: none;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
}

.err-banner {
  margin: 0 0 16px;
  padding: 12px 16px;
  border-radius: 12px;
  background: rgba(255, 94, 168, 0.14);
  border: 1px solid rgba(255, 94, 168, 0.4);
  color: #ffc2dc;
  font-size: 14px;
}

.loading-box {
  padding: 48px;
  text-align: center;
  color: var(--muted);
  background: var(--surface);
  border-radius: var(--radius);
  border: 1px solid var(--line);
}

.table-shell {
  padding: 24px;
  border-radius: 20px;
  background:
    radial-gradient(640px 320px at 50% 35%, rgba(36, 102, 76, 0.42), rgba(17, 26, 32, 0.96)),
    var(--surface);
  border: 1px solid rgba(232, 189, 112, 0.28);
  box-shadow: 0 22px 48px rgba(0, 0, 0, 0.36);
}

.table-meta {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 12px;
  color: var(--muted);
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line);
}

.hands-grid {
  display: grid;
  grid-template-columns: 1fr 48px 1fr;
  gap: 14px;
  align-items: center;
  padding: 18px 0;
}

.vs-mid {
  text-align: center;
  font-weight: 800;
  color: var(--gold);
  letter-spacing: 0.08em;
}

.hand-box {
  padding: 16px;
  border-radius: 14px;
  background: rgba(8, 13, 18, 0.45);
  border: 1px solid var(--line);
}

.hand-box.won.player-box {
  border-color: rgba(124, 199, 255, 0.65);
  box-shadow: 0 0 0 1px rgba(124, 199, 255, 0.25);
}

.hand-box.won.banker-box {
  border-color: rgba(255, 94, 168, 0.65);
  box-shadow: 0 0 0 1px rgba(255, 94, 168, 0.25);
}

.hand-top {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.side-name {
  font-weight: 700;
  font-size: 14px;
}

.player-box .side-name {
  color: var(--ice);
}

.banker-box .side-name {
  color: #ff94c2;
}

.pair-pill {
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(232, 189, 112, 0.22);
  color: var(--gold-hi);
  font-size: 11px;
  font-weight: 700;
}

.pts-pill {
  margin-left: auto;
  padding: 3px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.09);
  font-size: 13px;
  font-weight: 700;
}

.cards-row {
  display: flex;
  gap: 10px;
  min-height: 104px;
  align-items: center;
}

.empty-slot {
  padding: 16px 20px;
  border-radius: 10px;
  border: 1px dashed var(--line-strong);
  color: var(--faint);
  font-size: 13px;
}

.card {
  position: relative;
  width: 72px;
  height: 104px;
  border-radius: 10px;
  background: #f8f6ef;
  color: #161d22;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 8px 9px;
  box-shadow: 0 8px 18px rgba(0, 0, 0, 0.35);
}

.card.red {
  color: #c7253e;
}

.card.third {
  border: 2px solid var(--gold);
}

.third-tag {
  position: absolute;
  top: 6px;
  right: 6px;
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--gold);
  color: var(--ink);
  font-size: 10px;
  font-weight: 800;
}

.card .rank {
  font-size: 19px;
  font-weight: 800;
  line-height: 1;
}

.card .suit {
  font-size: 26px;
  align-self: flex-end;
  line-height: 1;
}

.result-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 11px 16px;
  border-radius: 12px;
  margin-bottom: 16px;
  font-size: 14px;
  border: 1px solid var(--line-strong);
  background: rgba(0, 0, 0, 0.3);
}

.result-bar.player {
  border-color: rgba(124, 199, 255, 0.45);
  color: var(--ice);
}

.result-bar.banker {
  border-color: rgba(255, 94, 168, 0.45);
  color: #ffb2d3;
}

.result-bar.tie {
  border-color: rgba(130, 213, 170, 0.5);
  color: var(--mint);
}

.bet-mat {
  display: grid;
  gap: 10px;
}

.mat-top {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}

.mat-main {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 10px;
}

.spot {
  position: relative;
  padding: 16px 14px;
  border-radius: 14px;
  border: 1px solid var(--line-strong);
  background: rgba(17, 26, 32, 0.78);
  color: var(--text);
  cursor: pointer;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 4px;
  transition: border-color 0.15s ease, transform 0.1s ease;
}

.spot:hover {
  border-color: var(--gold);
}

.spot.active {
  border-color: var(--gold-hi);
  background: rgba(232, 189, 112, 0.12);
}

.spot.player .spot-name {
  color: var(--ice);
}

.spot.banker .spot-name {
  color: #ff94c2;
}

.spot.tie .spot-name {
  color: var(--mint);
}

.spot-name {
  font-size: 16px;
  font-weight: 800;
}

.spot-odds {
  font-size: 12px;
  color: var(--muted);
}

.chip-badge {
  position: absolute;
  top: 12px;
  right: 12px;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--gold);
  color: var(--ink);
  font-size: 12px;
  font-weight: 800;
}

.controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px solid var(--line);
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chip {
  min-width: 52px;
  height: 38px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid var(--line-strong);
  background: var(--surface-raised);
  color: var(--text);
  cursor: pointer;
  font-weight: 700;
}

.chip.active {
  background: var(--gold);
  color: var(--ink);
  border-color: var(--gold-hi);
}

.actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.btn-sub, .btn-deal {
  height: 40px;
  padding: 0 16px;
  border-radius: 10px;
  font-weight: 700;
  cursor: pointer;
}

.btn-sub {
  border: 1px solid var(--line-strong);
  background: var(--surface-raised);
  color: var(--text);
}

.btn-deal {
  border: none;
  background: linear-gradient(135deg, var(--gold-hi), var(--gold-deep));
  color: var(--ink);
}

.btn-sub:disabled, .btn-deal:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.fair-box {
  margin-top: 16px;
  padding: 12px 14px;
  border-radius: 12px;
  background: rgba(8, 13, 18, 0.55);
  border: 1px solid var(--line);
  font-size: 12px;
  color: var(--muted);
  display: grid;
  gap: 6px;
}

.fair-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.fair-row code {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  color: var(--text);
  word-break: break-all;
}

.btn-verify {
  padding: 3px 10px;
  border-radius: 6px;
  border: 1px solid var(--line-strong);
  background: var(--surface-raised);
  color: var(--gold-hi);
  cursor: pointer;
}

.verify-ok {
  margin: 2px 0 0;
  color: var(--mint);
}

.road-card, .hist-card {
  margin-top: 22px;
  padding: 20px;
  border-radius: 16px;
  background: var(--surface);
  border: 1px solid var(--line);
}

.road-head, .hist-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}

.road-head h2, .hist-head h2 {
  margin: 0;
  font-size: 17px;
}

.hist-head a {
  color: var(--gold);
  text-decoration: none;
  font-size: 13px;
}

.road-stats {
  display: flex;
  gap: 12px;
  font-size: 13px;
  font-weight: 700;
}

.rs-b { color: #ff94c2; }
.rs-p { color: var(--ice); }
.rs-t { color: var(--mint); }
.rs-pair { color: var(--gold); }

.empty-note {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
}

.roads-wrap {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
}

.road-label {
  margin: 0 0 8px;
  font-size: 12px;
  color: var(--muted);
}

.bead-plate {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.bead {
  position: relative;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 800;
  color: #fff;
}

.bead.banker { background: #c9376e; }
.bead.player { background: #2c7be5; }
.bead.tie { background: #2c9e6f; }

.dot-b, .dot-p {
  position: absolute;
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.dot-b {
  top: 0;
  left: 0;
  background: #ff94c2;
  border: 1px solid #0b1016;
}

.dot-p {
  bottom: 0;
  right: 0;
  background: var(--ice);
  border: 1px solid #0b1016;
}

.big-road {
  display: flex;
  gap: 5px;
  overflow-x: auto;
  padding-bottom: 4px;
}

.road-col {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.road-ring {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  border: 3px solid;
  display: grid;
  place-items: center;
  font-size: 10px;
  font-weight: 800;
}

.road-ring.banker { border-color: #ff6ca5; color: #ff6ca5; }
.road-ring.player { border-color: #6cb8ff; color: #6cb8ff; }

.hist-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 8px;
}

.hist-list li {
  display: grid;
  grid-template-columns: 110px 58px 1fr 78px;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--surface-raised);
  font-size: 13px;
}

.h-time {
  color: var(--muted);
}

.h-tag {
  text-align: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}

.h-tag.banker {
  background: rgba(255, 94, 168, 0.16);
  color: #ff9ec9;
}

.h-tag.player {
  background: rgba(124, 199, 255, 0.18);
  color: var(--ice);
}

.h-tag.tie {
  background: rgba(130, 213, 170, 0.18);
  color: var(--mint);
}

.h-delta {
  text-align: right;
  font-weight: 700;
}

.h-delta.plus { color: var(--mint); }
.h-delta.minus { color: #ff9ec9; }

@media (max-width: 720px) {
  .hands-grid {
    grid-template-columns: 1fr;
  }
  .vs-mid {
    display: none;
  }
  .roads-wrap {
    grid-template-columns: 1fr;
  }
  .mat-top {
    grid-template-columns: 1fr;
  }
  .hist-list li {
    grid-template-columns: 92px 52px 1fr;
  }
}
</style>
