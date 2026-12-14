<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  WzBadge,
  WzButton,
  WzCard,
  WzChipSelector,
  WzEmpty,
  WzFairVerifier,
  WzIcon,
  createClientReqId,
  useServerClock
} from '@wz/ui'
import GameShell from '../components/GameShell.vue'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ensureGameAuth, formatShortTime, syncGameBalance } from '../lib/gameAuth'
import { ApiError, http } from '../lib/http'
import { useStompChannel } from '../lib/stomp'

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
  returnMultipliers: Record<string, number>
  gameCode: string
  name: string
  enabled: boolean
  minBet: number
  maxBet: number
  maxPayout: number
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
const wheelAngle = ref(0)
const wheelTransitionMs = ref(0)
const spinningRoundNo = ref('')
const revealReadyRoundNo = ref('')
const verifyOpenId = ref<string | null>(null)
const recordTab = ref<'bets' | 'rounds'>('bets')

const clock = useServerClock(500)
let pollTimer: number | undefined
let revealTimer: number | undefined

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const round = computed(() => state.value?.round ?? null)
const wheelNumbers = computed(() => (state.value?.wheelOrder?.length ? state.value.wheelOrder : DEFAULT_WHEEL))
const areaTotals = computed(() => state.value?.areaTotals ?? {})
const recentHistory = computed(() => state.value?.recentHistory ?? [])

const betRemainSec = computed(() => clock.remainSeconds(round.value?.betCloseAtMs))
const settleRemainSec = computed(() => clock.remainSeconds(round.value?.settleAtMs))
const nextRoundRemainSec = computed(() => clock.remainSeconds(round.value?.nextRoundAtMs))

const canBet = computed(() => !!state.value?.enabled && round.value?.status === 'BETTING' && betRemainSec.value > 0)

const resultRevealed = computed(() => {
  const r = round.value
  if (!r || r.winningNumber === null) return false
  if (r.status === 'SETTLED') return true
  if (r.status === 'SPINNING') return revealReadyRoundNo.value === r.roundNo || settleRemainSec.value <= 0
  return false
})

