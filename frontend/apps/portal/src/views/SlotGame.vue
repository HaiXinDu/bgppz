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
  try {
    const cfg = await http<SlotConfigView>('/api/slot/config')
    config.value = cfg
    if (cfg.betPresets.length && !cfg.betPresets.includes(betAmount.value)) {
      betAmount.value = cfg.betPresets[Math.min(2, cfg.betPresets.length - 1)]
    }
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '加载老虎机配置失败'
  }

  if (loggedIn.value) {
    await syncGameBalance()
    try {
      const spins = await http<SlotSpinResponse[]>('/api/slot/history?limit=15')
      history.value = spins
      if (spins.length && spins[0].grid?.length === 3) grid.value = spins[0].grid
    } catch {
      // silent
    }
  }
}

async function spin() {
  if (!ensureGameAuth(router, '/games/slot')) return
  if (spinning.value || !config.value?.enabled) return

  error.value = ''
  spinning.value = true
  lastResult.value = null
  spinningCols.value = [true, true, true]

  try {
    const result = await http<SlotSpinResponse>('/api/slot/spin', {
      body: { betAmount: betAmount.value, clientReqId: createClientReqId('slot') }
    })

    if (turbo.value) {
      grid.value = result.grid
      spinningCols.value = [false, false, false]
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
        if (col === 2) finishSpin(result)
      }, delay)
    })
  } catch (e) {
    spinningCols.value = [false, false, false]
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
    :subtitle="`五线 3×3 奖池 · 理论返奖率 ${config?.theoreticalRtp ?? 94}% · 限额 ${config?.minBet ?? 5}–${config?.maxBet ?? 1000} 蛙币`"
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
                    hit: winningCellSet.has(`${rIdx}-${cIdx}`)
                  }
                ]"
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
          <div v-if="lastResult.winLines.length" class="win-chips">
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
.cabinet-frame {
  padding: 12px;
  border-radius: 30px;
  border: 1.5px solid rgba(245, 196, 105, 0.34);
  background: linear-gradient(155deg, #2d2318 0%, #16141a 46%, #0b0e14 100%);
  box-shadow:
    inset 0 2px 3px rgba(255, 224, 178, 0.16),
    inset 0 -3px 8px rgba(0, 0, 0, 0.72),
    0 24px 56px rgba(0, 0, 0, 0.65);
}

.slot-marquee {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
  padding: 10px 16px;
  border-radius: 18px;
  border: 1px solid rgba(245, 196, 105, 0.42);
  background:
    radial-gradient(320px 60px at 50% 50%, rgba(245, 196, 105, 0.22), rgba(20, 14, 10, 0.92));
  box-shadow: inset 0 1px 0 rgba(255, 232, 168, 0.25), 0 6px 18px rgba(0, 0, 0, 0.45);
}

.slot-marquee.won {
  border-color: var(--accent-gold-hi);
  animation: wz-win-burst 1.2s ease infinite;
}

.marquee-title {
  color: var(--accent-gold-hi);
  font-size: 13px;
  font-weight: 900;
  letter-spacing: 0.18em;
  text-shadow: 0 0 14px rgba(245, 196, 105, 0.6);
  text-align: center;
}

.bulb-row {
  display: flex;
  gap: 6px;
}

.bulb {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #ffe396;
  animation: wz-marquee-blink 1.1s infinite ease-in-out;
}

.slot-cabinet {
  display: flex;
  flex-direction: column;
  gap: 18px;
  padding: 20px 22px 22px;
  border-radius: 22px;
  border: 1px solid rgba(245, 196, 105, 0.2);
  background:
    radial-gradient(520px 260px at 50% 0%, rgba(245, 196, 105, 0.1), transparent 70%),
    linear-gradient(170deg, #161f29, #0b1016);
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
  padding: 4px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  color: var(--text-muted);
  font-size: 11px;
  font-weight: 800;
}

.led.lit {
  border-color: var(--accent-gold-hi);
  background: rgba(245, 196, 105, 0.24);
  color: var(--accent-gold-hi);
  box-shadow: 0 0 14px rgba(245, 196, 105, 0.45);
}

.turbo-switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 11px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--accent-gold-hi);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.turbo-switch input { accent-color: var(--accent-gold); }

/* 3D 圆柱转鼓视窗 */
.reel-bezel {
  position: relative;
  overflow: hidden;
  padding: 14px;
  border-radius: 22px;
  border: 2.5px solid rgba(245, 196, 105, 0.36);
  background: #06090e;
  box-shadow:
    inset 0 16px 36px rgba(0, 0, 0, 0.85),
    inset 0 -16px 36px rgba(0, 0, 0, 0.85),
    0 8px 24px rgba(0, 0, 0, 0.5);
  transition: border-color var(--dur-base) ease, box-shadow var(--dur-base) ease;
}

.reel-bezel.won {
  border-color: var(--accent-gold-hi);
  box-shadow:
    0 0 40px rgba(245, 196, 105, 0.32),
    inset 0 12px 32px rgba(0, 0, 0, 0.72);
}

.reel-drum-shade {
  position: absolute;
  inset: 0;
  z-index: 2;
  background: linear-gradient(
    180deg,
    rgba(0, 0, 0, 0.42) 0%,
    transparent 18%,
    transparent 82%,
    rgba(0, 0, 0, 0.46) 100%
  );
  pointer-events: none;
}

.reel-grid {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.reel-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.reel-cell {
  min-height: 112px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  border-radius: 14px;
  border: 1px solid rgba(35, 32, 24, 0.16);
  background: linear-gradient(180deg, #eae3cf 0%, #fffdf6 28%, #fffdf6 72%, #dfd6bc 100%);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.9),
    0 4px 12px rgba(0, 0, 0, 0.45);
  transition: transform var(--dur-fast) var(--ease-snappy), box-shadow var(--dur-fast) ease, border-color var(--dur-fast) ease;
}

.reel-cell.sym-wild {
  background: linear-gradient(180deg, #fce29c 0%, #fff7df 35%, #f7cf73 100%);
}
.reel-cell.sym-seven {
  background: linear-gradient(180deg, #ffd4d8 0%, #fff5f6 35%, #f8bfc5 100%);
}
.reel-cell.sym-diamond {
  background: linear-gradient(180deg, #d3ecff 0%, #f4faff 35%, #badfff 100%);
}

.reel-cell.spinning {
  animation: wz-reel-spin 180ms ease-in-out infinite;
}

.reel-cell.hit {
  border-color: var(--accent-gold-hi);
  box-shadow:
    0 0 0 2.5px var(--accent-gold-hi),
    0 0 28px rgba(245, 196, 105, 0.55);
  transform: scale(1.04);
  z-index: 3;
}

.cell-medallion {
  width: 54px;
  height: 54px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: radial-gradient(circle at 35% 30%, rgba(255, 255, 255, 0.9), rgba(210, 195, 165, 0.35));
  box-shadow: inset 0 2px 4px rgba(0, 0, 0, 0.12), 0 3px 8px rgba(0, 0, 0, 0.12);
}

.cell-emoji { font-size: 36px; line-height: 1; }
.cell-label { color: #3d3528; font-size: 11px; font-weight: 800; letter-spacing: 0.04em; }

.win-banner {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 13px 16px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  text-align: center;
}

.win-banner.win {
  border-color: var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  animation: wz-win-burst 1.4s ease;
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
  border: 1px solid var(--border-gold);
  background: rgba(245, 196, 105, 0.14);
  color: var(--accent-gold-hi);
  font-size: 11.5px;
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
