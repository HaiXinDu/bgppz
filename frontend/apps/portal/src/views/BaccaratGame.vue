<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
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

type BetSpot = 'PLAYER' | 'BANKER' | 'TIE' | 'PLAYER_PAIR' | 'BANKER_PAIR'

interface BaccaratConfig {
  enabled: boolean
  comingSoon: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  chipOptions: number[]
  ruleSummary: string
  rules: {
    playerReturn: number
    bankerReturn: number
    bankerSixReturn: number
    tieReturn: number
    pairReturn: number
    pushOnTie: boolean
  }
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
const chronoRounds = computed(() => [...history.value].reverse())
const beadRounds = computed(() => chronoRounds.value.slice(-24))

const isPlayerNatural = computed(() =>
  !!currentRound.value && currentRound.value.playerCards.length === 2 && currentRound.value.playerPoints >= 8
)
const isBankerNatural = computed(() =>
  !!currentRound.value && currentRound.value.bankerCards.length === 2 && currentRound.value.bankerPoints >= 8
)

const roadCounts = computed(() => {
  let banker = 0
  let player = 0
  let tie = 0
  for (const r of history.value) {
    if (r.winner === 'BANKER') banker++
    else if (r.winner === 'PLAYER') player++
    else tie++
  }
  return { banker, player, tie }
})

/**
 * 标准 6 行大路网格：连赢超过 6 行或遇阻时向右拐弯形成长龙。
 */
const bigRoadMatrix = computed<(RoadCell | null)[][]>(() => {
  const MAX_ROWS = 6
  const streaks: RoadCell[][] = []
  let prevSide: 'BANKER' | 'PLAYER' | null = null
  let pendingTies = 0

  for (const r of chronoRounds.value) {
    if (r.winner === 'TIE') {
      if (streaks.length) {
        const col = streaks[streaks.length - 1]
        col[col.length - 1].ties += 1
      } else {
        pendingTies += 1
      }
      continue
    }
    const cell: RoadCell = {
      winner: r.winner,
      ties: pendingTies,
      playerPair: r.playerPair,
      bankerPair: r.bankerPair,
      bankerSix: r.bankerSix
    }
    pendingTies = 0
    if (r.winner === prevSide && streaks.length) {
      streaks[streaks.length - 1].push(cell)
    } else {
      streaks.push([cell])
      prevSide = r.winner
    }
  }

  const grid: (RoadCell | null)[][] = []
  const ensureCol = (c: number) => {
    while (grid.length <= c) {
      grid.push(Array<RoadCell | null>(MAX_ROWS).fill(null))
    }
  }

  let anchorCol = 0
  for (const streak of streaks) {
    while (grid[anchorCol]?.[0] !== null && grid[anchorCol]?.[0] !== undefined) {
      anchorCol++
    }
    let row = 0
    let col = anchorCol
    for (let i = 0; i < streak.length; i++) {
      ensureCol(col)
      if (i > 0) {
        const nextRow = row + 1
        if (nextRow < MAX_ROWS && (grid[col]?.[nextRow] ?? null) === null) {
          row = nextRow
        } else {
          col += 1
          ensureCol(col)
        }
      }
      grid[col][row] = streak[i]
    }
    anchorCol += 1
  }

  return grid.slice(-22)
})

function spotLabel(spot: string): string {
  switch (spot) {
    case 'PLAYER': return '闲赢'
    case 'BANKER': return '庄赢'
    case 'TIE': return '和局'
    case 'PLAYER_PAIR': return '闲对'
    case 'BANKER_PAIR': return '庄对'
    default: return spot
  }
}

function winnerHeadline(r: RoundView): string {
  if (r.winner === 'TIE') return `和局 ${r.playerPoints} : ${r.bankerPoints}`
  if (r.winner === 'BANKER') {
    return r.bankerSix
      ? `庄家 6 点胜出（庄 ${r.bankerPoints} vs 闲 ${r.playerPoints}）`
      : `庄家胜出！（庄 ${r.bankerPoints} vs 闲 ${r.playerPoints}）`
  }
  return `闲家胜出！（闲 ${r.playerPoints} vs 庄 ${r.bankerPoints}）`
}

async function loadInitial() {
  loading.value = true
  error.value = ''
  try {
    const [cfg, , hist] = await Promise.all([
      http<BaccaratConfig>('/api/baccarat/config'),
      loggedIn.value ? syncGameBalance() : Promise.resolve(),
      loggedIn.value ? http<RoundView[]>('/api/baccarat/history?limit=40').catch(() => []) : Promise.resolve<RoundView[]>([])
    ])
    config.value = cfg
    if (cfg.chipOptions.length && !cfg.chipOptions.includes(selectedChip.value)) {
      selectedChip.value = cfg.chipOptions[0]
    }
    if (loggedIn.value) {
      history.value = hist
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

function addStake(spot: BetSpot) {
  if (dealing.value || !config.value?.enabled) return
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
  if (!ensureGameAuth(router)) return
  if (dealing.value || !config.value?.enabled) return

  const payloadBets = (Object.keys(stakes) as BetSpot[])
    .filter((spot) => stakes[spot] > 0)
    .map((spot) => ({ betType: spot, amount: stakes[spot] }))

  if (!payloadBets.length) {
    error.value = '请先点击下方投注区放置筹码'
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
  try {
    const res = await http<RoundView>('/api/baccarat/deal', {
      body: { bets: payloadBets, clientReqId: createClientReqId('bacc') }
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
    clearStakes()
    history.value = await http<RoundView[]>('/api/baccarat/history?limit=40').catch(() => [res, ...history.value])
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '发牌开奖失败，请稍后重试'
  } finally {
    dealing.value = false
  }
}

onMounted(loadInitial)
</script>

<template>
  <GameShell
    title="经典百家乐"
    :subtitle="config?.ruleSummary || '八副牌百家乐'"
    icon="baccarat"
    :enabled="config?.enabled ?? true"
    :coming-soon="config?.comingSoon ?? false"
    :error="error"
    max-width="980px"
    history-title="近期战绩"
    rules-title="规则与返还倍数"
  >
    <div v-if="loading" class="loading-box">正在洗牌布置牌桌…</div>

    <div v-else class="bacc-stage">
      <div class="table-rail">
        <div class="bacc-arena">
          <div class="arena-top tabular">
            <span>单区限额 {{ config?.minBet ?? 10 }}–{{ config?.maxBet ?? 1000 }} 蛙币</span>
            <span>MACAU VIP · NO COMMISSION</span>
            <span v-if="config">{{ config.rules.pushOnTie ? '和局退还庄闲本金' : '和局不退庄闲本金' }}</span>
          </div>

          <div class="hands-grid">
            <div class="hand-cushion player-side" :class="{ winner: currentRound?.winner === 'PLAYER' }">
              <div class="hand-head">
                <span class="side-name player">闲家 PLAYER</span>
                <div class="hand-badges">
                  <WzBadge v-if="isPlayerNatural" tone="gold">天牌 {{ currentRound?.playerPoints }}</WzBadge>
                  <WzBadge v-if="currentRound?.playerPair" tone="info">闲对</WzBadge>
                  <WzBadge v-if="currentRound" tone="neutral" class="tabular">{{ currentRound.playerPoints }} 点</WzBadge>
                </div>
              </div>
              <div class="cards-row">
                <template v-if="currentRound">
                  <WzPlayingCard
                    v-for="(c, idx) in currentRound.playerCards"
                    :key="`p-${idx}-${c}`"
                    :code="c"
                    size="sm"
                    :badge="idx === 2 ? '补' : ''"
                    :style="{ animationDelay: `${idx * 70}ms` }"
                  />
                </template>
                <span v-else class="wait-hint">等待发牌</span>
              </div>
            </div>

            <div class="hand-cushion banker-side" :class="{ winner: currentRound?.winner === 'BANKER' }">
              <div class="hand-head">
                <span class="side-name banker">庄家 BANKER</span>
                <div class="hand-badges">
                  <WzBadge v-if="isBankerNatural" tone="gold">天牌 {{ currentRound?.bankerPoints }}</WzBadge>
                  <WzBadge v-if="currentRound?.bankerPair" tone="gold">庄对</WzBadge>
                  <WzBadge v-if="currentRound" tone="neutral" class="tabular">{{ currentRound.bankerPoints }} 点</WzBadge>
                </div>
              </div>
              <div class="cards-row">
                <template v-if="currentRound">
                  <WzPlayingCard
                    v-for="(c, idx) in currentRound.bankerCards"
                    :key="`b-${idx}-${c}`"
                    :code="c"
                    size="sm"
                    :badge="idx === 2 ? '补' : ''"
                    :style="{ animationDelay: `${140 + idx * 70}ms` }"
                  />
                </template>
                <span v-else class="wait-hint">等待发牌</span>
              </div>
            </div>
          </div>

          <div
            v-if="currentRound"
            class="result-ribbon"
            :class="[currentRound.netAmount > 0 ? 'win' : currentRound.netAmount < 0 ? 'loss' : 'push', { burst: currentRound.netAmount > 0 }]"
          >
            <strong>{{ winnerHeadline(currentRound) }}</strong>
            <span class="tabular">
              押 {{ currentRound.totalBet }} · 返 {{ currentRound.totalPayout }} ·
              <b>{{ currentRound.netAmount >= 0 ? `+${currentRound.netAmount}` : currentRound.netAmount }}</b>
            </span>
          </div>

          <div class="bet-mat">
            <div class="mat-top">
              <button type="button" class="bet-spot pair" :disabled="dealing || !config?.enabled" @click="addStake('PLAYER_PAIR')">
                <span class="spot-name">闲对</span>
                <span class="spot-odds">×{{ config?.rules.pairReturn }}</span>
                <strong v-if="stakes.PLAYER_PAIR" class="spot-chip tabular">{{ stakes.PLAYER_PAIR }}</strong>
              </button>
              <button type="button" class="bet-spot tie" :disabled="dealing || !config?.enabled" @click="addStake('TIE')">
                <span class="spot-name">和局 TIE</span>
                <span class="spot-odds">×{{ config?.rules.tieReturn }}</span>
                <strong v-if="stakes.TIE" class="spot-chip tabular">{{ stakes.TIE }}</strong>
              </button>
              <button type="button" class="bet-spot pair" :disabled="dealing || !config?.enabled" @click="addStake('BANKER_PAIR')">
                <span class="spot-name">庄对</span>
                <span class="spot-odds">×{{ config?.rules.pairReturn }}</span>
                <strong v-if="stakes.BANKER_PAIR" class="spot-chip tabular">{{ stakes.BANKER_PAIR }}</strong>
              </button>
            </div>
            <div class="mat-main">
              <button type="button" class="bet-spot main player" :disabled="dealing || !config?.enabled" @click="addStake('PLAYER')">
                <span class="spot-name">闲 PLAYER</span>
                <span class="spot-odds">×{{ config?.rules.playerReturn }}</span>
                <strong v-if="stakes.PLAYER" class="spot-chip tabular">{{ stakes.PLAYER }}</strong>
              </button>
              <button type="button" class="bet-spot main banker" :disabled="dealing || !config?.enabled" @click="addStake('BANKER')">
                <span class="spot-name">庄 BANKER</span>
                <span class="spot-odds">×{{ config?.rules.bankerReturn }}（6 点 ×{{ config?.rules.bankerSixReturn }}）</span>
                <strong v-if="stakes.BANKER" class="spot-chip tabular">{{ stakes.BANKER }}</strong>
              </button>
            </div>
          </div>

          <div class="control-dock">
            <WzChipSelector
              v-model="selectedChip"
              :options="config?.chipOptions ?? [10, 20, 50, 100, 200, 500, 1000]"
              chip-style
              label="筹码"
              :disabled="dealing"
            >
              <template #actions>
                <WzButton size="sm" variant="ghost" :disabled="dealing || totalStake === 0" @click="clearStakes">清空</WzButton>
                <WzButton size="sm" variant="secondary" :disabled="dealing || !hasLastBets" @click="repeatLast">
                  <WzIcon name="refresh" :size="13" />
                  <span>续押</span>
                </WzButton>
              </template>
            </WzChipSelector>

            <WzButton
              variant="primary"
              size="lg"
              block
              :loading="dealing"
              :disabled="!config?.enabled || totalStake === 0"
              @click="dealRound"
            >
              {{ dealing ? '正在发牌开奖…' : totalStake > 0 ? `发牌开奖 · 共 ${totalStake} 蛙币` : '请先点击投注区放置筹码' }}
            </WzButton>
          </div>
        </div>
      </div>

      <!-- 电子路单计分板 -->
      <div class="road-deck">
        <div class="rd-head">
          <div class="rd-title">
            <span class="rd-led"></span>
            <h3>实时路单走势</h3>
          </div>
          <div class="rd-counts tabular">
            <span class="cnt banker">庄 {{ roadCounts.banker }}</span>
            <span class="cnt player">闲 {{ roadCounts.player }}</span>
            <span class="cnt tie">和 {{ roadCounts.tie }}</span>
          </div>
        </div>

        <div v-if="chronoRounds.length" class="rd-grids">
          <div class="rd-block">
            <div class="rd-label tabular">珠盘路（近 {{ beadRounds.length }} 局）</div>
            <div class="bead-grid">
              <span
                v-for="r in beadRounds"
                :key="r.roundId"
                class="bead-dot"
                :class="r.winner.toLowerCase()"
              >
                {{ r.winner === 'BANKER' ? '庄' : r.winner === 'PLAYER' ? '闲' : '和' }}
                <i v-if="r.bankerPair" class="pair-dot b"></i>
                <i v-if="r.playerPair" class="pair-dot p"></i>
              </span>
            </div>
          </div>

          <div class="rd-block">
            <div class="rd-label">大路（6 行长龙折行）</div>
            <div class="big-road">
              <div v-for="(col, cIdx) in bigRoadMatrix" :key="cIdx" class="br-col">
                <div v-for="(cell, rIdx) in col" :key="rIdx" class="br-cell">
                  <span v-if="cell" class="br-ring" :class="cell.winner.toLowerCase()">
                    <em v-if="cell.ties > 0" class="tabular">{{ cell.ties }}</em>
                    <i v-if="cell.bankerPair" class="pair-dot b"></i>
                    <i v-if="cell.playerPair" class="pair-dot p"></i>
                  </span>
                </div>
              </div>
            </div>
          </div>
        </div>
        <WzEmpty v-else icon="baccarat" title="暂无路单数据" description="发牌一局后将自动记录珠盘路与大路走势。" />
      </div>

      <WzCard v-if="currentRound" variant="subtle">
        <WzFairVerifier
          encoding="utf8"
          :seed-commit="currentRound.seedCommit"
          :server-seed="currentRound.serverSeed"
          title="本局牌堆 SHA-256 验算"
        />
      </WzCard>
    </div>

    <template #history>
      <div v-if="history.length" class="hist-list">
        <div v-for="r in history.slice(0, 20)" :key="r.roundId" class="hist-row">
          <div class="hist-left">
            <WzBadge :tone="r.winner === 'BANKER' ? 'loss' : r.winner === 'PLAYER' ? 'info' : 'win'">
              {{ r.winner === 'BANKER' ? (r.bankerSix ? '庄6' : '庄') : r.winner === 'PLAYER' ? '闲' : '和' }}
            </WzBadge>
            <div>
              <span class="hist-pts tabular">闲 {{ r.playerPoints }} : 庄 {{ r.bankerPoints }}</span>
              <small class="tabular">押 {{ r.totalBet }} · {{ formatShortTime(r.createdAt) }}</small>
            </div>
          </div>
          <strong class="hist-delta tabular" :class="{ win: r.netAmount > 0, loss: r.netAmount < 0 }">
            {{ r.netAmount > 0 ? '+' : '' }}{{ r.netAmount }}
          </strong>
        </div>
      </div>
      <WzEmpty v-else icon="baccarat" title="暂无近期记录" />
    </template>

    <template #rules>
      <div class="rules-copy">
        <ul>
          <li><strong>点数计算</strong>：A 算 1 点，2–9 按面值计算，10/J/Q/K 算 0 点；总点数取个位数，9 点最大。</li>
          <li v-if="config">含本金返还倍数为闲 ×{{ config.rules.playerReturn }}、庄 ×{{ config.rules.bankerReturn }}、庄六 ×{{ config.rules.bankerSixReturn }}、和 ×{{ config.rules.tieReturn }}、对子 ×{{ config.rules.pairReturn }}。</li>
          <li v-if="config">{{ config.rules.pushOnTie ? '和局退还庄闲本金' : '和局不退庄闲本金' }}，单局总返还最多 {{ config.maxPayout }} 蛙币。</li>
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

.bacc-stage {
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

.bacc-arena {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 22px 26px 24px;
  border-radius: 18px;
  border: 1px solid rgba(245, 196, 105, 0.16);
  background:
    radial-gradient(720px 300px at 50% 18%, rgba(60, 124, 96, 0.18), transparent 72%),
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

.hands-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.hand-cushion {
  padding: 14px 16px;
  border-radius: 14px;
  border: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(4, 12, 9, 0.28);
  transition: border-color var(--dur-base) ease, box-shadow var(--dur-base) ease;
}

.hand-cushion.winner {
  border-color: rgba(245, 196, 105, 0.5);
  box-shadow: 0 0 0 1px rgba(245, 196, 105, 0.16), 0 8px 24px rgba(0, 0, 0, 0.32);
  animation: wz-turn-glow 1.6s ease 2;
}

.hand-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 12px;
}

.side-name {
  font-size: 12.5px;
  font-weight: 800;
  letter-spacing: 0.06em;
}

.side-name.player { color: var(--accent-info); }
.side-name.banker { color: #ff8c96; }

.hand-badges {
  display: flex;
  gap: 6px;
}

.cards-row {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 82px;
}

.wait-hint {
  color: var(--text-muted);
  font-size: 12px;
}

.result-ribbon {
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

.result-ribbon.win { border-color: var(--border-win); background: var(--accent-win-soft); color: var(--accent-win); }
.result-ribbon.burst { animation: wz-win-burst 1.4s ease; }
.result-ribbon.loss { border-color: var(--border-loss); background: var(--accent-loss-soft); color: #ff9ba4; }

/* 下注区：只保留极细金线，作为牌桌内的次级操作层 */
.bet-mat {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px;
  border-radius: 14px;
  border: 1px solid rgba(245, 196, 105, 0.14);
  background: rgba(4, 12, 9, 0.24);
}

.mat-top {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.mat-main {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.bet-spot {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  min-height: 70px;
  padding: 10px;
  border-radius: 12px;
  border: 1px solid rgba(245, 196, 105, 0.14);
  background: rgba(6, 18, 13, 0.34);
  color: var(--text-primary);
  cursor: pointer;
  transition: transform var(--dur-fast) var(--ease-snappy), border-color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.bet-spot.main {
  min-height: 88px;
}

.bet-spot.main.player {
  border-color: rgba(91, 184, 255, 0.28);
  background: rgba(45, 128, 196, 0.1);
}

.bet-spot.main.banker {
  border-color: rgba(255, 93, 108, 0.28);
  background: rgba(196, 48, 64, 0.1);
}

.bet-spot.tie {
  border-color: rgba(46, 229, 157, 0.24);
  background: rgba(46, 229, 157, 0.08);
}

.bet-spot:hover:not(:disabled) {
  border-color: rgba(245, 196, 105, 0.5);
  background-color: rgba(245, 196, 105, 0.06);
}

.bet-spot:active:not(:disabled) {
  transform: scale(0.97);
}

.bet-spot:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.spot-name {
  font-size: 14px;
  font-weight: 800;
}

.spot-odds {
  color: var(--text-secondary);
  font-size: 11px;
}

/* 圆形下注筹码徽章 */
.spot-chip {
  position: absolute;
  top: 8px;
  right: 10px;
  min-width: 38px;
  height: 38px;
  padding: 0 7px;
  border-radius: 50%;
  border: 2px dashed rgba(255, 255, 255, 0.72);
  background: radial-gradient(circle at 35% 30%, #e0a32e, #7c520a 88%);
  color: #fff;
  display: grid;
  place-items: center;
  font-size: 11px;
  font-weight: 800;
  box-shadow: 0 3px 0 #4d3204, 0 6px 14px rgba(0, 0, 0, 0.55);
  animation: wz-chip-pop 220ms var(--ease-snappy);
}

.control-dock {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-top: 14px;
  border-top: 1px solid rgba(245, 196, 105, 0.1);
}

/* 电子路单牌 */
.road-deck {
  padding: 18px 20px;
  border-radius: 16px;
  border: 1px solid rgba(255, 255, 255, 0.06);
  background: linear-gradient(180deg, rgba(16, 22, 29, 0.96), rgba(9, 13, 18, 0.98));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.04), var(--shadow-md);
}

.rd-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.rd-title {
  display: flex;
  align-items: center;
  gap: 8px;
}

.rd-led {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--accent-win);
  box-shadow: 0 0 8px rgba(46, 229, 157, 0.6);
}

.rd-head h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 700;
}

.rd-counts {
  display: flex;
  gap: 8px;
  font-size: 12px;
  font-weight: 700;
}

.cnt {
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  background: rgba(255, 255, 255, 0.05);
}

.cnt.banker { color: #ff8c96; }
.cnt.player { color: #7dc7ff; }
.cnt.tie { color: var(--accent-win); }

.rd-grids {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

.rd-label {
  margin-bottom: 8px;
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
}

.bead-grid {
  display: grid;
  grid-template-columns: repeat(8, 26px);
  gap: 5px;
}

.bead-dot {
  position: relative;
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  font-size: 11px;
  font-weight: 700;
  color: #fff;
  box-shadow: inset 0 1px 2px rgba(255, 255, 255, 0.22), 0 2px 6px rgba(0, 0, 0, 0.4);
  animation: wz-pop 220ms var(--ease-snappy) both;
}

.bead-dot.banker { background-color: #a83942; }
.bead-dot.player { background-color: #2b6a9e; }
.bead-dot.tie { background-color: #23684c; }

.big-road {
  display: flex;
  gap: 3px;
  overflow-x: auto;
  padding: 8px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.br-col {
  display: grid;
  grid-template-rows: repeat(6, 18px);
  gap: 3px;
}

.br-cell {
  width: 18px;
  height: 18px;
  display: grid;
  place-items: center;
}

.br-ring {
  position: relative;
  width: 16px;
  height: 16px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 2.5px solid;
  font-size: 9px;
  font-weight: 700;
}

.br-ring.banker { border-color: #d0656f; color: #ff9ba4; }
.br-ring.player { border-color: #5aa0d4; color: #9dd4ff; }

.br-ring em {
  font-style: normal;
  color: var(--accent-win);
}

.pair-dot {
  position: absolute;
  width: 5px;
  height: 5px;
  border-radius: 50%;
}

.pair-dot.b { top: -1px; left: -1px; background: #d0656f; }
.pair-dot.p { bottom: -1px; right: -1px; background: #5aa0d4; }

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

.rules-copy ul {
  padding-left: 18px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.8;
}

@media (max-width: 780px) {
  .rd-grids {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .table-rail {
    padding: 4px;
    border-radius: 18px;
  }

  .bacc-arena {
    padding: 16px;
    border-radius: 14px;
  }

  .hands-grid {
    grid-template-columns: 1fr;
  }
}
</style>
