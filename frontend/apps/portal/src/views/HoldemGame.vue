<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import coinIcon from '../assets/coin.png'

interface HoldemConfig {
  enabled: boolean
  comingSoon: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  anteOptions: number[]
  ruleSummary: string
}

interface HandView {
  handId: string
  status: 'PLAYING' | 'SETTLED' | string
  street: 'PREFLOP' | 'FLOP' | 'TURN' | 'RIVER' | 'SHOWDOWN' | string
  outcome: 'WIN' | 'LOSE' | 'SPLIT' | 'FOLD' | 'DEALER_FOLD' | null
  anteAmount: number
  playerInvested: number
  potAmount: number
  playerCards: string[]
  dealerCards: string[]
  communityCards: string[]
  playerHandRank: string | null
  playerHandLabel: string | null
  dealerHandRank: string | null
  dealerHandLabel: string | null
  playerBestFive: string[]
  dealerBestFive: string[]
  lastActionNote: string | null
  payoutAmount: number
  netAmount: number
  balanceAfter: number
  canCheck: boolean
  canBet1x: boolean
  canBet2x: boolean
  canFold: boolean
  seedCommit: string
  serverSeed: string | null
  createdAt: string | null
  settledAt: string | null
}

const STREETS = [
  { key: 'PREFLOP', label: '翻牌前' },
  { key: 'FLOP', label: '翻牌圈' },
  { key: 'TURN', label: '转牌圈' },
  { key: 'RIVER', label: '河牌圈' },
  { key: 'SHOWDOWN', label: '摊牌' }
]

const router = useRouter()

const config = ref<HoldemConfig | null>(null)
const hand = ref<HandView | null>(null)
const history = ref<HandView[]>([])
const selectedAnte = ref(20)
const loading = ref(true)
const acting = ref(false)
const error = ref('')
const verifyResult = ref('')

const loggedIn = computed(() => isLoggedIn())
const isPlaying = computed(() => hand.value?.status === 'PLAYING')

const bestHighlightSet = computed(() => {
  if (!hand.value) return new Set<string>()
  return new Set(hand.value.playerBestFive ?? [])
})

const dealerHighlightSet = computed(() => {
  if (!hand.value) return new Set<string>()
  return new Set(hand.value.dealerBestFive ?? [])
})

const boardSlots = computed<(string | null)[]>(() => {
  const cards = hand.value?.communityCards ?? []
  return [0, 1, 2, 3, 4].map((idx) => cards[idx] ?? null)
})

function parseCard(code: string | null): { back: boolean; suitSymbol: string; rank: string; red: boolean } {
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
    case 'WIN':
      return '摊牌胜出！收下全部底池'
    case 'DEALER_FOLD':
      return '庄家弃牌认负！直接收池'
    case 'SPLIT':
      return '牌型平分底池'
    case 'FOLD':
      return '已弃牌结束本手'
    case 'LOSE':
      return '庄家牌型更大'
    default:
      return ''
  }
}

