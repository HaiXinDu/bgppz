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
  createClientReqId
} from '@wz/ui'
import GameShell from '../components/GameShell.vue'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ensureGameAuth, formatShortTime, syncGameBalance } from '../lib/gameAuth'
import { ApiError, http } from '../lib/http'

interface PaytableItem {
  code: string
  label: string
  icon: string
  weight: number
  payout3: number
  payout2: number
}

interface PaylineInfo {
  lineIndex: number
  lineName: string
  cells: number[][]
}

interface SlotConfigView {
  gameCode: string
  name: string
  enabled: boolean
  minBet: number
  maxBet: number
  maxPayout: number
  lines: number
  theoreticalRtp: number
  betPresets: number[]
  paytable: PaytableItem[]
  paylines: PaylineInfo[]
}

interface WinLine {
  lineIndex: number
  lineName: string
  symbol: string
  count: number
  multiplier: number
  payout: number
  cells: number[][]
}

interface SlotSpinResponse {
  spinId: string
  betAmount: number
  payoutAmount: number
  netAmount: number
  multiplier: number
  grid: string[][]
  winLines: WinLine[]
  serverSeed: string
  seedCommit: string
  balanceAfter: number
  createdAt: string | null
}

const DEFAULT_ICONS: Record<string, string> = {
  CHERRY: '🍒', LEMON: '🍋', BELL: '🔔', CLOVER: '🍀', DIAMOND: '💎', SEVEN: '7️⃣', WILD: '👑'
}
const DEFAULT_LABELS: Record<string, string> = {
  CHERRY: '樱桃', LEMON: '柠檬', BELL: '金铃', CLOVER: '四叶草', DIAMOND: '蓝钻', SEVEN: '幸运7', WILD: '百搭王冠'
}

const router = useRouter()
const config = ref<SlotConfigView | null>(null)
const betAmount = ref(50)
const grid = ref<string[][]>([
  ['SEVEN', 'WILD', 'SEVEN'],
  ['CHERRY', 'DIAMOND', 'BELL'],
  ['LEMON', 'CLOVER', 'CHERRY']
])
const spinningCols = ref([false, false, false])
const settledCols = ref([false, false, false])
const spinning = ref(false)
const turbo = ref(false)
const lastResult = ref<SlotSpinResponse | null>(null)
const history = ref<SlotSpinResponse[]>([])
const error = ref('')
const verifyOpenId = ref<string | null>(null)
const timers = new Set<number>()

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const presets = computed(() => config.value?.betPresets ?? [10, 25, 50, 100, 250, 500])

const symbolMap = computed(() => {
  const map: Record<string, PaytableItem> = {}
  for (const item of config.value?.paytable ?? []) map[item.code] = item
  return map
})

const winningCellSet = computed(() => {
  const set = new Set<string>()
  if (spinningCols.value.some(Boolean)) return set
  for (const line of lastResult.value?.winLines ?? []) {
    for (const [r, c] of line.cells) set.add(`${r}-${c}`)
  }
  return set
})

const hitLineIndices = computed(() => new Set((lastResult.value?.winLines ?? []).map((l) => l.lineIndex)))

function iconOf(code: string): string {
  return symbolMap.value[code]?.icon ?? DEFAULT_ICONS[code] ?? code
}

function labelOf(code: string): string {
  return symbolMap.value[code]?.label ?? DEFAULT_LABELS[code] ?? code
}

function scheduleTimer(fn: () => void, ms: number) {
  const id = window.setTimeout(() => {
    timers.delete(id)
    fn()
  }, ms)
  timers.add(id)
}

function clearTimers() {
  for (const id of timers) window.clearTimeout(id)
  timers.clear()
}

async function loadInitial() {
  const [cfgRes, , spins] = await Promise.all([
    http<SlotConfigView>('/api/slot/config').catch((e) => {
      error.value = e instanceof ApiError ? e.message : '加载老虎机配置失败'
      return null
    }),
    loggedIn.value ? syncGameBalance() : Promise.resolve(),
    loggedIn.value ? http<SlotSpinResponse[]>('/api/slot/history?limit=15').catch(() => null) : Promise.resolve(null)
  ])
  if (cfgRes) {
    config.value = cfgRes
    if (cfgRes.betPresets.length && !cfgRes.betPresets.includes(betAmount.value)) {
      betAmount.value = cfgRes.betPresets[Math.min(2, cfgRes.betPresets.length - 1)]
    }
  }
  if (spins) {
    history.value = spins
    if (spins.length && spins[0].grid?.length === 3) grid.value = spins[0].grid
  }
}