const myCurrentRoundBets = computed(() => {
  const rId = round.value?.roundId
  if (!rId) return {} as Record<string, number>
  const map: Record<string, number> = {}
  for (const bet of myBets.value) {
    if (bet.roundId === rId) map[bet.betKey] = (map[bet.betKey] ?? 0) + bet.betAmount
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
    const fill = num === 0 ? '#145b40' : RED_SET.has(num) ? '#a62632' : '#18222c'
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
  if (!resultRevealed.value || !round.value || round.value.winningNumber === null) return false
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

function positionWheelImmediate(winningNumber: number) {
  const nums = wheelNumbers.value
  const idx = nums.indexOf(winningNumber)
  if (idx < 0) return
  const step = 360 / nums.length
  const targetMod = (360 - ((idx * step) % 360)) % 360
  const baseTurns = Math.floor(wheelAngle.value / 360) * 360
  wheelTransitionMs.value = 0
  wheelAngle.value = baseTurns + targetMod
}

function spinWheelTo(winningNumber: number, durationMs: number, roundNo: string) {
  const nums = wheelNumbers.value
  const idx = nums.indexOf(winningNumber)
  if (idx < 0) return
  const step = 360 / nums.length
  const targetMod = (360 - ((idx * step) % 360)) % 360
  const baseTurns = Math.floor(wheelAngle.value / 360) * 360
  const safeDuration = Math.max(1200, Math.min(6800, durationMs))
  wheelTransitionMs.value = safeDuration
  wheelAngle.value = baseTurns + 360 * 3 + targetMod
  if (revealTimer) window.clearTimeout(revealTimer)
  revealTimer = window.setTimeout(() => {
    revealReadyRoundNo.value = roundNo
  }, safeDuration)
}

function applyState(next: RouletteStateView) {
  const prevStatus = state.value?.round?.status
  const prevRoundNo = state.value?.round?.roundNo
  state.value = next
  clock.syncServerTime(next.serverTimeMs)
  if (next.chipPresets?.length && !next.chipPresets.includes(selectedChip.value)) {
    selectedChip.value = next.chipPresets[0]
  }

  const r = next.round
  if (r && r.status === 'SPINNING' && r.winningNumber !== null && spinningRoundNo.value !== r.roundNo) {
    spinningRoundNo.value = r.roundNo
    const remainMs = r.settleAtMs ? Math.max(1500, r.settleAtMs - next.serverTimeMs - 200) : 5500
    spinWheelTo(r.winningNumber, remainMs, r.roundNo)
  } else if (r && r.status === 'SETTLED' && r.winningNumber !== null && spinningRoundNo.value !== r.roundNo) {
    spinningRoundNo.value = r.roundNo
    revealReadyRoundNo.value = r.roundNo
    positionWheelImmediate(r.winningNumber)
  }

  if (r && r.status === 'SETTLED' && (prevStatus !== 'SETTLED' || prevRoundNo !== r.roundNo)) {
    void refreshPersonalData()
  }
}

const stomp = useStompChannel<RouletteStateView>('/topic/roulette/state', applyState)

async function fetchState() {
  try {
    applyState(await http<RouletteStateView>('/api/roulette/state'))
  } catch (e) {
    if (!state.value) error.value = e instanceof ApiError ? e.message : '轮盘数据加载失败'
  }
}

async function refreshPersonalData() {
  if (!loggedIn.value) return
  await syncGameBalance()
  try {
    myBets.value = await http<BetView[]>('/api/roulette/bets?limit=30')
  } catch {
    // silent
  }
}

async function betOn(betType: string, betNumber: number | null = null) {
  if (!ensureGameAuth(router)) return
  if (!canBet.value || busy.value) return
  error.value = ''
  notice.value = ''
  busy.value = true
  try {
    const res = await http<PlaceBetResult>('/api/roulette/bets', {
      body: { betType, betNumber, betAmount: selectedChip.value, clientReqId: createClientReqId('rl') }
    })
    updateCoinBalance(res.balanceAfter)
    if (state.value) state.value.areaTotals = res.areaTotals
    myBets.value = [res.bet, ...myBets.value].slice(0, 30)
    notice.value = `已押注 ${res.bet.label} · ${res.bet.betAmount} 蛙币`
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '下注失败'
  } finally {
    busy.value = false
  }
}

async function rebetLastRound() {
  if (!ensureGameAuth(router)) return
  if (!canBet.value || busy.value || !lastRoundBets.value.length) return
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
          clientReqId: createClientReqId('rl')
        }))
      }
    })
    updateCoinBalance(res.balanceAfter)
    if (state.value) state.value.areaTotals = res.areaTotals
    myBets.value = [...res.bets, ...myBets.value].slice(0, 30)
    notice.value = `已一键续押 ${res.bets.length} 项`
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '续押失败'
  } finally {
    busy.value = false
  }
}

onMounted(async () => {
  await Promise.all([fetchState(), refreshPersonalData()])
  stomp.connect()
  clock.start()
  pollTimer = window.setInterval(() => {
    if (!stomp.connected.value) void fetchState()
  }, 2000)
})

onUnmounted(() => {
  clock.stop()
  if (pollTimer) window.clearInterval(pollTimer)
  if (revealTimer) window.clearTimeout(revealTimer)
})
</script>

