<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  WzBadge,
  WzButton,
  WzCard,
  WzChipSelector,
  WzEmpty,
  WzFairVerifier,
  WzIcon,
  WzPlayingCard,
  createClientReqId
} from '@wz/ui'
import GameShell from '../components/GameShell.vue'
import { isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ensureGameAuth, formatShortTime, syncGameBalance } from '../lib/gameAuth'
import { ApiError, http } from '../lib/http'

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
  ruleSummary?: string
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

const HAND_RANKINGS = [
  { name: '皇家同花顺', desc: '同花色的 10-J-Q-K-A' },
  { name: '同花顺', desc: '同花色的五张连续点数' },
  { name: '四条', desc: '四张同点数 + 任意一张' },
  { name: '葫芦', desc: '三条 + 一对' },
  { name: '同花', desc: '同一花色五张牌' },
  { name: '顺子', desc: '五张连续点数（花色不限）' },
  { name: '三条', desc: '三张同点数 + 两张散牌' },
  { name: '两对 / 一对 / 高牌', desc: '按最大对子或单张点数依次比较' }
]

const router = useRouter()
const config = ref<HoldemConfig | null>(null)
const hand = ref<HandView | null>(null)
const history = ref<HandView[]>([])
const selectedAnte = ref(20)
const loading = ref(true)
const acting = ref(false)
const error = ref('')

const loggedIn = computed(() => isLoggedIn())
const isPlaying = computed(() => hand.value?.status === 'PLAYING')

const playerHighlightSet = computed(() => {
  if (!hand.value) return new Set<string>()
  if (hand.value.status === 'SETTLED' && hand.value.outcome === 'LOSE') {
    return new Set<string>()
  }
  return new Set(hand.value.playerBestFive ?? [])
})

const dealerHighlightSet = computed(() => {
  if (!hand.value || hand.value.status !== 'SETTLED' || hand.value.outcome !== 'LOSE') {
    return new Set<string>()
  }
  return new Set(hand.value.dealerBestFive ?? [])
})

const boardHighlightSet = computed(() => {
  if (!hand.value) return new Set<string>()
  if (hand.value.status === 'SETTLED' && hand.value.outcome === 'LOSE') {
    return dealerHighlightSet.value
  }
  return playerHighlightSet.value
})

const boardHighlightTone = computed<'gold' | 'win'>(() => {
  if (hand.value?.outcome === 'WIN') return 'win'
  return 'gold'
})

const boardSlots = computed<(string | null)[]>(() => {
  const cards = hand.value?.communityCards ?? []
  return [0, 1, 2, 3, 4].map((idx) => cards[idx] ?? null)
})

function outcomeTitle(outcome: string | null): string {
  switch (outcome) {
    case 'WIN': return '摊牌胜出！'
    case 'DEALER_FOLD': return '庄家弃牌认负！'
    case 'SPLIT': return '牌型平分底池'
    case 'FOLD': return '已弃牌结束本手'
    case 'LOSE': return '庄家牌型更大'
    default: return ''
  }
}

function outcomeTag(outcome: string | null): string {
  switch (outcome) {
    case 'WIN': return '摊牌胜'
    case 'DEALER_FOLD': return '压制胜'
    case 'SPLIT': return '平池'
    case 'FOLD': return '弃牌'
    case 'LOSE': return '负'
    default: return '进行中'
  }
}