async function spin() {
  if (!ensureGameAuth(router)) return
  if (spinning.value || !config.value?.enabled) return

  error.value = ''
  spinning.value = true
  lastResult.value = null
  spinningCols.value = [true, true, true]
  settledCols.value = [false, false, false]

  try {
    const result = await http<SlotSpinResponse>('/api/slot/spin', {
      body: { betAmount: betAmount.value, clientReqId: createClientReqId('slot') }
    })

    if (turbo.value) {
      grid.value = result.grid
      spinningCols.value = [false, false, false]
      settledCols.value = [true, true, true]
      finishSpin(result)
      return
    }

    ;[260, 440, 620].forEach((delay, col) => {
      scheduleTimer(() => {
        const next = grid.value.map((row) => [...row])
        for (let r = 0; r < 3; r++) next[r][col] = result.grid[r][col]
        grid.value = next
        const cols = [...spinningCols.value]
        cols[col] = false
        spinningCols.value = cols
        const settled = [...settledCols.value]
        settled[col] = true
        settledCols.value = settled
        if (col === 2) finishSpin(result)
      }, delay)
    })
  } catch (e) {
    spinningCols.value = [false, false, false]
    settledCols.value = [false, false, false]
    spinning.value = false
    error.value = e instanceof ApiError ? e.message : '旋转失败，请稍后重试'
  }
}

function finishSpin(result: SlotSpinResponse) {
  lastResult.value = result
  updateCoinBalance(result.balanceAfter)
  history.value = [result, ...history.value.filter((h) => h.spinId !== result.spinId)].slice(0, 15)
  spinning.value = false
}

onMounted(loadInitial)
onUnmounted(clearTimers)
</script>

