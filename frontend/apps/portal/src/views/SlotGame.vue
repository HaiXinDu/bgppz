<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import coinIcon from '../assets/coin.png'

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
  CHERRY: '🍒',
  LEMON: '🍋',
  BELL: '🔔',
  CLOVER: '🍀',
  DIAMOND: '💎',
  SEVEN: '7️⃣',
  WILD: '👑'
}

const DEFAULT_LABELS: Record<string, string> = {
  CHERRY: '樱桃',
  LEMON: '柠檬',
  BELL: '金铃',
  CLOVER: '四叶草',
  DIAMOND: '蓝钻',
  SEVEN: '幸运7',
  WILD: '百搭王冠'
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
const verifyStatus = ref<Record<string, string>>({})
const timers: number[] = []

const loggedIn = computed(() => isLoggedIn() && !!authState.user)

const symbolMap = computed(() => {
  const map: Record<string, PaytableItem> = {}
  for (const item of config.value?.paytable ?? []) {
    map[item.code] = item
  }
  return map
})

const winningCellSet = computed(() => {
  const set = new Set<string>()
  if (spinningCols.value.some(Boolean)) return set
  for (const line of lastResult.value?.winLines ?? []) {
    for (const [r, c] of line.cells) {
      set.add(`${r}-${c}`)
    }
  }
  return set
})

function iconOf(code: string): string {
  return symbolMap.value[code]?.icon ?? DEFAULT_ICONS[code] ?? code
}

function labelOf(code: string): string {
  return symbolMap.value[code]?.label ?? DEFAULT_LABELS[code] ?? code
}

function createReqId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `slot-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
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
    try {
      const [me, spins] = await Promise.all([
        http<{ coin: number }>('/api/auth/me'),
        http<SlotSpinResponse[]>('/api/slot/history?limit=15')
      ])
      updateCoinBalance(me.coin)
      history.value = spins
      if (spins.length && spins[0].grid?.length === 3) {
        grid.value = spins[0].grid
      }
    } catch {
      // keep silent if history fails
    }
  }
}

function clearTimers() {
  while (timers.length) {
    const id = timers.pop()
    if (id !== undefined) window.clearTimeout(id)
  }
}

async function doSpin() {
  if (!loggedIn.value) {
    router.push({ path: '/login', query: { redirect: '/games/slot' } })
    return
  }
  if (spinning.value) return
  if (config.value && !config.value.enabled) {
    error.value = '幸运老虎机当前维护中，请稍后再试'
    return
  }

  error.value = ''
  spinning.value = true
  lastResult.value = null
  spinningCols.value = [true, true, true]

  try {
    const result = await http<SlotSpinResponse>('/api/slot/spin', {
      body: {
        betAmount: betAmount.value,
        clientReqId: createReqId()
      }
    })

    if (turbo.value) {
      grid.value = result.grid
      spinningCols.value = [false, false, false]
      finishSpin(result)
      return
    }

    const colDelays = [300, 480, 660]
    colDelays.forEach((delay, col) => {
      const t = window.setTimeout(() => {
        const nextGrid = grid.value.map((row) => [...row])
        for (let r = 0; r < 3; r++) {
          nextGrid[r][col] = result.grid[r][col]
        }
        grid.value = nextGrid
        const nextCols = [...spinningCols.value]
        nextCols[col] = false
        spinningCols.value = nextCols
        if (col === 2) {
          finishSpin(result)
        }
      }, delay)
      timers.push(t)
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
  history.value = [result, ...history.value].slice(0, 15)
  spinning.value = false
}

async function verifySeed(item: SlotSpinResponse) {
  if (!window.crypto?.subtle) {
    verifyStatus.value[item.spinId] = '当前浏览器上下文不支持 WebCrypto SHA-256（需 HTTPS 或 localhost）'
    return
  }
  try {
    const hex = item.serverSeed.trim()
    const bytes = new Uint8Array(hex.length / 2)
    for (let i = 0; i < bytes.length; i++) {
      bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16)
    }
    const digest = await window.crypto.subtle.digest('SHA-256', bytes)
    const computed = Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
    verifyStatus.value[item.spinId] =
      computed.toLowerCase() === item.seedCommit.toLowerCase()
        ? '✓ 哈希一致：SHA-256(serverSeed) == seedCommit'
        : '✗ 哈希不一致'
  } catch {
    verifyStatus.value[item.spinId] = '校验失败'
  }
}

function formatDate(value: string | null): string {
  if (!value) return '刚刚'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return value.replace('T', ' ').slice(5, 16)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

onMounted(loadInitial)
onUnmounted(clearTimers)
</script>

<template>
  <section class="slot-page">
    <header class="page-head">
      <div>
        <p class="eyebrow">ARCADE · 3×3 FIVE-LINE SLOT</p>
        <h1>幸运老虎机</h1>
        <p class="lede">
          与斗地主共用同一蛙币账户。每局先计算承诺哈希，支持开奖后随时核验种子。
        </p>
      </div>
      <div class="head-actions">
        <router-link class="ghost-link" to="/history">查看战绩与流水</router-link>
        <router-link class="ghost-link" to="/">返回大厅</router-link>
      </div>
    </header>

    <div class="slot-layout">
      <main class="cabinet">
        <div class="cabinet-top">
          <div class="stat-chip">
            <span>当前余额</span>
            <strong><img :src="coinIcon" class="coin-icon" alt="" />{{ loggedIn ? (authState.user?.coin ?? 0) : '未登录' }}</strong>
          </div>
          <div class="stat-chip">
            <span>赔付线数</span>
            <strong>{{ config?.lines ?? 5 }} 线固定</strong>
          </div>
          <div class="stat-chip">
            <span>单线返奖率</span>
            <strong>{{ config?.theoreticalRtp ?? 95.63 }}%</strong>
          </div>
          <label class="turbo-toggle">
            <input v-model="turbo" type="checkbox" />
            <span>极速模式</span>
          </label>
        </div>

        <div v-if="config && !config.enabled" class="maintenance-banner" role="alert">
          当前游戏已被管理员暂停开放，请稍后再来或先体验其他玩法。
        </div>

        <div class="reel-stage" :class="{ won: !spinning && (lastResult?.payoutAmount ?? 0) > 0 }">
          <div v-for="(row, rIdx) in grid" :key="rIdx" class="reel-row">
            <div
              v-for="(symbol, cIdx) in row"
              :key="`${rIdx}-${cIdx}`"
              class="reel-cell"
              :class="{
                spinning: spinningCols[cIdx],
                hit: winningCellSet.has(`${rIdx}-${cIdx}`)
              }"
            >
              <span class="cell-icon">{{ iconOf(symbol) }}</span>
              <span class="cell-label">{{ labelOf(symbol) }}</span>
            </div>
          </div>
        </div>

        <div class="outcome-bar">
          <template v-if="spinning">
            <span class="outcome-idle">滚轮旋转中，祝你好运…</span>
          </template>
          <template v-else-if="lastResult && lastResult.payoutAmount > 0">
            <div class="outcome-win">
              <strong>恭喜中奖 +{{ lastResult.payoutAmount }} 蛙币</strong>
              <span>总倍数 ×{{ lastResult.multiplier }} · 净收益 {{ lastResult.netAmount >= 0 ? '+' : '' }}{{ lastResult.netAmount }}</span>
            </div>
            <div class="win-pills">
              <span v-for="line in lastResult.winLines" :key="line.lineIndex" class="win-pill">
                {{ line.lineName }} · {{ iconOf(line.symbol) }}×{{ line.count }} (+{{ line.payout }})
              </span>
            </div>
          </template>
          <template v-else-if="lastResult">
            <span class="outcome-miss">本局未中奖（-{{ lastResult.betAmount }} 蛙币），换个节奏再试一次</span>
          </template>
          <template v-else>
            <span class="outcome-idle">任意横线或对角线连成 3 个相同图标（含百搭👑）即可获奖</span>
          </template>
        </div>

        <div class="controls">
          <div class="bet-row">
            <span class="bet-label">选择单局下注（均分 5 线）</span>
            <div class="bet-pills">
              <button
                v-for="amount in config?.betPresets ?? [10, 25, 50, 100, 250, 500]"
                :key="amount"
                type="button"
                class="bet-pill"
                :class="{ active: betAmount === amount }"
                :disabled="spinning"
                @click="betAmount = amount"
              >
                {{ amount }}
              </button>
            </div>
          </div>

          <button
            type="button"
            class="spin-btn"
            :disabled="spinning || (config !== null && !config.enabled)"
            @click="doSpin"
          >
            {{ !loggedIn ? '登录后开转' : spinning ? '旋转中…' : `开始旋转 · 消耗 ${betAmount} 蛙币` }}
          </button>
        </div>

        <p v-if="error" class="error-box" role="alert">
          {{ error }}
          <router-link v-if="error.includes('不足')" to="/recharge" class="inline-link">去充值 ↗</router-link>
        </p>

        <section v-if="loggedIn" class="history-box">
          <header class="box-head">
            <h3>最近旋转记录</h3>
            <span>共 {{ history.length }} 条</span>
          </header>
          <p v-if="!history.length" class="empty">还没有游玩记录，点击上方按钮转一局试试。</p>
          <ul v-else class="spin-list">
            <li v-for="item in history" :key="item.spinId">
              <div class="spin-main">
                <span class="spin-time">{{ formatDate(item.createdAt) }}</span>
                <span class="spin-mini-grid">
                  <template v-for="(r, ri) in item.grid" :key="ri">
                    <span>{{ r.map(iconOf).join('') }}</span>
                  </template>
                </span>
                <span class="spin-bet">押 {{ item.betAmount }}</span>
                <span class="spin-pay" :class="{ win: item.payoutAmount > 0, lose: item.payoutAmount === 0 }">
                  {{ item.payoutAmount > 0 ? `+${item.payoutAmount}` : `-${item.betAmount}` }}
                </span>
                <button
                  type="button"
                  class="verify-toggle"
                  @click="verifyOpenId = verifyOpenId === item.spinId ? null : item.spinId"
                >
                  {{ verifyOpenId === item.spinId ? '收起' : '公平验证' }}
                </button>
              </div>
              <div v-if="verifyOpenId === item.spinId" class="verify-drawer">
                <p><strong>Commit：</strong><code>{{ item.seedCommit }}</code></p>
                <p><strong>Seed：</strong><code>{{ item.serverSeed }}</code></p>
                <div class="verify-actions">
                  <button type="button" class="mini-verify" @click="verifySeed(item)">本地核验 SHA-256</button>
                  <span v-if="verifyStatus[item.spinId]" class="verify-msg">{{ verifyStatus[item.spinId] }}</span>
                </div>
              </div>
            </li>
          </ul>
        </section>
      </main>

      <aside class="sidebar">
        <section class="panel">
          <h3>赔率表（单线倍数）</h3>
          <p class="panel-sub">单线投注 = 总下注 ÷ 5；👑 可替代任意图标组成 3 连线。</p>
          <ul class="paytable">
            <li v-for="item in config?.paytable ?? []" :key="item.code">
              <span class="pt-icon">{{ item.icon }}</span>
              <span class="pt-name">{{ item.label }}</span>
              <span class="pt-mult">
                3连 <b>×{{ item.payout3 }}</b>
                <small v-if="item.payout2 > 0"> · 前2连 ×{{ item.payout2 }}</small>
              </span>
            </li>
          </ul>
        </section>

        <section class="panel">
          <h3>5 条中奖线</h3>
          <div class="payline-grid">
            <div v-for="line in config?.paylines ?? []" :key="line.lineIndex" class="payline-card">
              <span>{{ line.lineIndex }}. {{ line.lineName }}</span>
              <div class="mini-3x3">
                <i
                  v-for="idx in 9"
                  :key="idx"
                  :class="{
                    on: line.cells.some(([r, c]) => r * 3 + c === idx - 1)
                  }"
                ></i>
              </div>
            </div>
          </div>
          <p class="cap-note">
            下注限额：{{ config?.minBet ?? 10 }} ~ {{ config?.maxBet ?? 500 }} 蛙币<br />
            单局最高赔付封顶：{{ config?.maxPayout ?? 100000 }} 蛙币
          </p>
        </section>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.slot-page { padding: 40px 0 36px; }
.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 26px; }
.eyebrow { margin: 0 0 8px; color: var(--gold); font-size: 10px; letter-spacing: 0.2em; }
h1 { margin: 0; font-size: clamp(30px, 4.2vw, 42px); letter-spacing: -0.04em; }
.lede { margin: 8px 0 0; color: var(--muted); font-size: 12.5px; }
.head-actions { display: flex; gap: 10px; flex-wrap: wrap; }
.ghost-link {
  padding: 8px 14px; border: 1px solid var(--line-strong); border-radius: 8px;
  color: #d2ddd7; font-size: 12px; text-decoration: none;
}
.ghost-link:hover { border-color: var(--gold); color: var(--gold-hi); }

.slot-layout { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(270px, 0.8fr); gap: 24px; align-items: start; }
.cabinet {
  padding: 24px; border: 1px solid rgba(232, 189, 112, 0.24); border-radius: 16px;
  background: linear-gradient(155deg, #131f26 0%, #0d151b 100%);
  box-shadow: 0 24px 60px rgba(0, 0, 0, 0.35);
}
.cabinet-top { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; margin-bottom: 18px; }
.stat-chip {
  padding: 8px 12px; border: 1px solid var(--line); border-radius: 9px; background: rgba(255, 255, 255, 0.03);
}
.stat-chip span { display: block; color: var(--faint); font-size: 10px; }
.stat-chip strong { display: inline-flex; align-items: center; gap: 4px; margin-top: 2px; color: var(--gold-hi); font-size: 13px; font-variant-numeric: tabular-nums; }
.coin-icon { width: 14px; height: 14px; }
.turbo-toggle {
  margin-left: auto; display: inline-flex; align-items: center; gap: 6px;
  color: var(--muted); font-size: 12px; cursor: pointer;
}
.turbo-toggle input { accent-color: var(--gold); }

.maintenance-banner {
  margin-bottom: 16px; padding: 11px 14px; border: 1px solid rgba(240, 133, 124, 0.4);
  border-radius: 9px; background: rgba(180, 35, 24, 0.14); color: #f4a49d; font-size: 12.5px;
}

.reel-stage {
  display: flex; flex-direction: column; gap: 10px; padding: 16px;
  border: 1px solid rgba(232, 189, 112, 0.25); border-radius: 14px;
  background: radial-gradient(circle at 50% 0%, rgba(232, 189, 112, 0.1), rgba(7, 11, 15, 0.92));
}
.reel-stage.won { border-color: var(--gold-hi); box-shadow: 0 0 28px rgba(232, 189, 112, 0.18); }
.reel-row { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.reel-cell {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 4px;
  min-height: 98px; border: 1px solid var(--line); border-radius: 11px;
  background: rgba(18, 28, 35, 0.92); transition: transform 180ms ease, border-color 180ms ease, box-shadow 180ms ease;
}
.reel-cell.spinning {
  animation: reelPulse 220ms ease-in-out infinite alternate;
  border-color: rgba(232, 189, 112, 0.45);
}
.reel-cell.hit {
  border-color: var(--gold-hi);
  background: linear-gradient(155deg, rgba(232, 189, 112, 0.22), rgba(23, 75, 58, 0.45));
  box-shadow: inset 0 0 18px rgba(232, 189, 112, 0.22);
  transform: scale(1.02);
}
.cell-icon { font-size: 36px; line-height: 1; }
.cell-label { color: var(--muted); font-size: 11px; }

@keyframes reelPulse {
  from { transform: translateY(-2px); opacity: 0.72; }
  to { transform: translateY(2px); opacity: 1; }
}

.outcome-bar {
  margin-top: 14px; padding: 12px 14px; border: 1px solid var(--line); border-radius: 10px;
  background: rgba(255, 255, 255, 0.025); min-height: 48px; display: flex; flex-direction: column; justify-content: center; gap: 8px;
}
.outcome-idle { color: var(--muted); font-size: 12px; }
.outcome-miss { color: #d5a39e; font-size: 12px; }
.outcome-win { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; }
.outcome-win strong { color: var(--gold-hi); font-size: 14.5px; }
.outcome-win span { color: var(--mint); font-size: 12px; }
.win-pills { display: flex; flex-wrap: wrap; gap: 6px; }
.win-pill {
  padding: 3px 9px; border: 1px solid rgba(232, 189, 112, 0.36); border-radius: 999px;
  background: rgba(232, 189, 112, 0.1); color: var(--gold-hi); font-size: 11px;
}

.controls { margin-top: 18px; display: flex; flex-direction: column; gap: 14px; }
.bet-row { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; }
.bet-label { color: var(--muted); font-size: 12px; }
.bet-pills { display: flex; flex-wrap: wrap; gap: 7px; }
.bet-pill {
  min-width: 48px; height: 34px; padding: 0 11px; border: 1px solid var(--line-strong); border-radius: 8px;
  background: rgba(255, 255, 255, 0.03); color: var(--text); font-size: 12.5px; font-variant-numeric: tabular-nums; cursor: pointer;
}
.bet-pill.active { border-color: var(--gold-hi); background: var(--gold-hi); color: var(--ink); font-weight: 700; }
.bet-pill:disabled { opacity: 0.5; cursor: not-allowed; }
.spin-btn {
  width: 100%; height: 50px; border: 1px solid var(--gold-hi); border-radius: 10px;
  background: linear-gradient(135deg, #f2d49a, #cf9448); color: #24190a; font-size: 15px; font-weight: 750; cursor: pointer;
}
.spin-btn:hover:not(:disabled) { filter: brightness(1.06); }
.spin-btn:disabled { opacity: 0.55; cursor: not-allowed; }

.error-box {
  margin: 12px 0 0; padding: 10px 13px; border: 1px solid rgba(240, 133, 124, 0.35);
  border-radius: 8px; background: rgba(180, 35, 24, 0.12); color: #f0857c; font-size: 12.5px;
}
.inline-link { margin-left: 10px; color: var(--gold-hi); text-decoration: underline; }

.history-box { margin-top: 22px; padding-top: 18px; border-top: 1px solid var(--line); }
.box-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.box-head h3 { margin: 0; font-size: 13px; }
.box-head span { color: var(--faint); font-size: 11px; }
.empty { color: var(--faint); font-size: 12px; margin: 8px 0; }
.spin-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.spin-list li { border: 1px solid var(--line); border-radius: 9px; background: rgba(255, 255, 255, 0.02); padding: 9px 12px; }
.spin-main { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 12px; }
.spin-time { color: var(--faint); font-size: 11px; font-variant-numeric: tabular-nums; }
.spin-mini-grid { display: inline-flex; gap: 6px; font-size: 13px; }
.spin-bet { margin-left: auto; color: var(--muted); font-variant-numeric: tabular-nums; }
.spin-pay { min-width: 58px; text-align: right; font-weight: 700; font-variant-numeric: tabular-nums; }
.spin-pay.win { color: var(--mint); }
.spin-pay.lose { color: #f0857c; }
.verify-toggle {
  padding: 3px 8px; border: 1px solid var(--line-strong); border-radius: 6px;
  background: transparent; color: var(--muted); font-size: 11px; cursor: pointer;
}
.verify-toggle:hover { color: var(--gold-hi); border-color: var(--gold); }
.verify-drawer {
  margin-top: 8px; padding-top: 8px; border-top: 1px dashed var(--line); font-size: 11px; color: var(--muted);
}
.verify-drawer p { margin: 4px 0; word-break: break-all; }
.verify-drawer code { color: #d5e2dc; }
.verify-actions { display: flex; align-items: center; gap: 10px; margin-top: 6px; flex-wrap: wrap; }
.mini-verify {
  padding: 4px 10px; border: 1px solid rgba(232, 189, 112, 0.45); border-radius: 6px;
  background: rgba(232, 189, 112, 0.1); color: var(--gold-hi); font-size: 11px; cursor: pointer;
}
.verify-msg { color: var(--mint); }

.sidebar { display: flex; flex-direction: column; gap: 14px; }
.panel { padding: 18px; border: 1px solid var(--line); border-radius: 12px; background: rgba(17, 26, 32, 0.85); }
.panel h3 { margin: 0 0 6px; font-size: 13.5px; }
.panel-sub { margin: 0 0 12px; color: var(--faint); font-size: 11px; line-height: 1.5; }
.paytable { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 7px; }
.paytable li { display: flex; align-items: center; gap: 8px; padding: 7px 10px; border-radius: 8px; background: rgba(255, 255, 255, 0.025); font-size: 12px; }
.pt-icon { font-size: 18px; }
.pt-name { color: var(--text); }
.pt-mult { margin-left: auto; color: var(--gold-hi); font-variant-numeric: tabular-nums; }
.pt-mult small { color: var(--muted); font-size: 10.5px; }

.payline-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin-top: 10px; }
.payline-card {
  display: flex; align-items: center; justify-content: space-between; padding: 8px 10px;
  border: 1px solid var(--line); border-radius: 8px; font-size: 11px; color: var(--muted);
}
.mini-3x3 { display: grid; grid-template-columns: repeat(3, 6px); gap: 2px; }
.mini-3x3 i { width: 6px; height: 6px; border-radius: 1px; background: rgba(255, 255, 255, 0.12); display: block; }
.mini-3x3 i.on { background: var(--gold); }
.cap-note { margin: 12px 0 0; color: var(--faint); font-size: 11px; line-height: 1.6; }

@media (max-width: 860px) {
  .slot-layout { grid-template-columns: 1fr; }
  .page-head { flex-direction: column; align-items: flex-start; }
}
</style>
