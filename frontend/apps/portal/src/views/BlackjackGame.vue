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
  WzPlayingCard,
  createClientReqId
} from '@wz/ui'
import GameShell from '../components/GameShell.vue'
import { isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ensureGameAuth, formatShortTime, syncGameBalance } from '../lib/gameAuth'
import { ApiError, http } from '../lib/http'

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
  ruleSummary?: string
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

const loggedIn = computed(() => isLoggedIn())
const isPlaying = computed(() => hand.value?.status === 'PLAYING')

function outcomeTitle(outcome: string | null): string {
  switch (outcome) {
    case 'BLACKJACK':
      return 'BlackJack 天胡！'
    case 'WIN':
      return '闲家获胜'
    case 'PUSH':
      return '和局 · 退还本金'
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
      return '黑杰克'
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

async function loadInitial() {
  loading.value = true
  error.value = ''
  try {
    const [cfg, , activeHand, hist] = await Promise.all([
      http<BlackjackConfig>('/api/blackjack/config'),
      loggedIn.value ? syncGameBalance() : Promise.resolve(),
      loggedIn.value ? http<HandView | null>('/api/blackjack/active').catch(() => null) : Promise.resolve(null),
      loggedIn.value ? http<HandView[]>('/api/blackjack/history?limit=15').catch(() => []) : Promise.resolve<HandView[]>([])
    ])
    config.value = cfg
    if (cfg.chipOptions.length && !cfg.chipOptions.includes(selectedBet.value)) {
      selectedBet.value = cfg.chipOptions[0]
    }
    if (loggedIn.value) {
      hand.value = activeHand
      history.value = hist
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载 21 点配置失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function refreshHistory() {
  if (!loggedIn.value) return
  history.value = await http<HandView[]>('/api/blackjack/history?limit=15').catch(() => history.value)
}

async function dealHand(betOverride?: number) {
  if (!ensureGameAuth(router)) return
  if (acting.value || isPlaying.value || !config.value?.enabled) return
  const bet = betOverride ?? selectedBet.value
  acting.value = true
  error.value = ''
  try {
    const res = await http<HandView>('/api/blackjack/start', {
      body: { betAmount: bet, clientReqId: createClientReqId('bj') }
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
  if (!ensureGameAuth(router)) return
  if (acting.value || !hand.value || hand.value.status !== 'PLAYING') return
  acting.value = true
  error.value = ''
  try {
    const res = await http<HandView>(`/api/blackjack/${hand.value.handId}/${action}`, { method: 'POST' })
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

onMounted(loadInitial)
</script>

<template>
  <GameShell
    title="经典 21 点"
    :subtitle="hand?.ruleSummary || config?.ruleSummary || '单副 52 张牌 · 支持要牌 / 停牌 / 双倍'"
    icon="blackjack"
    :enabled="config?.enabled ?? true"
    :coming-soon="config?.comingSoon ?? false"
    :error="error"
    max-width="920px"
    history-title="近期手牌"
    rules-title="21 点规则"
  >
    <div v-if="loading" class="loading-box">正在布置牌桌…</div>

    <div v-else class="bj-stage">
      <div class="table-rail">
        <div class="felt-arena">
          <div class="arena-top tabular">
            <span>限额 {{ config?.minBet ?? 10 }}–{{ config?.maxBet ?? 500 }} 蛙币</span>
            <span>SINGLE DECK</span>
            <span>封顶 {{ config?.maxPayout ?? 100000 }}</span>
          </div>

          <div class="hand-zone dealer">
            <div class="zone-head">
              <span class="zone-label">庄家手牌 · DEALER</span>
              <WzBadge v-if="hand" tone="neutral" class="tabular">
                {{ isPlaying ? `明牌 ${hand.dealerTotal} 点` : `共 ${hand.dealerTotal} 点` }}
              </WzBadge>
            </div>
            <div class="cards-row">
              <template v-if="hand">
                <WzPlayingCard
                  v-for="(c, idx) in hand.dealerCards"
                  :key="`d-${idx}-${c}`"
                  :code="c"
                  size="md"
                  :style="{ animationDelay: `${idx * 90}ms` }"
                />
              </template>
              <div v-else class="card-ghost">等待发牌</div>
            </div>
          </div>

          <!-- 真实弧形桌布烫金文字 -->
          <div class="felt-arc" aria-hidden="true">
            <svg viewBox="0 0 600 92">
              <defs>
                <path id="bj-arc" d="M 48,18 Q 300,88 552,18" />
              </defs>
              <path d="M 38,14 Q 300,90 562,14" fill="none" stroke="rgba(245, 196, 105, 0.22)" stroke-width="1" />
              <text>
                <textPath href="#bj-arc" startOffset="50%" text-anchor="middle">
                  BLACKJACK PAYS 3 TO 2 · DEALER STANDS ON ALL 17 · INSURANCE PAYS 2 TO 1
                </textPath>
              </text>
            </svg>
          </div>

          <!-- 中央筹码圈 -->
          <div class="bet-circle-row">
            <div class="bet-circle" :class="{ active: isPlaying }">
              <div class="bet-chip tabular">
                <span>{{ isPlaying && hand ? hand.betAmount : selectedBet }}</span>
              </div>
              <small v-if="hand?.doubled" class="double-tag">×2</small>
            </div>
          </div>

          <div
            v-if="hand?.status === 'SETTLED'"
            class="outcome-ribbon"
            :class="[
              hand.netAmount > 0 ? 'win' : hand.netAmount < 0 ? 'loss' : 'push',
              { burst: hand.outcome === 'BLACKJACK' || hand.outcome === 'WIN' }
            ]"
          >
            <strong>{{ outcomeTitle(hand.outcome) }}</strong>
            <span class="tabular">
              押注 {{ hand.betAmount }} · 返还 {{ hand.payoutAmount }} ·
              <b>{{ hand.netAmount >= 0 ? `+${hand.netAmount}` : hand.netAmount }}</b>
            </span>
          </div>
          <div v-else-if="isPlaying" class="outcome-ribbon playing">
            <span class="tabular">当前押注 <b>{{ hand?.betAmount }}</b> 蛙币{{ hand?.doubled ? '（已双倍）' : '' }}</span>
            <span>请选择要牌、停牌或双倍下注</span>
          </div>

          <div class="hand-zone player">
            <div class="zone-head">
              <span class="zone-label">我的手牌 · PLAYER</span>
              <WzBadge
                v-if="hand"
                :tone="hand.playerTotal > 21 ? 'loss' : hand.outcome === 'BLACKJACK' ? 'gold' : 'win'"
                class="tabular"
              >
                {{ hand.playerTotal }} 点{{ hand.playerSoft ? '（软）' : '' }}
              </WzBadge>
            </div>
            <div class="cards-row">
              <template v-if="hand">
                <WzPlayingCard
                  v-for="(c, idx) in hand.playerCards"
                  :key="`p-${idx}-${c}`"
                  :code="c"
                  size="md"
                  :style="{ animationDelay: `${180 + idx * 90}ms` }"
                />
              </template>
              <div v-else class="card-ghost">选择下方筹码后立即开局</div>
            </div>
          </div>

          <div class="control-dock">
            <div v-if="isPlaying && hand" class="act-row">
              <WzButton variant="emerald" size="lg" :disabled="acting || !hand.canHit" @click="doAction('hit')">
                要牌 Hit
              </WzButton>
              <WzButton variant="secondary" size="lg" :disabled="acting || !hand.canStand" @click="doAction('stand')">
                停牌 Stand
              </WzButton>
              <WzButton variant="primary" size="lg" :disabled="acting || !hand.canDouble" @click="doAction('double')">
                双倍 Double (+{{ hand.betAmount }})
              </WzButton>
            </div>

            <template v-else>
              <WzChipSelector
                v-model="selectedBet"
                :options="config?.chipOptions ?? [10, 20, 50, 100, 200, 500]"
                chip-style
                label="筹码"
                :disabled="acting"
              />
              <WzButton
                variant="primary"
                size="lg"
                block
                :loading="acting"
                :disabled="!config?.enabled"
                @click="dealHand()"
              >
                {{ hand?.status === 'SETTLED' ? `再来一局 · ${selectedBet} 蛙币` : `发牌开局 · ${selectedBet} 蛙币` }}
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
              <span class="hist-pts tabular">我 {{ item.playerTotal }} vs 庄 {{ item.dealerTotal }}</span>
              <small class="tabular">押 {{ item.betAmount }}{{ item.doubled ? ' (×2)' : '' }} · {{ formatShortTime(item.createdAt) }}</small>
            </div>
          </div>
          <strong class="hist-delta tabular" :class="{ win: item.netAmount > 0, loss: item.netAmount < 0 }">
            {{ item.netAmount > 0 ? '+' : '' }}{{ item.netAmount }}
          </strong>
        </div>
      </div>
      <WzEmpty v-else icon="blackjack" title="暂无对局记录" />
    </template>

    <template #rules>
      <div class="rules-copy">
        <ul>
          <li><strong>发牌</strong>：双方初始各发 2 张牌，庄家 1 明 1 暗；总点数越接近 21 点越优，超过 21 点即爆牌。</li>
          <li><strong>BlackJack</strong>：前两张即 A + 10/J/Q/K。</li>
          <li><strong>双倍 Double</strong>：前两张牌时可选择翻倍下注并再摸 1 张后自动停牌。</li>
          <li>{{ hand?.ruleSummary || config?.ruleSummary }}</li>
        </ul>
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

.bj-stage {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.table-rail {
  padding: 7px;
  border-radius: 24px;
  border: 1px solid rgba(245, 196, 105, 0.14);
  background: linear-gradient(165deg, #1a1f1d 0%, #111614 58%, #0b0f0e 100%);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.05),
    0 18px 44px rgba(0, 0, 0, 0.5);
}

.felt-arena {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 22px 28px 26px;
  border-radius: 18px;
  border: 1px solid rgba(245, 196, 105, 0.16);
  background:
    radial-gradient(720px 300px at 50% 28%, rgba(60, 124, 96, 0.18), transparent 72%),
    repeating-radial-gradient(circle at 50% 50%, rgba(255, 255, 255, 0.01) 0 1px, transparent 1px 4px),
    linear-gradient(175deg, #132a21 0%, #0d1d16 58%, #0a1511 100%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.04);
}

.arena-top {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  color: rgba(213, 224, 219, 0.52);
  font-size: 11px;
  letter-spacing: 0.06em;
}

.hand-zone {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
}

.zone-head {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.zone-label {
  color: rgba(213, 224, 219, 0.68);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.1em;
}

.cards-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 12px;
  min-height: 108px;
  align-items: center;
}

.card-ghost {
  padding: 32px 38px;
  border-radius: 12px;
  border: 1.5px dashed rgba(245, 196, 105, 0.16);
  background: rgba(4, 12, 9, 0.18);
  color: var(--text-muted);
  font-size: 12px;
}

.felt-arc {
  width: min(560px, 100%);
  margin: -6px auto -8px;
  pointer-events: none;
  user-select: none;
}

.felt-arc svg {
  width: 100%;
  height: auto;
  display: block;
}

.felt-arc text {
  fill: rgba(245, 196, 105, 0.34);
  font-size: 11.5px;
  font-weight: 800;
  letter-spacing: 0.22em;
}

.bet-circle-row {
  display: flex;
  justify-content: center;
  padding: 2px 0;
}

.bet-circle {
  position: relative;
  width: 68px;
  height: 68px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1.5px solid rgba(245, 196, 105, 0.3);
  background: radial-gradient(circle, rgba(245, 196, 105, 0.07), rgba(4, 12, 9, 0.3));
  box-shadow: inset 0 0 0 4px rgba(245, 196, 105, 0.05);
  transition: border-color var(--dur-base) ease, box-shadow var(--dur-base) ease;
}

.bet-circle.active {
  border-color: rgba(245, 196, 105, 0.62);
  box-shadow: inset 0 0 0 4px rgba(245, 196, 105, 0.08);
  animation: wz-turn-glow 1.6s ease 2;
}

.bet-chip {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  border: 2px dashed rgba(255, 255, 255, 0.65);
  background: radial-gradient(circle at 35% 30%, #d49626, #7a510a 88%);
  color: #fff;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 800;
  box-shadow: 0 3px 0 #4d3305, 0 8px 16px rgba(0, 0, 0, 0.48);
  animation: wz-chip-pop 240ms var(--ease-snappy);
}

.double-tag {
  position: absolute;
  top: -4px;
  right: -8px;
  padding: 2px 6px;
  border-radius: var(--radius-pill);
  background: var(--accent-gold-hi);
  color: var(--text-ink);
  font-size: 10.5px;
  font-weight: 800;
}

.outcome-ribbon {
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

.outcome-ribbon.win {
  border-color: var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
}

.outcome-ribbon.burst {
  animation: wz-win-burst 1.4s ease;
}

.outcome-ribbon.loss {
  border-color: var(--border-loss);
  background: var(--accent-loss-soft);
  color: #ff9ba4;
}

.outcome-ribbon.playing {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.control-dock {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-top: 14px;
  border-top: 1px solid rgba(245, 196, 105, 0.1);
}

.act-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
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
  padding: 10px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.hist-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.hist-pts {
  display: block;
  font-size: 12.5px;
  font-weight: 600;
}

.hist-left small {
  display: block;
  color: var(--text-muted);
  font-size: 11px;
}

.hist-delta {
  font-size: 13px;
}

.hist-delta.win { color: var(--accent-win); }
.hist-delta.loss { color: var(--accent-loss); }

.rules-copy ul {
  padding-left: 18px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.8;
}

@media (max-width: 560px) {
  .table-rail {
    padding: 4px;
    border-radius: 18px;
  }

  .felt-arena {
    padding: 16px;
    border-radius: 14px;
  }

  .act-row {
    grid-template-columns: 1fr;
  }
}
</style>