<template>
  <GameShell
    title="幸运老虎机"
    :subtitle="`五线 3×3 · 封顶前理论返奖率 ${config?.theoreticalRtp ?? '—'}% · 限额 ${config?.minBet ?? 5}–${config?.maxBet ?? 1000} 蛙币`"
    icon="slot"
    max-width="860px"
    :enabled="config?.enabled ?? true"
    :error="error"
    history-title="旋转记录与验算"
    rules-title="赔率与中奖线"
  >
    <div class="cabinet-frame">
      <div class="slot-marquee" :class="{ won: (lastResult?.payoutAmount ?? 0) > 0 && !spinning }">
        <span class="bulb-row" aria-hidden="true">
          <i v-for="n in 5" :key="n" class="bulb" :style="{ animationDelay: `${n * 160}ms` }"></i>
        </span>
        <strong class="marquee-title">★ LUCKY 777 · FIVE PAYLINES ★</strong>
        <span class="bulb-row" aria-hidden="true">
          <i v-for="n in 5" :key="n" class="bulb" :style="{ animationDelay: `${n * 160 + 80}ms` }"></i>
        </span>
      </div>

      <div class="slot-cabinet">
        <div class="machine-top">
          <div class="line-leds">
            <span
              v-for="idx in 5"
              :key="idx"
              class="led tabular"
              :class="{ lit: hitLineIndices.has(idx - 1) && !spinning }"
            >
              L{{ idx }}
            </span>
          </div>

          <label class="turbo-switch">
            <input v-model="turbo" type="checkbox" :disabled="spinning" />
            <WzIcon name="zap" :size="13" />
            <span>极速</span>
          </label>
        </div>

        <div class="reel-bezel" :class="{ won: (lastResult?.payoutAmount ?? 0) > 0 && !spinning }">
          <div class="reel-drum-shade" aria-hidden="true"></div>
          <div class="reel-grid">
            <div v-for="(row, rIdx) in grid" :key="rIdx" class="reel-row">
              <div
                v-for="(cell, cIdx) in row"
                :key="`${rIdx}-${cIdx}`"
                class="reel-cell"
                :class="[
                  `sym-${cell.toLowerCase()}`,
                  {
                    spinning: spinningCols[cIdx],
                    landed: settledCols[cIdx] && !spinningCols[cIdx],
                    hit: winningCellSet.has(`${rIdx}-${cIdx}`)
                  }
                ]"
                :style="
                  winningCellSet.has(`${rIdx}-${cIdx}`)
                    ? { animationDelay: `${(rIdx * 3 + cIdx) * 55}ms` }
                    : undefined
                "
              >
                <span class="cell-medallion">
                  <span class="cell-emoji">{{ iconOf(cell) }}</span>
                </span>
                <span class="cell-label">{{ labelOf(cell) }}</span>
              </div>
            </div>
          </div>
        </div>

        <div v-if="lastResult && !spinning" class="win-banner" :class="{ win: lastResult.payoutAmount > 0 }">
          <strong class="tabular">
            {{ lastResult.payoutAmount > 0 ? `中奖 +${lastResult.payoutAmount} 蛙币（×${lastResult.multiplier}）` : '未连线中奖，再转一次' }}
          </strong>
          <div v-if="lastResult.winLines.length" class="win-chips wz-stagger">
            <span v-for="line in lastResult.winLines" :key="line.lineIndex" class="tabular">
              {{ line.lineName }} · {{ labelOf(line.symbol) }} +{{ line.payout }}
            </span>
          </div>
        </div>

        <div class="machine-dock">
          <WzChipSelector
            v-model="betAmount"
            :options="presets"
            label="单局押注"
            unit="币"
            :disabled="spinning"
          />
          <WzButton
            variant="primary"
            size="lg"
            block
            :loading="spinning"
            :disabled="!config?.enabled"
            @click="spin"
          >
            <WzIcon name="play" :size="16" />
            <span>{{ spinning ? '转轴飞速转动中…' : loggedIn ? `SPIN · 押 ${betAmount} 蛙币` : '登录后旋转' }}</span>
          </WzButton>
        </div>
      </div>
    </div>

    <WzCard v-if="lastResult && !spinning" variant="subtle">
      <WzFairVerifier
        encoding="hex"
        :seed-commit="lastResult.seedCommit"
        :server-seed="lastResult.serverSeed"
        title="本局转盘防篡改校验"
      />
    </WzCard>

    <template #history>
      <div v-if="history.length" class="hist-list">
        <article v-for="item in history" :key="item.spinId" class="hist-item">
          <div class="hist-top">
            <div class="mini-grid">
              <span v-for="(r, idx) in item.grid" :key="idx">{{ r.map(iconOf).join('') }}</span>
            </div>
            <div class="hist-meta">
              <strong class="tabular" :class="{ win: item.netAmount > 0, loss: item.netAmount < 0 }">
                {{ item.netAmount > 0 ? '+' : '' }}{{ item.netAmount }} 蛙币
              </strong>
              <small class="tabular">押 {{ item.betAmount }} · ×{{ item.multiplier }} · {{ formatShortTime(item.createdAt) }}</small>
            </div>
            <button
              type="button"
              class="verify-btn"
              @click="verifyOpenId = verifyOpenId === item.spinId ? null : item.spinId"
            >
              {{ verifyOpenId === item.spinId ? '收起' : '验算' }}
            </button>
          </div>
          <div v-if="verifyOpenId === item.spinId" class="hist-verify">
            <WzFairVerifier encoding="hex" :seed-commit="item.seedCommit" :server-seed="item.serverSeed" />
          </div>
        </article>
      </div>
      <WzEmpty v-else icon="slot" title="暂无旋转记录" />
    </template>

    <template #rules>
      <div class="rules-section">
        <h4>符号赔率</h4>
        <ul class="paytable-list">
          <li v-for="item in config?.paytable ?? []" :key="item.code">
            <span>{{ item.icon }} {{ item.label }}</span>
            <span class="pt-vals tabular">
              <WzBadge v-if="item.payout2 > 0" tone="neutral">2连 ×{{ item.payout2 }}</WzBadge>
              <WzBadge tone="gold">3连 ×{{ item.payout3 }}</WzBadge>
            </span>
          </li>
        </ul>

        <h4>5 条中奖线</h4>
        <div class="payline-grid">
          <div v-for="line in config?.paylines ?? []" :key="line.lineIndex" class="payline-item">
            <span class="pl-name">{{ line.lineName }}</span>
            <div class="pl-dots">
              <template v-for="r in 3" :key="r">
                <span
                  v-for="c in 3"
                  :key="`${r}-${c}`"
                  class="pl-dot"
                  :class="{ on: line.cells.some(([cr, cc]) => cr === r - 1 && cc === c - 1) }"
                ></span>
              </template>
            </div>
          </div>
        </div>
      </div>
    </template>
  </GameShell>
