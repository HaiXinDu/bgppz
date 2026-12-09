<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import coinIcon from '../assets/coin.png'

interface BlackjackConfig {
  enabled: boolean
  comingSoon: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  chipOptions: number[]
  ruleSummary: string
}

interface HandView {
  handId: string
  status: 'PLAYING' | 'SETTLED' | string
  betAmount: number
  doubled: boolean
  playerCards: string[]
  playerTotal: number
  playerSoft: boolean
  dealerCards: string[]
  dealerTotal: number
  outcome: 'BLACKJACK' | 'WIN' | 'PUSH' | 'LOSE' | 'BUST' | null
  payoutAmount: number
  netAmount: number
  balanceAfter: number
  canHit: boolean
  canStand: boolean
  canDouble: boolean
  seedCommit: string
  serverSeed: string | null
  createdAt: string | null
  settledAt: string | null
}

const router = useRouter()

const config = ref<BlackjackConfig | null>(null)
const hand = ref<HandView | null>(null)
const history = ref<HandView[]>([])
const selectedBet = ref(20)
const loading = ref(true)
const acting = ref(false)
const error = ref('')
const verifyResult = ref('')

const loggedIn = computed(() => isLoggedIn())
const isPlaying = computed(() => hand.value?.status === 'PLAYING')

function parseCard(code: string): { back: boolean; suitSymbol: string; rank: string; red: boolean } {
  if (!code || code === 'BACK') {
    return { back: true, suitSymbol: '', rank: '', red: false }
  }
  const suit = code.charAt(0)
  const rank = code.slice(1)
  const suitMap: Record<string, { symbol: string; red: boolean }> = {
    S: { symbol: '♠', red: false },
    H: { symbol: '♥', red: true },
    D: { symbol: '♦', red: true },
    C: { symbol: '♣', red: false }
  }
  const meta = suitMap[suit] ?? { symbol: '♠', red: false }
  return { back: false, suitSymbol: meta.symbol, rank, red: meta.red }
}

function outcomeTitle(outcome: string | null): string {
  switch (outcome) {
    case 'BLACKJACK':
      return 'BlackJack 天胡！3:2 派奖'
    case 'WIN':
      return '闲家获胜！'
    case 'PUSH':
      return '和局退还本金'
    case 'BUST':
      return '爆牌超过 21 点'
    case 'LOSE':
      return '庄家点数胜出'
    default:
      return ''
  }
}

function outcomeTag(outcome: string | null): string {
  switch (outcome) {
    case 'BLACKJACK':
      return '天胡'
    case 'WIN':
      return '胜'
    case 'PUSH':
      return '和'
    case 'BUST':
      return '爆'
    case 'LOSE':
      return '负'
    default:
      return '进行中'
  }
}