<template>
  <GameShell
    title="幸运轮盘"
    subtitle="欧式单零 37 格轮盘 · 多玩家同桌同步 · 承诺后开奖"
    icon="roulette"
    max-width="1060px"
    :enabled="state?.enabled ?? true"
    :error="error"
    :notice="notice"
    :ws-connected="stomp.connected.value"
    history-title="押注与验算"
    rules-title="赔率说明"
  >
    <div class="roulette-cinema">
      <WzCard variant="felt" class="wheel-card">
        <div class="round-head">
          <span class="tabular">期次 <strong>{{ round?.roundNo ?? '—' }}</strong></span>
          <WzBadge :tone="round?.status === 'BETTING' ? 'win' : round?.status === 'SPINNING' ? 'gold' : 'neutral'" dot pulse>
            <template v-if="round?.status === 'BETTING'">下注中 · {{ betRemainSec }}s</template>
            <template v-else-if="round?.status === 'SPINNING'">转盘转动中 · {{ settleRemainSec }}s</template>
            <template v-else>已开奖 · 下局 {{ nextRoundRemainSec }}s</template>
          </WzBadge>
        </div>

        <div class="wheel-bowl">
          <div class="wheel-wrap">
            <div class="wheel-pointer" aria-hidden="true">▼</div>
            <svg
              class="wheel-svg"
              viewBox="0 0 320 320"
              :style="{
                transform: `rotate(${wheelAngle}deg)`,
                transition: wheelTransitionMs > 0 ? `transform ${wheelTransitionMs}ms cubic-bezier(0.12, 0.82, 0.2, 1)` : 'none'
              }"
            >
              <defs>
                <radialGradient id="brass-turret" cx="50%" cy="45%" r="55%">
                  <stop offset="0%" stop-color="#ffe7a8" />
                  <stop offset="55%" stop-color="#c98e26" />
                  <stop offset="100%" stop-color="#614209" />
                </radialGradient>
              </defs>
              <circle cx="160" cy="160" r="154" fill="none" stroke="rgba(245, 196, 105, 0.62)" stroke-width="4" />
              <g v-for="sec in wheelSectors" :key="sec.num">
                <path :d="sec.d" :fill="sec.fill" stroke="rgba(255,255,255,0.18)" stroke-width="1" />
                <text
                  :x="sec.tx"
                  :y="sec.ty"
                  fill="#f8f5ec"
                  font-size="10.5"
                  font-weight="800"
                  text-anchor="middle"
                  dominant-baseline="central"
                  :transform="`rotate(${sec.rotate}, ${sec.tx}, ${sec.ty})`"
                >
                  {{ sec.num }}
                </text>
              </g>
              <circle cx="160" cy="160" r="62" fill="#0d151b" stroke="url(#brass-turret)" stroke-width="4" />
              <!-- 黄铜中心十字转轴 -->
              <line x1="112" y1="160" x2="208" y2="160" stroke="url(#brass-turret)" stroke-width="5" stroke-linecap="round" opacity="0.45" />
              <line x1="160" y1="112" x2="160" y2="208" stroke="url(#brass-turret)" stroke-width="5" stroke-linecap="round" opacity="0.45" />
            </svg>

            <div class="wheel-center tabular">
              <template v-if="resultRevealed && round && round.winningNumber !== null">
                <span class="win-num" :class="numberColor(round.winningNumber)">{{ round.winningNumber }}</span>
                <small>{{ round.winningColor === 'RED' ? '红' : round.winningColor === 'BLACK' ? '黑' : '绿零' }}</small>
              </template>
              <template v-else-if="round?.status === 'SPINNING'">
                <span class="spin-text">转盘中</span>
                <small>{{ settleRemainSec }}s</small>
              </template>
              <template v-else>
                <span class="spin-text">{{ betRemainSec }}s</span>
                <small>点击下注</small>
              </template>
            </div>
          </div>
        </div>

        <div class="road-strip">
          <div class="road-counts tabular">
            <span class="rc red">红 {{ colorCounts.red }}</span>
            <span class="rc black">黑 {{ colorCounts.black }}</span>
            <span class="rc green">0 {{ colorCounts.green }}</span>
          </div>
          <div class="road-dots">
            <span
              v-for="item in recentHistory"
              :key="item.roundId"
              class="road-dot tabular"
              :class="numberColor(item.winningNumber)"
            >
              {{ item.winningNumber }}
            </span>
          </div>
        </div>
      </WzCard>

      <WzCard class="board-card">
        <div class="chip-bar">
          <WzChipSelector
            v-model="selectedChip"
            :options="state?.chipPresets ?? [10, 50, 100, 200, 500]"
            chip-style
            label="筹码"
            :disabled="busy"
          >
            <template #actions>
              <WzButton size="sm" variant="secondary" :disabled="!canBet || busy || !lastRoundBets.length" @click="rebetLastRound">
                <WzIcon name="refresh" :size="13" />
                <span>续押上局</span>
              </WzButton>
            </template>
          </WzChipSelector>
        </div>

        <div class="felt-scroll">
          <div class="felt-grid">
            <button
              type="button"
              class="zero-cell"
              :class="{ hit: isWinningKey('STRAIGHT:0'), mine: !!myCurrentRoundBets['STRAIGHT:0'] }"
              :disabled="!canBet || busy"
              @click="betOn('STRAIGHT', 0)"
            >
              <strong>0</strong>
              <span v-if="areaTotals['STRAIGHT:0']" class="cell-tot tabular">{{ areaTotals['STRAIGHT:0'] }}</span>
              <span v-if="myCurrentRoundBets['STRAIGHT:0']" class="cell-me tabular">我{{ myCurrentRoundBets['STRAIGHT:0'] }}</span>
            </button>

            <div class="numbers-grid">
              <template v-for="(row, rIdx) in boardRows" :key="rIdx">
                <button
                  v-for="num in row"
                  :key="num"
                  type="button"
                  class="num-cell tabular"
                  :class="[numberColor(num), { hit: isWinningKey(`STRAIGHT:${num}`), mine: !!myCurrentRoundBets[`STRAIGHT:${num}`] }]"
                  :disabled="!canBet || busy"
                  @click="betOn('STRAIGHT', num)"
                >
                  <strong>{{ num }}</strong>
                  <span v-if="myCurrentRoundBets[`STRAIGHT:${num}`]" class="cell-me">我{{ myCurrentRoundBets[`STRAIGHT:${num}`] }}</span>
                </button>
              </template>
            </div>
          </div>
        </div>

        <div class="dozen-row">
          <button
            v-for="d in dozenBets"
            :key="d.type"
            type="button"
            class="outside-cell"
            :class="{ hit: isWinningKey(d.type), mine: !!myCurrentRoundBets[d.type] }"
            :disabled="!canBet || busy"
            @click="betOn(d.type)"
          >
            <strong>{{ d.label }}</strong>
            <small>{{ d.mult }}<template v-if="myCurrentRoundBets[d.type]"> · 我 {{ myCurrentRoundBets[d.type] }}</template></small>
          </button>
        </div>

        <div class="outside-row">
          <button
            v-for="o in outsideBets"
            :key="o.type"
            type="button"
            class="outside-cell"
            :class="[o.color, { hit: isWinningKey(o.type), mine: !!myCurrentRoundBets[o.type] }]"
            :disabled="!canBet || busy"
            @click="betOn(o.type)"
          >
            <strong>{{ o.label }}</strong>
            <small>{{ o.mult }}<template v-if="myCurrentRoundBets[o.type]"> · 我 {{ myCurrentRoundBets[o.type] }}</template></small>
          </button>
        </div>
      </WzCard>
    </div>

    <template #history>
      <div class="drawer-tabs">
        <button type="button" :class="{ active: recordTab === 'bets' }" @click="recordTab = 'bets'">我的押注</button>
        <button type="button" :class="{ active: recordTab === 'rounds' }" @click="recordTab = 'rounds'">往期开奖验算</button>
      </div>

      <template v-if="recordTab === 'bets'">
        <div v-if="myBets.length" class="list-stack">
          <div v-for="b in myBets" :key="b.betId" class="item-card bet-row">
            <div>
              <strong>{{ b.label }}</strong>
              <small class="tabular">{{ b.roundNo.slice(-4) }} · ×{{ b.multiplier }} · {{ formatShortTime(b.createdAt) }}</small>
            </div>
            <div class="bet-right tabular">
              <span>押 {{ b.betAmount }}</span>
              <WzBadge :tone="b.status === 'WON' ? 'win' : b.status === 'PENDING' ? 'gold' : 'neutral'">
                {{ b.status === 'PENDING' ? '待开奖' : b.status === 'WON' ? `+${b.payoutAmount}` : '未中' }}
              </WzBadge>
            </div>
          </div>
        </div>
        <WzEmpty v-else icon="roulette" title="暂无押注记录" />
      </template>

      <template v-else>
        <div v-if="recentHistory.length" class="list-stack">
          <div v-for="r in recentHistory" :key="r.roundId" class="item-card">
            <div class="round-item-top">
              <span class="road-dot tabular" :class="numberColor(r.winningNumber)">{{ r.winningNumber }}</span>
              <div class="round-item-meta">
                <strong class="tabular">{{ r.roundNo }}</strong>
                <small class="tabular">{{ r.winnerCount }} 人命中 · 派奖 {{ r.totalPayout }}</small>
              </div>
              <button type="button" class="verify-btn" @click="verifyOpenId = verifyOpenId === r.roundId ? null : r.roundId">
                {{ verifyOpenId === r.roundId ? '收起' : '验算' }}
              </button>
            </div>
            <div v-if="verifyOpenId === r.roundId" class="round-verify">
              <WzFairVerifier encoding="hex" :seed-commit="r.seedCommit" :server-seed="r.serverSeed" />
            </div>
          </div>
        </div>
        <WzEmpty v-else icon="roulette" title="暂无历史开奖" />
      </template>
    </template>

    <template #rules>
      <div class="rules-copy">
        <p>欧式单零轮盘包含 0–36 共 37 个号码格，支持直接押注单个数字或外围组合区。</p>
        <ul>
          <li v-for="(label, key) in { STRAIGHT: '直注单号', DOZEN_1: '第一打', DOZEN_2: '第二打', DOZEN_3: '第三打', HIGH: '大', LOW: '小', ODD: '单', EVEN: '双', RED: '红', BLACK: '黑' }" :key="key">
            {{ label }} 含本金返还 ×{{ state?.returnMultipliers?.[key] ?? '—' }}
          </li>
          <li>每局开始前锁定 <code>seedCommit</code>，开奖结算后可在抽屉内公开验算 <code>serverSeed</code>。</li>
        </ul>
      </div>
    </template>
  </GameShell>