async function loadInitial() {
  loading.value = true
  error.value = ''
  try {
    const [cfg, , activeHand, hist] = await Promise.all([
      http<HoldemConfig>('/api/holdem/config'),
      loggedIn.value ? syncGameBalance() : Promise.resolve(),
      loggedIn.value ? http<HandView | null>('/api/holdem/active').catch(() => null) : Promise.resolve(null),
      loggedIn.value ? http<HandView[]>('/api/holdem/history?limit=15').catch(() => []) : Promise.resolve<HandView[]>([])
    ])
    config.value = cfg
    if (cfg.anteOptions.length && !cfg.anteOptions.includes(selectedAnte.value)) {
      selectedAnte.value = cfg.anteOptions[0]
    }
    if (loggedIn.value) {
      hand.value = activeHand
      history.value = hist
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载德州扑克配置失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function refreshHistory() {
  if (!loggedIn.value) return
  history.value = await http<HandView[]>('/api/holdem/history?limit=15').catch(() => history.value)
}

async function startHand() {
  if (!ensureGameAuth(router)) return
  if (acting.value || isPlaying.value || !config.value?.enabled) return
  acting.value = true
  error.value = ''
  try {
    const res = await http<HandView>('/api/holdem/start', {
      body: { anteAmount: selectedAnte.value, clientReqId: createClientReqId('hd') }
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

async function doCheck() {
  if (!ensureGameAuth(router)) return
  if (acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
  try {
    const res = await http<HandView>(`/api/holdem/${hand.value.handId}/check`, { method: 'POST' })
    hand.value = res
    updateCoinBalance(res.balanceAfter)
    if (res.status === 'SETTLED') await refreshHistory()
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '操作失败，请稍后重试'
  } finally {
    acting.value = false
  }
}

async function doBet(multiplier: 1 | 2) {
  if (!ensureGameAuth(router)) return
  if (acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
  try {
    const res = await http<HandView>(`/api/holdem/${hand.value.handId}/bet`, {
      body: { multiplier }
    })
    hand.value = res
    updateCoinBalance(res.balanceAfter)
    if (res.status === 'SETTLED') await refreshHistory()
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加注失败，请稍后重试'
  } finally {
    acting.value = false
  }
}

async function doFold() {
  if (!ensureGameAuth(router)) return
  if (acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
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

onMounted(loadInitial)
</script>

<template>
  <GameShell
    title="德州扑克"
    :subtitle="hand?.ruleSummary || config?.ruleSummary || '经典单挑德州扑克 · 四街决策 · 七选五自动判定最佳牌型'"
    icon="holdem"
    :enabled="config?.enabled ?? true"
    :coming-soon="config?.comingSoon ?? false"
    :error="error"
    max-width="920px"
    history-title="近期战绩"
    rules-title="牌型大小速查"
  >
    <div v-if="loading" class="loading-box">正在洗牌发筹码…</div>

    <div v-else class="holdem-stage">
      <div class="poker-rail">
        <div class="poker-arena">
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
            <div v-if="hand" class="pot-medallion tabular">
              <WzIcon name="coin" :size="14" />
              <span>底池 <strong>{{ hand.potAmount }}</strong></span>
              <em>我已投 {{ hand.playerInvested }}</em>
            </div>
          </div>

          <div class="seat-area dealer">
            <div class="zone-head">
              <span>庄家底牌 · DEALER</span>
              <WzBadge v-if="hand?.dealerHandLabel" tone="gold">{{ hand.dealerHandLabel }}</WzBadge>
            </div>
            <div class="cards-row">
              <template v-if="hand">
                <WzPlayingCard
                  v-for="(c, idx) in hand.dealerCards"
                  :key="`d-${idx}-${c}`"
                  :code="c"
                  size="md"
                  :highlight="dealerHighlightSet.has(c)"
                  highlight-tone="gold"
                  :style="{ animationDelay: `${idx * 90}ms` }"
                />
              </template>
              <div v-else class="empty-slot">等待开局</div>
            </div>
          </div>

          <!-- 公共牌直接嵌入桌面 -->
          <div class="board-stage">
            <div class="board-label">
              <span>COMMUNITY BOARD</span>
              <small>翻牌 3 · 转牌 1 · 河牌 1</small>
            </div>
            <div class="board-row">
              <div v-for="(c, idx) in boardSlots" :key="`b-${idx}`" class="board-slot">
                <WzPlayingCard
                  v-if="c"
                  :code="c"
                  size="md"
                  :highlight="boardHighlightSet.has(c)"
                  :highlight-tone="boardHighlightTone"
                  :style="{ animationDelay: `${idx * 80}ms` }"
                />
                <div v-else class="card-placeholder">
                  {{ idx < 3 ? '翻牌' : idx === 3 ? '转牌' : '河牌' }}
                </div>
              </div>
            </div>
          </div>

          <div
            v-if="hand?.status === 'SETTLED'"
            class="outcome-bar"
            :class="[hand.netAmount > 0 ? 'win' : hand.netAmount < 0 ? 'loss' : 'push', { burst: hand.netAmount > 0 }]"
          >
            <strong>{{ outcomeTitle(hand.outcome) }}</strong>
            <span v-if="hand.outcome === 'WIN' || hand.outcome === 'DEALER_FOLD'" class="tabular">
              底池 {{ hand.potAmount }} −
              <template v-if="hand.payoutAmount === config?.maxPayout">抽水及封顶扣减</template>
              <template v-else>抽水</template>
              {{ hand.potAmount - hand.payoutAmount }} = 返还 {{ hand.payoutAmount }}
            </span>
            <span class="tabular">
              投入 {{ hand.playerInvested }} · 返还 {{ hand.payoutAmount }} ·
              <b>{{ hand.netAmount >= 0 ? `+${hand.netAmount}` : hand.netAmount }}</b>
            </span>
          </div>
          <div v-else-if="hand?.lastActionNote" class="outcome-bar playing">
            <span>{{ hand.lastActionNote }}</span>
          </div>

          <div class="seat-area hero">
            <div class="zone-head">
              <span>我的底牌 · HERO</span>
              <WzBadge v-if="hand?.playerHandLabel" tone="win">{{ hand.playerHandLabel }}</WzBadge>
            </div>
            <div class="cards-row hero-fan">
              <template v-if="hand">
                <div
                  v-for="(c, idx) in hand.playerCards"
                  :key="`p-${idx}-${c}`"
                  class="hero-card-tilt"
                  :class="idx === 0 ? 'tilt-l' : 'tilt-r'"
                >
                  <WzPlayingCard
                    :code="c"
                    size="md"
                    :highlight="playerHighlightSet.has(c)"
                    :highlight-tone="boardHighlightTone"
                    :style="{ animationDelay: `${idx * 100}ms` }"
                  />
                </div>
              </template>
              <div v-else class="empty-slot">选择前注开始一局</div>
            </div>
          </div>

          <div class="controls">
            <div v-if="isPlaying && hand" class="act-row">
              <WzButton variant="secondary" size="lg" :disabled="acting || !hand.canCheck" @click="doCheck">
                过牌 Check
              </WzButton>
              <WzButton variant="emerald" size="lg" :disabled="acting || !hand.canBet1x" @click="doBet(1)">
                加注 +1x ({{ hand.anteAmount }})
              </WzButton>
              <WzButton variant="primary" size="lg" :disabled="acting || !hand.canBet2x" @click="doBet(2)">
                重注 +2x ({{ hand.anteAmount * 2 }})
              </WzButton>
              <WzButton variant="danger" size="lg" :disabled="acting || !hand.canFold" @click="doFold">
                弃牌 Fold
              </WzButton>
            </div>

            <template v-else>
              <WzChipSelector
                v-model="selectedAnte"
                :options="config?.anteOptions ?? [10, 20, 50, 100, 200, 500]"
                chip-style
                label="前注 Ante"
                :disabled="acting"
              />
              <WzButton
                variant="primary"
                size="lg"
                block
                :loading="acting"
                :disabled="!config?.enabled"
                @click="startHand"
              >
                {{ hand?.status === 'SETTLED' ? `再来一手 · 前注 ${selectedAnte} 蛙币` : `发牌入池 · 前注 ${selectedAnte} 蛙币` }}
              </WzButton>
            </template>
          </div>
        </div>
      </div>

      <WzCard v-if="hand?.status === 'SETTLED'" variant="subtle">
        <WzFairVerifier
          encoding="utf8"
          :seed-commit="hand.seedCommit"
          :server-seed="hand.serverSeed"
          title="本手牌堆 SHA-256 验算"
        />
      </WzCard>
    </div>

    <template #history>
      <div v-if="history.length" class="hist-list">
        <div v-for="item in history" :key="item.handId" class="hist-row">
          <div class="hist-left">
            <WzBadge :tone="item.netAmount > 0 ? 'win' : item.netAmount < 0 ? 'loss' : 'neutral'">
              {{ outcomeTag(item.outcome) }}
            </WzBadge>
            <div>
              <span class="hist-pts">{{ item.playerHandLabel || '未摊牌' }}</span>
              <small class="tabular">底池 {{ item.potAmount }} · 投入 {{ item.playerInvested }} · {{ formatShortTime(item.createdAt) }}</small>
            </div>
          </div>
          <strong class="hist-delta tabular" :class="{ win: item.netAmount > 0, loss: item.netAmount < 0 }">
            {{ item.netAmount > 0 ? '+' : '' }}{{ item.netAmount }}
          </strong>
        </div>
      </div>
      <WzEmpty v-else icon="holdem" title="暂无德州扑克记录" />
    </template>

    <template #rules>
      <div class="rank-guide">
        <p class="rank-intro">从大到小排列（2 张底牌 + 5 张公共牌选出最佳 5 张）：</p>
        <div v-for="(item, idx) in HAND_RANKINGS" :key="item.name" class="rank-row">
          <span class="rank-idx tabular">{{ idx + 1 }}</span>
          <div>
            <strong>{{ item.name }}</strong>
            <small>{{ item.desc }}</small>
          </div>
        </div>
      </div>
    </template>
  </GameShell>
</template>

<style scoped>
.loading-box {
  padding: 80px 20px;
  text-align: center;
  color: var(--text-muted);
}

.holdem-stage {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.poker-rail {
  padding: 8px;
  border-radius: 28px;
  border: 1px solid rgba(245, 196, 105, 0.14);
  background: linear-gradient(165deg, #1a1f1d 0%, #111614 58%, #0b0f0e 100%);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.05),
    0 18px 44px rgba(0, 0, 0, 0.5);
}

.poker-arena {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 22px 28px 26px;
  border-radius: 22px;
  border: 1px solid rgba(245, 196, 105, 0.16);
  background:
    radial-gradient(720px 300px at 50% 38%, rgba(60, 124, 96, 0.18), transparent 74%),
    repeating-radial-gradient(circle at 50% 50%, rgba(255, 255, 255, 0.01) 0 1px, transparent 1px 4px),
    linear-gradient(175deg, #132a21 0%, #0d1d16 58%, #0a1511 100%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.04);
}

.top-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.streets {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.street-pill {
  padding: 4px 11px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(4, 12, 9, 0.36);
  color: var(--text-muted);
  font-size: 11.5px;
  font-weight: 600;
  transition: color var(--dur-base) ease, border-color var(--dur-base) ease, background var(--dur-base) ease;
}

.street-pill.on {
  border-color: rgba(245, 196, 105, 0.5);
  background: rgba(245, 196, 105, 0.12);
  color: var(--accent-gold-hi);
}

.pot-medallion {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 14px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(245, 196, 105, 0.28);
  background: rgba(6, 16, 12, 0.55);
  color: var(--accent-gold-hi);
  font-size: 12.5px;
}

.pot-medallion em {
  font-style: normal;
  color: var(--text-secondary);
  font-size: 11.5px;
  margin-left: 4px;
}

.seat-area {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}

.zone-head {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: rgba(213, 224, 219, 0.66);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.1em;
}

.board-stage {
  padding: 16px 18px;
  border-radius: 16px;
  border: 1px solid rgba(245, 196, 105, 0.12);
  background: rgba(4, 12, 9, 0.28);
}

.board-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  color: rgba(245, 196, 105, 0.46);
  font-size: 10.5px;
  font-weight: 800;
  letter-spacing: 0.14em;
}

.board-label small {
  color: var(--text-muted);
  letter-spacing: 0;
  font-weight: 500;
}

.cards-row,
.board-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 12px;
  align-items: center;
}

.hero-card-tilt {
  transition: transform var(--dur-base) var(--ease-snappy);
}

.hero-card-tilt.tilt-l {
  transform: rotate(-2.5deg);
}

.hero-card-tilt.tilt-r {
  transform: rotate(2.5deg);
}

.hero-card-tilt:hover {
  transform: translateY(-5px) rotate(0deg);
}

.card-placeholder {
  width: 72px;
  height: 104px;
  display: grid;
  place-items: center;
  border-radius: 10px;
  border: 1.5px dashed rgba(245, 196, 105, 0.16);
  background: rgba(4, 12, 9, 0.2);
  color: var(--text-muted);
  font-size: 11px;
}

.empty-slot {
  width: 100%;
  padding: 26px 12px;
  border-radius: 14px;
  border: 1.5px dashed rgba(245, 196, 105, 0.14);
  color: var(--text-muted);
  text-align: center;
  font-size: 12px;
}

.outcome-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 12px 16px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-default);
  background: rgba(6, 14, 11, 0.6);
  font-size: 13px;
  animation: wz-stage-in 260ms var(--ease-snappy) both;
}

.outcome-bar.win { border-color: var(--border-win); background: var(--accent-win-soft); color: var(--accent-win); }
.outcome-bar.burst { animation: wz-win-burst 1.4s ease; }
.outcome-bar.loss { border-color: var(--border-loss); background: var(--accent-loss-soft); color: #ff9ba4; }
.outcome-bar.playing { border-color: var(--border-gold); color: var(--accent-gold-hi); }

.controls {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid rgba(245, 196, 105, 0.1);
}

.act-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}

.hist-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.hist-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 11px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.hist-left {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
}

.hist-pts {
  display: block;
  font-size: 12.5px;
  font-weight: 600;
}

.hist-left small {
  color: var(--text-muted);
  font-size: 11px;
}

.hist-delta {
  font-size: 13px;
}

.hist-delta.win { color: var(--accent-win); }
.hist-delta.loss { color: var(--accent-loss); }

.rank-intro {
  margin: 0 0 12px;
  color: var(--text-secondary);
  font-size: 12.5px;
}

.rank-guide {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rank-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 11px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.rank-idx {
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  flex: none;
  border-radius: 6px;
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 700;
}

.rank-row strong {
  display: block;
  font-size: 13px;
}

.rank-row small {
  color: var(--text-muted);
  font-size: 11.5px;
}

@media (max-width: 680px) {
  .poker-rail {
    padding: 4px;
    border-radius: 18px;
  }

  .poker-arena {
    padding: 16px;
    border-radius: 16px;
  }

  .card-placeholder {
    width: 60px;
    height: 86px;
  }

  .act-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