</template>

<style scoped>
/* 深灰机箱：单层柔和投影，金色只作为细线点缀 */
.cabinet-frame {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 9px;
  border-radius: 18px;
  border: 1px solid rgba(255, 255, 255, 0.05);
  background: linear-gradient(180deg, #17191c 0%, #101214 100%);
  box-shadow: 0 20px 48px rgba(0, 0, 0, 0.4);
  animation: wz-stage-in 380ms var(--ease-snappy) both;
}

/* 跑马灯收敛为一条窄标牌，灯泡默认静态，仅中奖时有限次闪烁 */
.slot-marquee {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  padding: 7px 14px;
  border-radius: 9px;
  border: 1px solid rgba(245, 196, 105, 0.12);
  background: rgba(0, 0, 0, 0.22);
  transition: border-color var(--dur-base) ease;
}

.slot-marquee.won {
  border-color: rgba(245, 196, 105, 0.4);
  animation: wz-win-burst 1.2s ease 1;
}

.marquee-title {
  color: rgba(245, 196, 105, 0.72);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.24em;
  text-align: center;
  white-space: nowrap;
}

.bulb-row {
  display: flex;
  gap: 5px;
}

.bulb {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: rgba(245, 196, 105, 0.5);
}

.slot-marquee.won .bulb {
  animation: wz-marquee-blink 900ms ease-in-out 2;
}

.slot-cabinet {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 16px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.045);
  background: linear-gradient(180deg, #101316 0%, #0b0d0f 100%);
}

.machine-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.line-leds {
  display: flex;
  gap: 6px;
}

.led {
  padding: 3px 9px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: transparent;
  color: var(--text-muted);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.04em;
  transition: color var(--dur-base) ease, border-color var(--dur-base) ease, background var(--dur-base) ease;
}

.led.lit {
  border-color: rgba(245, 196, 105, 0.45);
  background: rgba(245, 196, 105, 0.1);
  color: var(--accent-gold-hi);
}

.turbo-switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: transparent;
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  transition: color var(--dur-fast) ease, border-color var(--dur-fast) ease;
}

.turbo-switch:hover {
  color: var(--accent-gold-hi);
  border-color: rgba(245, 196, 105, 0.35);
}

.turbo-switch input { accent-color: var(--accent-gold); }

/* 转鼓视窗：单一深色底面 + 上下渐隐，取消厚重金边 */
.reel-bezel {
  position: relative;
  overflow: hidden;
  padding: 10px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.05);
  background: #07090b;
  box-shadow: inset 0 14px 30px rgba(0, 0, 0, 0.6), inset 0 -14px 30px rgba(0, 0, 0, 0.6);
  transition: border-color var(--dur-base) ease;
}

.reel-bezel.won {
  border-color: rgba(245, 196, 105, 0.42);
  animation: wz-win-burst 1.4s ease 1;
}

.reel-drum-shade {
  position: absolute;
  inset: 0;
  z-index: 2;
  background: linear-gradient(
    180deg,
    rgba(0, 0, 0, 0.32) 0%,
    transparent 16%,
    transparent 84%,
    rgba(0, 0, 0, 0.34) 100%
  );
  pointer-events: none;
}

.reel-grid {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.reel-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 6px;
}