</template>

<style scoped>
.roulette-cinema {
  display: grid;
  grid-template-columns: minmax(300px, 0.85fr) minmax(0, 1.45fr);
  gap: 16px;
  align-items: start;
}

.wheel-card { display: flex; flex-direction: column; align-items: center; gap: 14px; }
.round-head { width: 100%; display: flex; align-items: center; justify-content: space-between; font-size: 12.5px; color: var(--text-secondary); }
.round-head strong { color: var(--text-primary); }

.wheel-bowl {
  padding: 16px;
  border-radius: 50%;
  border: 2px solid rgba(245, 196, 105, 0.32);
  background:
    radial-gradient(circle at 50% 45%, #3d2215 0%, #201009 70%, #120804 100%);
  box-shadow:
    inset 0 2px 4px rgba(255, 224, 178, 0.18),
    inset 0 -8px 20px rgba(0, 0, 0, 0.72),
    0 20px 44px rgba(0, 0, 0, 0.65);
}

.wheel-wrap { position: relative; width: 264px; height: 264px; display: grid; place-items: center; }
.wheel-pointer {
  position: absolute; top: -10px; left: 50%; transform: translateX(-50%); z-index: 4;
  color: var(--accent-gold-hi); font-size: 18px;
  text-shadow: 0 2px 10px rgba(0, 0, 0, 0.85), 0 0 12px rgba(245, 196, 105, 0.65);
}
.wheel-svg { width: 100%; height: 100%; filter: drop-shadow(0 12px 28px rgba(0, 0, 0, 0.65)); }
.wheel-center {
  position: absolute; width: 92px; height: 92px; border-radius: 50%;
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  background: radial-gradient(circle at 35% 30%, #1a2632, #090e14);
  border: 2.5px solid rgba(245, 196, 105, 0.65);
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.72), inset 0 1px 0 rgba(255, 255, 255, 0.12);
  text-align: center;
}
.win-num { font-size: 28px; font-weight: 800; line-height: 1; animation: wz-reveal-pop 460ms var(--ease-snappy) both; }
.win-num.red { color: var(--accent-loss); }
.win-num.green { color: var(--accent-win); }
.win-num.black { color: var(--text-primary); }
.spin-text { font-size: 15px; font-weight: 700; color: var(--accent-gold-hi); }
.wheel-center small { margin-top: 3px; color: var(--text-muted); font-size: 11px; }

.road-strip { width: 100%; display: flex; flex-direction: column; gap: 8px; }
.road-counts { display: flex; justify-content: center; gap: 12px; font-size: 11.5px; font-weight: 600; }
.rc.red { color: #ff8c96; }
.rc.black { color: var(--text-secondary); }
.rc.green { color: var(--accent-win); }
.road-dots { display: flex; flex-wrap: wrap; justify-content: center; gap: 5px; }
.road-dot { width: 24px; height: 24px; display: grid; place-items: center; border-radius: 50%; font-size: 11px; font-weight: 700; color: #fff; }
.road-dots .road-dot { animation: wz-reveal-pop 320ms var(--ease-snappy) both; }
.road-dots .road-dot:first-child { animation-delay: 0ms; }
.road-dots .road-dot:nth-child(2) { animation-delay: 40ms; }
.road-dots .road-dot:nth-child(3) { animation-delay: 80ms; }
.road-dot.red { background: #b12936; }
.road-dot.black { background: #1e2934; border: 1px solid var(--border-default); }
.road-dot.green { background: #166546; }

.board-card {
  display: flex; flex-direction: column; gap: 14px;
  border-color: rgba(245, 196, 105, 0.22);
  background:
    radial-gradient(540px 260px at 50% 45%, rgba(28, 124, 82, 0.24), transparent 72%),
    linear-gradient(175deg, #0b261b 0%, #071610 100%);
}
.felt-scroll { overflow-x: auto; padding-bottom: 4px; }
.felt-grid {
  display: grid; grid-template-columns: 50px minmax(520px, 1fr); gap: 6px;
  padding: 10px; border-radius: 14px; border: 1.5px solid rgba(245, 196, 105, 0.34);
  background: rgba(4, 14, 10, 0.42);
}
.zero-cell {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 4px;
  border-radius: 10px; border: 1px solid rgba(46, 229, 157, 0.5);
  background: linear-gradient(180deg, #1b7854, #104e36); color: #fff; font-weight: 800; cursor: pointer;
}
.numbers-grid { display: grid; grid-template-columns: repeat(12, minmax(38px, 1fr)); gap: 5px; }
.num-cell {
  position: relative;
  min-height: 48px; display: flex; flex-direction: column; align-items: center; justify-content: center;
  border-radius: 8px; border: 1px solid rgba(245, 196, 105, 0.22); color: #fff; font-size: 13.5px; font-weight: 800; cursor: pointer;
  transition: transform var(--dur-fast) var(--ease-snappy), border-color var(--dur-fast) ease, box-shadow var(--dur-fast) ease;
}
.num-cell.red { background: linear-gradient(180deg, #ab2a37, #7a1923); }
.num-cell.black { background: linear-gradient(180deg, #212c38, #121922); }
.num-cell:hover:not(:disabled), .zero-cell:hover:not(:disabled), .outside-cell:hover:not(:disabled) {
  border-color: var(--accent-gold-hi);
  transform: translateY(-1px);
}
.num-cell.hit, .zero-cell.hit, .outside-cell.hit {
  border-color: var(--accent-gold-hi);
  box-shadow: 0 0 0 2.5px rgba(245, 196, 105, 0.8), 0 0 22px rgba(245, 196, 105, 0.48);
  animation: wz-win-burst 1.2s ease 1;
}
.num-cell.mine, .zero-cell.mine, .outside-cell.mine { border-color: var(--accent-gold); }
.cell-tot, .cell-me { font-size: 9.5px; color: var(--accent-gold-hi); }

.dozen-row { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.outside-row { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 8px; }
.outside-cell {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 3px;
  min-height: 50px; padding: 6px 4px; border-radius: 10px; border: 1px solid rgba(245, 196, 105, 0.28);
  background: rgba(6, 18, 13, 0.56); color: var(--text-primary); font-size: 12.5px; cursor: pointer;
  transition: transform var(--dur-fast) var(--ease-snappy), border-color var(--dur-fast) ease;
}
.outside-cell.red { background: linear-gradient(180deg, rgba(164, 38, 50, 0.58), rgba(112, 22, 32, 0.62)); }
.outside-cell.black { background: linear-gradient(180deg, rgba(32, 44, 56, 0.88), rgba(18, 24, 32, 0.92)); }
.outside-cell small { color: var(--accent-gold-hi); font-size: 10.5px; font-weight: 600; }

.drawer-tabs { display: flex; gap: 8px; margin-bottom: 14px; }
.drawer-tabs button {
  flex: 1; height: 32px; border-radius: var(--radius-pill); border: 1px solid var(--border-default);
  background: var(--bg-inset); color: var(--text-secondary); font-size: 12.5px; font-weight: 600; cursor: pointer;
}
.drawer-tabs button.active { border-color: var(--border-gold); background: rgba(245, 196, 105, 0.14); color: var(--accent-gold-hi); }
.list-stack { display: flex; flex-direction: column; gap: 8px; }
.item-card { padding: 10px 12px; border-radius: var(--radius-md); border: 1px solid var(--border-subtle); background: var(--bg-inset); }
.bet-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.bet-row strong { display: block; font-size: 13px; }
.bet-row small { color: var(--text-muted); font-size: 11px; }
.bet-right { display: flex; align-items: center; gap: 8px; font-size: 12px; color: var(--text-secondary); }
.round-item-top { display: flex; align-items: center; gap: 10px; }
.round-item-meta { flex: 1; min-width: 0; }
.round-item-meta strong { display: block; font-size: 12.5px; }
.round-item-meta small { color: var(--text-muted); font-size: 11px; }
.verify-btn {
  padding: 4px 10px; border-radius: 6px; border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04); color: var(--text-secondary); font-size: 11px; cursor: pointer;
}
.round-verify { margin-top: 10px; }
.rules-copy p, .rules-copy li { color: var(--text-secondary); font-size: 13px; line-height: 1.7; }
.rules-copy ul { padding-left: 18px; }

@media (max-width: 960px) {
  .roulette-cinema { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .outside-row { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
</style>