function outcomeTag(outcome: string | null): string {
  switch (outcome) {
    case 'WIN':
      return '摊牌胜'
    case 'DEALER_FOLD':
      return '压制胜'
    case 'SPLIT':
      return '平池'
    case 'FOLD':
      return '弃牌'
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
  return `hd-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

async function loadInitial() {
  loading.value = true
  error.value = ''
  try {
    const cfg = await http<HoldemConfig>('/api/holdem/config')
    config.value = cfg
    if (cfg.anteOptions.length && !cfg.anteOptions.includes(selectedAnte.value)) {
      selectedAnte.value = cfg.anteOptions[0]
    }
    if (loggedIn.value) {
      const [activeHand, hist] = await Promise.all([
        http<HandView | null>('/api/holdem/active').catch(() => null),
        http<HandView[]>('/api/holdem/history?limit=15').catch(() => [])
      ])
      hand.value = activeHand
      history.value = hist
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载德州扑克配置失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function ensureAuth(): boolean {
  if (!loggedIn.value) {
    router.push({ name: 'login', query: { redirect: '/games/holdem' } })
    return false
  }
  return true
}

async function refreshHistory() {
  if (!loggedIn.value) return
  history.value = await http<HandView[]>('/api/holdem/history?limit=15').catch(() => history.value)
}

async function startHand() {
  if (!ensureAuth() || acting.value || isPlaying.value) return
  acting.value = true
  error.value = ''
  verifyResult.value = ''
  try {
    const res = await http<HandView>('/api/holdem/start', {
      method: 'POST',
      body: { anteAmount: selectedAnte.value, clientReqId: makeReqId() }
    })
    hand.value = res
    updateCoinBalance(res.balanceAfter)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '开局失败，请稍后重试'
  } finally {
    acting.value = false
  }
}

async function doCheck() {
  if (!ensureAuth() || acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
  verifyResult.value = ''
  try {
    const res = await http<HandView>(`/api/holdem/${hand.value.handId}/check`, { method: 'POST' })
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

async function doBet(multiplier: 1 | 2) {
  if (!ensureAuth() || acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
  verifyResult.value = ''
  try {
    const res = await http<HandView>(`/api/holdem/${hand.value.handId}/bet`, {
      method: 'POST',
      body: { multiplier }
    })
    hand.value = res
    updateCoinBalance(res.balanceAfter)
    if (res.status === 'SETTLED') {
      await refreshHistory()
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加注失败，请稍后重试'
  } finally {
    acting.value = false
  }
}

async function doFold() {
  if (!ensureAuth() || acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
  verifyResult.value = ''
  try {
    const res = await http<HandView>(`/api/holdem/${hand.value.handId}/fold`, { method: 'POST' })
    hand.value = res
    updateCoinBalance(res.balanceAfter)
    await refreshHistory()
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '弃牌失败，请稍后重试'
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
      ? '校验通过：SHA-256(ServerSeed) 与开局前承诺一致'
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
  <section class="hd-page">
    <header class="hd-head">
      <div>
        <p class="eyebrow">TEXAS HOLD'EM · HEADS-UP · 7 CHOOSE 5</p>
        <h1>德州扑克</h1>
        <p class="lede">{{ config?.ruleSummary || '经典单挑德州扑克，翻牌前至河牌四街决策，七选五比牌赢取底池。' }}</p>
      </div>
      <div class="head-right">
        <div v-if="loggedIn" class="wallet-pill">
          <img :src="coinIcon" alt="蛙币" />
          <span>余额 <b>{{ authState.user?.coin ?? 0 }}</b></span>
        </div>
        <button v-else class="btn-login" type="button" @click="ensureAuth">登录后入座</button>
        <router-link class="back" to="/">返回大厅</router-link>
      </div>
    </header>

    <p v-if="error" class="err-banner">{{ error }}</p>

    <div v-if="loading" class="loading-box">正在洗牌发筹码…</div>

    <div v-else class="poker-table">
      <!-- 街次与底池条 -->
      <div class="top-strip">
        <div class="streets">
          <span
            v-for="s in STREETS"
            :key="s.key"
            class="street-pill"
            :class="{ on: hand?.street === s.key }"
          >
            {{ s.label }}
          </span>
        </div>
        <div v-if="hand" class="pot-pill">
          底池 <b>{{ hand.potAmount }}</b> · 我的投入 {{ hand.playerInvested }}
        </div>
      </div>

      <!-- 庄家底牌 -->
      <div class="zone">
        <div class="zone-title">
          <span>庄家底牌</span>
          <span v-if="hand?.dealerHandLabel" class="rank-pill dealer">{{ hand.dealerHandLabel }}</span>
        </div>
        <div class="cards-row">
          <template v-if="hand">
            <div
              v-for="(c, idx) in hand.dealerCards"
              :key="`d-${idx}-${c}`"
              class="card"
              :class="{
                back: parseCard(c).back,
                red: parseCard(c).red,
                hi: dealerHighlightSet.has(c)
              }"
            >
              <template v-if="!parseCard(c).back">
                <span class="rank">{{ parseCard(c).rank }}</span>
                <span class="suit">{{ parseCard(c).suitSymbol }}</span>
              </template>
              <span v-else class="back-mark">♠♦</span>
            </div>
          </template>
          <div v-else class="empty-slot">等待发牌</div>
        </div>
      </div>

      <!-- 公共牌区 -->
      <div class="board-zone">
        <div class="zone-title">
          <span>公共牌（翻牌 · 转牌 · 河牌）</span>
        </div>
        <div class="board-row">
          <div v-for="(c, idx) in boardSlots" :key="`b-${idx}`" class="board-slot">
            <div
              v-if="c"
              class="card"
              :class="{ red: parseCard(c).red, hi: bestHighlightSet.has(c) }"
            >
              <span class="rank">{{ parseCard(c).rank }}</span>
              <span class="suit">{{ parseCard(c).suitSymbol }}</span>
            </div>
            <div v-else class="card-placeholder">
              {{ idx < 3 ? '翻牌' : idx === 3 ? '转牌' : '河牌' }}
            </div>
          </div>
        </div>
      </div>

      <!-- 动态提示 / 结果条 -->
      <div v-if="hand?.status === 'SETTLED'" class="outcome-bar" :class="hand.outcome?.toLowerCase()">
        <strong>{{ outcomeTitle(hand.outcome) }}</strong>
        <span>
          {{ hand.lastActionNote }} · 投入 {{ hand.playerInvested }} · 返还 {{ hand.payoutAmount }} ·
          <b>{{ hand.netAmount >= 0 ? `+${hand.netAmount}` : hand.netAmount }}</b>
        </span>
      </div>
      <div v-else-if="hand?.lastActionNote" class="note-bar">
        <span>{{ hand.lastActionNote }}</span>
      </div>

      <!-- 我的底牌 -->
      <div class="zone">
        <div class="zone-title">
          <span>我的底牌</span>
          <span v-if="hand?.playerHandLabel" class="rank-pill player">当前成牌：{{ hand.playerHandLabel }}</span>
        </div>
        <div class="cards-row">
          <template v-if="hand">
            <div
              v-for="(c, idx) in hand.playerCards"
              :key="`p-${idx}-${c}`"
              class="card"
              :class="{ red: parseCard(c).red, hi: bestHighlightSet.has(c) }"
            >
              <span class="rank">{{ parseCard(c).rank }}</span>
              <span class="suit">{{ parseCard(c).suitSymbol }}</span>
            </div>
          </template>
          <div v-else class="empty-slot">选择盲注后点击“发牌入池”</div>
        </div>
      </div>

      <!-- 决策控制栏 -->
      <div class="controls">
        <template v-if="isPlaying && hand">
          <button class="act check" type="button" :disabled="acting || !hand.canCheck" @click="doCheck">
            过牌 Check
          </button>
          <button class="act bet1" type="button" :disabled="acting || !hand.canBet1x" @click="doBet(1)">
            加注 +1x (+{{ hand.anteAmount }})
          </button>
          <button class="act bet2" type="button" :disabled="acting || !hand.canBet2x" @click="doBet(2)">
            重注 +2x (+{{ hand.anteAmount * 2 }})
          </button>
          <button class="act fold" type="button" :disabled="acting || !hand.canFold" @click="doFold">
            弃牌 Fold
          </button>
        </template>

        <template v-else>
          <div class="chips">
            <button
              v-for="ante in config?.anteOptions ?? [10, 20, 50, 100, 200, 500]"
              :key="ante"
              type="button"
              class="chip"
              :class="{ active: selectedAnte === ante }"
              @click="selectedAnte = ante"
            >
              {{ ante }}
            </button>
          </div>
          <button
            class="act deal"
            type="button"
            :disabled="acting || config?.enabled === false"
            @click="startHand"
          >
            {{ acting ? '发牌中…' : hand ? `再来一手（盲注 ${selectedAnte}）` : `发牌入池（盲注 ${selectedAnte}）` }}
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
        <h2>最近德州扑克战绩</h2>
        <router-link to="/history">查看全部战绩 →</router-link>
      </div>
      <p v-if="!history.length" class="hist-empty">暂无历史手牌，快入池体验第一手对决！</p>
      <ul v-else class="hist-list">
        <li v-for="item in history" :key="item.handId">
          <span class="h-time">{{ formatTime(item.createdAt) }}</span>
          <span class="h-tag" :class="item.outcome?.toLowerCase() ?? 'playing'">{{ outcomeTag(item.outcome) }}</span>
          <span class="h-info">
            {{ item.playerHandLabel || '未摊牌' }}
            <template v-if="item.dealerHandLabel"> vs 庄家 {{ item.dealerHandLabel }}</template>
            · 底池 {{ item.potAmount }} · 投入 {{ item.playerInvested }}
          </span>
          <span class="h-delta" :class="{ minus: item.netAmount < 0, plus: item.netAmount > 0 }">
            {{ item.netAmount > 0 ? `+${item.netAmount}` : item.netAmount }}
          </span>
        </li>
      </ul>
    </section>
  </section>
</template>

<style scoped>
.hd-page {
  max-width: 1020px;
  margin: 0 auto;
  padding: 40px 0 32px;
}

.hd-head {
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

.poker-table {
  padding: 24px;
  border-radius: 20px;
  background:
    radial-gradient(660px 340px at 50% 45%, rgba(36, 102, 76, 0.44), rgba(17, 26, 32, 0.96)),
    var(--surface);
  border: 1px solid rgba(232, 189, 112, 0.28);
  box-shadow: 0 22px 48px rgba(0, 0, 0, 0.36);
}

.top-strip {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line);
}

.streets {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.street-pill {
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 12px;
  color: var(--muted);
  background: rgba(255, 255, 255, 0.05);
}

.street-pill.on {
  background: var(--gold);
  color: var(--ink);
  font-weight: 700;
}

.pot-pill {
  padding: 5px 12px;
  border-radius: 999px;
  background: rgba(232, 189, 112, 0.14);
  border: 1px solid rgba(232, 189, 112, 0.36);
  font-size: 13px;
  color: var(--gold-hi);
}

.zone, .board-zone {
  padding: 14px 0;
}

.zone-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  font-size: 13px;
  font-weight: 600;
  color: var(--muted);
}

.rank-pill {
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}

.rank-pill.player {
  background: rgba(130, 213, 170, 0.18);
  color: var(--mint);
}

.rank-pill.dealer {
  background: rgba(255, 94, 168, 0.18);
  color: #ff9ec9;
}

.cards-row, .board-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  min-height: 106px;
  align-items: center;
}

.empty-slot {
  padding: 16px 22px;
  border-radius: 12px;
  border: 1px dashed var(--line-strong);
  color: var(--faint);
  font-size: 13px;
}

.card {
  width: 74px;
  height: 106px;
  border-radius: 11px;
  background: #f8f6ef;
  color: #161d22;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 8px 9px;
  box-shadow: 0 10px 20px rgba(0, 0, 0, 0.34);
  border: 2px solid transparent;
  user-select: none;
}

.card.red {
  color: #c7253e;
}

.card.hi {
  border-color: var(--gold);
  box-shadow: 0 0 0 2px rgba(232, 189, 112, 0.35), 0 10px 20px rgba(0, 0, 0, 0.34);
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

.card-placeholder {
  width: 74px;
  height: 106px;
  border-radius: 11px;
  border: 1px dashed var(--line-strong);
  display: grid;
  place-items: center;
  color: var(--faint);
  font-size: 12px;
}

.outcome-bar, .note-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 11px 16px;
  border-radius: 12px;
  font-size: 14px;
  background: rgba(0, 0, 0, 0.28);
  border: 1px solid var(--line-strong);
}

.outcome-bar.win, .outcome-bar.dealer_fold {
  background: rgba(130, 213, 170, 0.16);
  border-color: rgba(130, 213, 170, 0.45);
  color: var(--mint);
}

.outcome-bar.split {
  background: rgba(232, 189, 112, 0.14);
  border-color: rgba(232, 189, 112, 0.42);
  color: var(--gold-hi);
}

.outcome-bar.lose, .outcome-bar.fold {
  background: rgba(255, 94, 168, 0.13);
  border-color: rgba(255, 94, 168, 0.36);
  color: #ffadc9;
}

.controls {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding-top: 14px;
  border-top: 1px solid var(--line);
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chip {
  min-width: 54px;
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

.act {
  height: 40px;
  padding: 0 18px;
  border-radius: 10px;
  border: none;
  font-weight: 700;
  cursor: pointer;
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

.act.check {
  background: var(--mint);
  color: #0e2418;
}

.act.bet1 {
  background: var(--gold);
  color: var(--ink);
}

.act.bet2 {
  background: var(--ice);
  color: #092033;
}

.act.fold {
  margin-left: auto;
  background: rgba(255, 94, 168, 0.18);
  border: 1px solid rgba(255, 94, 168, 0.45);
  color: #ffb4d3;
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

.hist-card {
  margin-top: 22px;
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
  grid-template-columns: 110px 66px 1fr 78px;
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
  background: rgba(255, 255, 255, 0.08);
}

.h-tag.win, .h-tag.dealer_fold {
  background: rgba(130, 213, 170, 0.18);
  color: var(--mint);
}

.h-tag.split {
  background: rgba(232, 189, 112, 0.18);
  color: var(--gold-hi);
}

.h-tag.lose, .h-tag.fold {
  background: rgba(255, 94, 168, 0.16);
  color: #ff9ec9;
}

.h-delta {
  text-align: right;
  font-weight: 700;
}

.h-delta.plus { color: var(--mint); }
.h-delta.minus { color: #ff9ec9; }

@media (max-width: 640px) {
  .act.deal, .act.fold {
    margin-left: 0;
    width: 100%;
  }
  .hist-list li {
    grid-template-columns: 92px 62px 1fr;
  }
}
</style>