/* 低饱和象牙格面，去掉多层高光，只留一道顶部细光 */
.reel-cell {
  position: relative;
  min-height: 104px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 5px;
  border-radius: 9px;
  border: 1px solid rgba(0, 0, 0, 0.35);
  background: linear-gradient(180deg, #e9e4d6 0%, #f4f1e8 50%, #e2dccd 100%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.6);
  transition: box-shadow var(--dur-fast) ease, border-color var(--dur-fast) ease;
}

.reel-cell.sym-wild {
  background: linear-gradient(180deg, #f0e2bd 0%, #f6ecd2 50%, #e6d5ab 100%);
}
.reel-cell.sym-seven {
  background: linear-gradient(180deg, #ecdedd 0%, #f6eeed 50%, #e2d1d0 100%);
}
.reel-cell.sym-diamond {
  background: linear-gradient(180deg, #dfe6ec 0%, #eef2f6 50%, #d7dfe6 100%);
}

.reel-cell.spinning {
  animation: wz-reel-spin 180ms ease-in-out infinite;
}

/* 每列停下时格面轻轻落定，形成逐列减速的节奏 */
.reel-cell.landed {
  animation: wz-reveal-pop 260ms var(--ease-snappy) both;
}

/* 命中：一圈克制的金线 + 单层柔光，不再叠双环 */
.reel-cell.hit {
  border-color: var(--accent-gold);
  box-shadow:
    0 0 0 1.5px var(--accent-gold),
    0 6px 18px rgba(245, 196, 105, 0.22);
  z-index: 3;
  animation: wz-reveal-pop 420ms var(--ease-snappy) both;
}

.cell-medallion {
  width: 50px;
  height: 50px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: radial-gradient(circle at 35% 30%, rgba(255, 255, 255, 0.7), rgba(210, 195, 165, 0.18));
}

.cell-emoji { font-size: 33px; line-height: 1; }
.cell-label { color: #4a4335; font-size: 10.5px; font-weight: 700; letter-spacing: 0.04em; }

.win-banner {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 12px 14px;
  border-radius: var(--radius-md);
  border: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(255, 255, 255, 0.02);
  color: var(--text-secondary);
  text-align: center;
  font-size: 13px;
  animation: wz-stage-in 260ms var(--ease-snappy) both;
}

.win-banner.win {
  border-color: rgba(46, 229, 157, 0.32);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  animation: wz-reveal-pop 420ms var(--ease-snappy) both;
}

.win-chips {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
}

.win-chips span {
  padding: 2px 9px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(245, 196, 105, 0.24);
  background: transparent;
  color: var(--accent-gold-hi);
  font-size: 11px;
  font-weight: 600;
}

.machine-dock {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.hist-list { display: flex; flex-direction: column; gap: 10px; }
.hist-item { padding: 11px 12px; border-radius: var(--radius-md); border: 1px solid var(--border-subtle); background: var(--bg-inset); }
.hist-top { display: flex; align-items: center; gap: 10px; }
.mini-grid { display: flex; flex-direction: column; font-size: 11px; line-height: 1.15; }
.hist-meta { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.hist-meta strong { font-size: 13px; }
.hist-meta strong.win { color: var(--accent-win); }
.hist-meta strong.loss { color: var(--accent-loss); }
.hist-meta small { color: var(--text-muted); font-size: 11px; }
.verify-btn {
  padding: 4px 10px; border-radius: 6px; border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04); color: var(--text-secondary); font-size: 11px; cursor: pointer;
}
.hist-verify { margin-top: 10px; }

.rules-section h4 { margin: 0 0 10px; font-size: 13px; color: var(--accent-gold-hi); }
.paytable-list { margin: 0 0 20px; padding: 0; list-style: none; display: flex; flex-direction: column; gap: 8px; }
.paytable-list li {
  display: flex; align-items: center; justify-content: space-between;
  padding: 8px 10px; border-radius: var(--radius-sm); border: 1px solid var(--border-subtle); background: var(--bg-inset); font-size: 13px;
}
.pt-vals { display: flex; gap: 6px; }
.payline-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.payline-item {
  display: flex; align-items: center; justify-content: space-between;
  padding: 10px 12px; border-radius: var(--radius-sm); border: 1px solid var(--border-subtle); background: var(--bg-inset);
}
.pl-name { font-size: 12px; color: var(--text-secondary); }
.pl-dots { display: grid; grid-template-columns: repeat(3, 7px); gap: 3px; }
.pl-dot { width: 7px; height: 7px; border-radius: 50%; background: rgba(255, 255, 255, 0.14); }
.pl-dot.on { background: var(--accent-gold); }
</style>