function makeReqId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID()
  }
  return `bj-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

async function loadInitial() {
  loading.value = true
  error.value = ''
  try {
    const cfg = await http<BlackjackConfig>('/api/blackjack/config')
    config.value = cfg
    if (cfg.chipOptions.length && !cfg.chipOptions.includes(selectedBet.value)) {
      selectedBet.value = cfg.chipOptions[0]
    }
    if (loggedIn.value) {
      const [activeHand, hist] = await Promise.all([
        http<HandView | null>('/api/blackjack/active').catch(() => null),
        http<HandView[]>('/api/blackjack/history?limit=15').catch(() => [])
      ])
      hand.value = activeHand
      history.value = hist
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载 21 点配置失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function ensureAuth(): boolean {
  if (!loggedIn.value) {
    router.push({ name: 'login', query: { redirect: '/games/blackjack' } })
    return false
  }
  return true
}

async function refreshHistory() {
  if (!loggedIn.value) return
  history.value = await http<HandView[]>('/api/blackjack/history?limit=15').catch(() => history.value)
}

async function dealHand(betOverride?: number) {
  if (!ensureAuth() || acting.value || isPlaying.value) return
  const bet = betOverride ?? selectedBet.value
  acting.value = true
  error.value = ''
  verifyResult.value = ''
  try {
    const res = await http<HandView>('/api/blackjack/start', {
      method: 'POST',
      body: { betAmount: bet, clientReqId: makeReqId() }
    })
    hand.value = res
    updateCoinBalance(res.balanceAfter)
    if (res.status === 'SETTLED') {
      await refreshHistory()
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '开局失败，请稍后重试'
  } finally {
    acting.value = false
  }
}

async function doAction(action: 'hit' | 'stand' | 'double') {
  if (!ensureAuth() || acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
  verifyResult.value = ''
  try {
    const res = await http<HandView>(`/api/blackjack/${hand.value.handId}/${action}`, {
      method: 'POST'
    })
    hand.value = res
    updateCoinBalance(res.balanceAfter)
    if (res.status === 'SETTLED') {
      await refreshHistory()
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '操作失败，请稍后重试'
  } finally {
    acting.value = false
  }
}

async function verifySeed() {
  if (!hand.value?.serverSeed || !hand.value.seedCommit) return
  try {
    const buf = new TextEncoder().encode(hand.value.serverSeed)
    const digest = await crypto.subtle.digest('SHA-256', buf)
    const hex = Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
    verifyResult.value = hex === hand.value.seedCommit
      ? '校验通过：SHA-256(ServerSeed) 与开局前承诺完全一致'
      : '校验不一致！'
  } catch {
    verifyResult.value = '当前浏览器环境不支持 WebCrypto SHA-256'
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
  <section class="bj-page">
    <header class="bj-head">
      <div>
        <p class="eyebrow">BLACKJACK · SINGLE DECK · S17</p>
        <h1>经典 21 点</h1>
        <p class="lede">{{ config?.ruleSummary || '单副 52 张牌（S17 规则），BlackJack 3:2 赔付，支持要牌 / 停牌 / 双倍。' }}</p>
      </div>
      <div class="head-right">
        <div v-if="loggedIn" class="wallet-pill">
          <img :src="coinIcon" alt="蛙币" />
          <span>余额 <b>{{ authState.user?.coin ?? 0 }}</b></span>
        </div>
        <button v-else class="btn-login" type="button" @click="ensureAuth">登录后开局</button>
        <router-link class="back" to="/">返回大厅</router-link>
      </div>
    </header>

    <p v-if="error" class="err-banner">{{ error }}</p>

    <div v-if="loading" class="loading-box">正在布置牌桌…</div>

    <div v-else class="table-felt">
      <div class="table-meta">
        <span>限额 {{ config?.minBet ?? 10 }} ~ {{ config?.maxBet ?? 500 }} 蛙币</span>
        <span>庄家规则：软/硬 17 停牌</span>
        <span>单局封顶 {{ config?.maxPayout ?? 100000 }}</span>
      </div>

      <!-- 庄家区域 -->
      <div class="zone dealer-zone">
        <div class="zone-title">
          <span>庄家手牌</span>
          <span v-if="hand" class="pts-badge">
            {{ isPlaying ? `明牌 ${hand.dealerTotal} 点` : `共 ${hand.dealerTotal} 点` }}
          </span>
        </div>
        <div class="cards-row">
          <template v-if="hand">
            <div
              v-for="(c, idx) in hand.dealerCards"
              :key="`d-${idx}-${c}`"
              class="card"
              :class="{ back: parseCard(c).back, red: parseCard(c).red }"
            >
              <template v-if="!parseCard(c).back">
                <span class="rank">{{ parseCard(c).rank }}</span>
                <span class="suit">{{ parseCard(c).suitSymbol }}</span>
              </template>
              <span v-else class="back-mark">♠♥</span>
            </div>
          </template>
          <div v-else class="empty-slot">等待发牌</div>
        </div>
      </div>

      <!-- 中央结果条 -->
      <div v-if="hand?.status === 'SETTLED'" class="outcome-bar" :class="hand.outcome?.toLowerCase()">
        <strong>{{ outcomeTitle(hand.outcome) }}</strong>
        <span>
          投入 {{ hand.betAmount }} 蛙币 · 返还 {{ hand.payoutAmount }} ·
          <b>{{ hand.netAmount >= 0 ? `+${hand.netAmount}` : hand.netAmount }}</b>
        </span>
      </div>
      <div v-else-if="isPlaying" class="playing-bar">
        <span>当前押注 <b>{{ hand?.betAmount }}</b> 蛙币{{ hand?.doubled ? '（已双倍）' : '' }}</span>
        <span>请选择要牌、停牌或双倍下注</span>
      </div>

      <!-- 闲家区域 -->
      <div class="zone player-zone">
        <div class="zone-title">
          <span>我的手牌</span>
          <span v-if="hand" class="pts-badge" :class="{ bust: hand.playerTotal > 21, bj: hand.outcome === 'BLACKJACK' }">
            {{ hand.playerTotal }} 点{{ hand.playerSoft ? '（软）' : '' }}
          </span>
        </div>
        <div class="cards-row">
          <template v-if="hand">
            <div
              v-for="(c, idx) in hand.playerCards"
              :key="`p-${idx}-${c}`"
              class="card"
              :class="{ red: parseCard(c).red }"
            >
              <span class="rank">{{ parseCard(c).rank }}</span>
              <span class="suit">{{ parseCard(c).suitSymbol }}</span>
            </div>
          </template>
          <div v-else class="empty-slot">选择下方筹码开始发牌</div>
        </div>
      </div>

      <!-- 操作面板 -->
      <div class="controls">
        <template v-if="isPlaying && hand">
          <button class="act hit" type="button" :disabled="acting || !hand.canHit" @click="doAction('hit')">
            要牌 Hit
          </button>
          <button class="act stand" type="button" :disabled="acting || !hand.canStand" @click="doAction('stand')">
            停牌 Stand
          </button>
          <button
            class="act dbl"
            type="button"
            :disabled="acting || !hand.canDouble"
            :title="hand.canDouble ? '加倍当前下注并只摸一张牌' : '仅首轮两张且余额足够时可双倍'"
            @click="doAction('double')"
          >
            双倍 Double (+{{ hand.betAmount }})
          </button>
        </template>

        <template v-else>
          <div class="chips">
            <button
              v-for="chip in config?.chipOptions ?? [10, 20, 50, 100, 200, 500]"
              :key="chip"
              type="button"
              class="chip"
              :class="{ active: selectedBet === chip }"
              @click="selectedBet = chip"
            >
              {{ chip }}
            </button>
          </div>
          <button
            class="act deal"
            type="button"
            :disabled="acting || config?.enabled === false"
            @click="dealHand()"
          >
            {{ acting ? '发牌中…' : hand ? `再来一局（押 ${selectedBet}）` : `发牌开局（押 ${selectedBet}）` }}
          </button>
        </template>
      </div>

      <!-- 公平性校验 -->
      <div v-if="hand" class="fair-box">
        <div class="fair-row">
          <span>种子承诺 (SHA-256)：</span>
          <code>{{ hand.seedCommit }}</code>
        </div>
        <div v-if="hand.serverSeed" class="fair-row">
          <span>明文种子 (ServerSeed)：</span>
          <code>{{ hand.serverSeed }}</code>
          <button class="btn-verify" type="button" @click="verifySeed">本地验算</button>
        </div>
        <p v-if="verifyResult" class="verify-ok">{{ verifyResult }}</p>
      </div>
    </div>

    <!-- 最近牌局 -->
    <section v-if="loggedIn" class="hist-card">
      <div class="hist-head">
        <h2>最近 21 点牌局</h2>
        <router-link to="/history">查看全部战绩 →</router-link>
      </div>
      <p v-if="!history.length" class="hist-empty">暂无已玩牌局，点击上方“发牌开局”体验一把！</p>
      <ul v-else class="hist-list">
        <li v-for="item in history" :key="item.handId">
          <span class="h-time">{{ formatTime(item.createdAt) }}</span>
          <span class="h-tag" :class="item.outcome?.toLowerCase() ?? 'playing'">{{ outcomeTag(item.outcome) }}</span>
          <span class="h-cards">
            我方 {{ item.playerTotal }} 点 ({{ item.playerCards.length }}张) vs 庄家 {{ item.status === 'PLAYING' ? '?' : item.dealerTotal }} 点
            {{ item.doubled ? '· 双倍' : '' }}
          </span>
          <span class="h-bet">押 {{ item.betAmount }}</span>
          <span class="h-delta" :class="{ minus: item.netAmount < 0, plus: item.netAmount > 0 }">
            {{ item.netAmount > 0 ? `+${item.netAmount}` : item.netAmount }}
          </span>
        </li>
      </ul>
    </section>
  </section>
</template>

<style scoped>
.bj-page {
  max-width: 980px;
  margin: 0 auto;
  padding: 40px 0 28px;
}

.bj-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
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

.table-felt {
  padding: 24px;
  border-radius: 20px;
  background:
    radial-gradient(620px 320px at 50% 42%, rgba(36, 102, 76, 0.42), rgba(17, 26, 32, 0.96)),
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

.zone {
  padding: 18px 0;
}

.zone-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--muted);
}

.pts-badge {
  padding: 3px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.08);
  color: var(--text);
  font-size: 13px;
}

.pts-badge.bust {
  background: rgba(255, 94, 168, 0.2);
  color: #ff9dc9;
}

.pts-badge.bj {
  background: rgba(232, 189, 112, 0.25);
  color: var(--gold-hi);
}

.cards-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  min-height: 112px;
  align-items: center;
}

.empty-slot {
  padding: 18px 24px;
  border-radius: 12px;
  border: 1px dashed var(--line-strong);
  color: var(--faint);
  font-size: 13px;
}

.card {
  width: 78px;
  height: 112px;
  border-radius: 12px;
  background: #f8f6ef;
  color: #161d22;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 9px 10px;
  box-shadow: 0 10px 20px rgba(0, 0, 0, 0.35);
  border: 1px solid rgba(0, 0, 0, 0.12);
  user-select: none;
}

.card.red {
  color: #c7253e;
}

.card .rank {
  font-size: 20px;
  font-weight: 800;
  line-height: 1;
}

.card .suit {
  font-size: 28px;
  align-self: flex-end;
  line-height: 1;
}

.card.back {
  background:
    repeating-linear-gradient(45deg, rgba(232, 189, 112, 0.14) 0 6px, transparent 6px 12px),
    linear-gradient(155deg, #1b503c, #0f2c22);
  border: 2px solid rgba(232, 189, 112, 0.55);
  align-items: center;
  justify-content: center;
}

.back-mark {
  color: var(--gold);
  font-size: 20px;
  letter-spacing: 2px;
}

.outcome-bar, .playing-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px 16px;
  border-radius: 12px;
  font-size: 14px;
  background: rgba(0, 0, 0, 0.28);
  border: 1px solid var(--line-strong);
}

.outcome-bar.blackjack, .outcome-bar.win {
  background: rgba(130, 213, 170, 0.15);
  border-color: rgba(130, 213, 170, 0.45);
  color: var(--mint);
}

.outcome-bar.push {
  background: rgba(232, 189, 112, 0.14);
  border-color: rgba(232, 189, 112, 0.42);
  color: var(--gold-hi);
}

.outcome-bar.bust, .outcome-bar.lose {
  background: rgba(255, 94, 168, 0.12);
  border-color: rgba(255, 94, 168, 0.36);
  color: #ffadc9;
}

.controls {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid var(--line);
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chip {
  min-width: 56px;
  height: 40px;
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

.act {
  height: 42px;
  padding: 0 20px;
  border-radius: 11px;
  border: none;
  font-weight: 700;
  cursor: pointer;
  transition: transform 0.1s ease, opacity 0.15s ease;
}

.act:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.act.deal {
  margin-left: auto;
  background: linear-gradient(135deg, var(--gold-hi), var(--gold-deep));
  color: var(--ink);
}

.act.hit {
  background: var(--mint);
  color: #0e2418;
}

.act.stand {
  background: var(--gold);
  color: var(--ink);
}

.act.dbl {
  background: var(--ice);
  color: #092033;
}

.fair-box {
  margin-top: 18px;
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

.hist-card {
  margin-top: 24px;
  padding: 20px;
  border-radius: 16px;
  background: var(--surface);
  border: 1px solid var(--line);
}

.hist-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.hist-head h2 {
  margin: 0;
  font-size: 17px;
}

.hist-head a {
  color: var(--gold);
  text-decoration: none;
  font-size: 13px;
}

.hist-empty {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
}

.hist-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 8px;
}

.hist-list li {
  display: grid;
  grid-template-columns: 110px 58px 1fr 78px 72px;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--surface-raised);
  font-size: 13px;
}

.h-time, .h-bet {
  color: var(--muted);
}

.h-tag {
  text-align: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
  background: rgba(255, 255, 255, 0.08);
}

.h-tag.blackjack, .h-tag.win {
  background: rgba(130, 213, 170, 0.18);
  color: var(--mint);
}

.h-tag.push {
  background: rgba(232, 189, 112, 0.18);
  color: var(--gold-hi);
}

.h-tag.bust, .h-tag.lose {
  background: rgba(255, 94, 168, 0.16);
  color: #ff9ec9;
}

.h-delta {
  text-align: right;
  font-weight: 700;
}

.h-delta.plus {
  color: var(--mint);
}

.h-delta.minus {
  color: #ff9ec9;
}

@media (max-width: 640px) {
  .hist-list li {
    grid-template-columns: 92px 52px 1fr;
  }
  .act.deal {
    margin-left: 0;
    width: 100%;
  }
}
</style>
