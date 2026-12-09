<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { authState, isLoggedIn, updateCoinBalance } from '../lib/auth'
import { ApiError, http } from '../lib/http'
import coinIcon from '../assets/coin.png'

interface PrizeTierView {
  level: number
  label: string
  rule: string
  multiplier: number
}

interface IssueView {
  issueId: string
  issueNo: string
  status: string
  openAtMs: number | null
  closeAtMs: number | null
  drawAtMs: number | null
  settledAtMs: number | null
  openAt: string | null
  closeAt: string | null
  drawAt: string | null
  settledAt: string | null
  seedCommit: string
  serverSeed: string | null
  redBalls: number[]
  blueBall: number | null
  ticketCount: number
  totalBet: number
  totalPayout: number
  winnerCount: number
}

interface LotteryConfigView {
  gameCode: string
  name: string
  enabled: boolean
  unitPrice: number
  minBet: number
  maxBet: number
  maxPayout: number
  issueSeconds: number
  closeBeforeSeconds: number
  serverTimeMs: number
  prizeTiers: PrizeTierView[]
  currentIssue: IssueView | null
}

interface TicketView {
  ticketId: string
  issueId: string
  issueNo: string
  redBalls: number[]
  blueBall: number
  multiple: number
  betAmount: number
  status: string
  prizeLevel: number
  prizeName: string
  redHits: number
  blueHit: boolean
  payoutAmount: number
  balanceAfter: number | null
  createdAt: string | null
  settledAt: string | null
}

const router = useRouter()
const config = ref<LotteryConfigView | null>(null)
const recentIssues = ref<IssueView[]>([])
const myTickets = ref<TicketView[]>([])
const selectedReds = ref<number[]>([])
const selectedBlue = ref<number | null>(null)
const multiple = ref(1)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const clockOffsetMs = ref(0)
const nowMs = ref(Date.now())
const verifyOpenId = ref<string | null>(null)
const verifyStatus = ref<Record<string, string>>({})
let tickTimer: number | undefined
let pollTimer: number | undefined
let drawRefreshTriggeredFor = ''

const loggedIn = computed(() => isLoggedIn() && !!authState.user)
const currentIssue = computed(() => config.value?.currentIssue ?? null)

const multipleOptions = computed(() => {
  const unit = config.value?.unitPrice ?? 10
  const maxBet = config.value?.maxBet ?? 500
  const minBet = config.value?.minBet ?? 10
  return [1, 2, 5, 10, 20, 50].filter((m) => m * unit >= minBet && m * unit <= maxBet)
})

const betAmount = computed(() => (config.value?.unitPrice ?? 10) * multiple.value)

const closeRemainSec = computed(() => {
  const closeAt = currentIssue.value?.closeAtMs
  if (!closeAt) return 0
  return Math.max(0, Math.ceil((closeAt - nowMs.value) / 1000))
})

const drawRemainSec = computed(() => {
  const drawAt = currentIssue.value?.drawAtMs
  if (!drawAt) return 0
  return Math.max(0, Math.ceil((drawAt - nowMs.value) / 1000))
})

const isClosedForBet = computed(() => {
  if (!currentIssue.value || currentIssue.value.status !== 'OPEN') return true
  return closeRemainSec.value <= 0
})

const canSubmit = computed(() => {
  return (
    !busy.value &&
    !!config.value?.enabled &&
    !isClosedForBet.value &&
    selectedReds.value.length === 6 &&
    selectedBlue.value !== null
  )
})

function pad2(n: number): string {
  return String(n).padStart(2, '0')
}

function formatDuration(sec: number): string {
  const m = Math.floor(sec / 60)
  const s = sec % 60
  return `${pad2(m)}:${pad2(s)}`
}

function toggleRed(n: number) {
  error.value = ''
  const idx = selectedReds.value.indexOf(n)
  if (idx >= 0) {
    selectedReds.value = selectedReds.value.filter((v) => v !== n)
  } else if (selectedReds.value.length < 6) {
    selectedReds.value = [...selectedReds.value, n].sort((a, b) => a - b)
  }
}

function selectBlue(n: number) {
  error.value = ''
  selectedBlue.value = selectedBlue.value === n ? null : n
}

function randomPick() {
  error.value = ''
  const pool = Array.from({ length: 33 }, (_, i) => i + 1)
  for (let i = pool.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1))
    ;[pool[i], pool[j]] = [pool[j], pool[i]]
  }
  selectedReds.value = pool.slice(0, 6).sort((a, b) => a - b)
  selectedBlue.value = Math.floor(Math.random() * 16) + 1
}

function clearPick() {
  selectedReds.value = []
  selectedBlue.value = null
  error.value = ''
}

function createReqId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `lot-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

async function loadData(silent = false) {
  try {
    const [cfg, issues] = await Promise.all([
      http<LotteryConfigView>('/api/lottery/config'),
      http<IssueView[]>('/api/lottery/issues?limit=10')
    ])
    config.value = cfg
    recentIssues.value = issues
    clockOffsetMs.value = cfg.serverTimeMs - Date.now()
    nowMs.value = Date.now() + clockOffsetMs.value
    if (multipleOptions.value.length && !multipleOptions.value.includes(multiple.value)) {
      multiple.value = multipleOptions.value[0]
    }
  } catch (e) {
    if (!silent) {
      error.value = e instanceof ApiError ? e.message : '加载双色球信息失败'
    }
  }

  if (loggedIn.value) {
    try {
      const [me, tickets] = await Promise.all([
        http<{ coin: number }>('/api/auth/me'),
        http<TicketView[]>('/api/lottery/tickets?limit=20')
      ])
      updateCoinBalance(me.coin)
      myTickets.value = tickets
    } catch {
      // ignore silent refresh error
    }
  }
}

async function buyTicket() {
  if (!loggedIn.value) {
    router.push({ path: '/login', query: { redirect: '/games/lottery' } })
    return
  }
  if (selectedReds.value.length !== 6 || selectedBlue.value === null) {
    error.value = '请先选满 6 个红球和 1 个蓝球'
    return
  }
  error.value = ''
  notice.value = ''
  busy.value = true
  try {
    const ticket = await http<TicketView>('/api/lottery/tickets', {
      body: {
        redBalls: selectedReds.value,
        blueBall: selectedBlue.value,
        multiple: multiple.value,
        clientReqId: createReqId()
      }
    })
    if (ticket.balanceAfter !== null && ticket.balanceAfter !== undefined) {
      updateCoinBalance(ticket.balanceAfter)
    }
    notice.value = `第 ${ticket.issueNo} 期投注成功（${ticket.multiple} 倍，扣除 ${ticket.betAmount} 蛙币）`
    myTickets.value = [ticket, ...myTickets.value].slice(0, 20)
    await loadData(true)
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '投注失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

async function verifySeed(issue: IssueView) {
  if (!issue.serverSeed) return
  if (!window.crypto?.subtle) {
    verifyStatus.value[issue.issueId] = '当前浏览器上下文不支持 WebCrypto SHA-256（需 HTTPS 或 localhost）'
    return
  }
  try {
    const hex = issue.serverSeed.trim()
    const bytes = new Uint8Array(hex.length / 2)
    for (let i = 0; i < bytes.length; i++) {
      bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16)
    }
    const digest = await window.crypto.subtle.digest('SHA-256', bytes)
    const computed = Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('')
    verifyStatus.value[issue.issueId] =
      computed.toLowerCase() === issue.seedCommit.toLowerCase()
        ? '✓ 哈希一致：开奖号码由开售前公示的种子派生'
        : '✗ 哈希不一致'
  } catch {
    verifyStatus.value[issue.issueId] = '校验失败'
  }
}

function formatDate(value: string | null): string {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return value.replace('T', ' ').slice(5, 16)
  return `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`
}

onMounted(() => {
  loadData()
  tickTimer = window.setInterval(() => {
    nowMs.value = Date.now() + clockOffsetMs.value
    const issueNo = currentIssue.value?.issueNo
    if (issueNo && drawRemainSec.value === 0 && drawRefreshTriggeredFor !== issueNo) {
      drawRefreshTriggeredFor = issueNo
      window.setTimeout(() => loadData(true), 2200)
    }
  }, 1000)
  pollTimer = window.setInterval(() => loadData(true), 12000)
})

onUnmounted(() => {
  if (tickTimer) window.clearInterval(tickTimer)
  if (pollTimer) window.clearInterval(pollTimer)
})
</script>

<template>
  <section class="lottery-page">
    <header class="page-head">
      <div>
        <p class="eyebrow">PROVABLY FAIR · SCHEDULED LOTTERY</p>
        <h1>幸运双色球</h1>
        <p class="lede">
          6 红（01–33）+ 1 蓝（01–16），开售前公开种子哈希，到点自动开奖并批量派奖至统一蛙币账户。
        </p>
      </div>
      <div class="head-actions">
        <router-link class="ghost-link" to="/history">查看战绩与流水</router-link>
        <router-link class="ghost-link" to="/">返回大厅</router-link>
      </div>
    </header>

    <section v-if="currentIssue" class="issue-banner">
      <div class="issue-main">
        <span class="issue-tag">第 {{ currentIssue.issueNo }} 期</span>
        <strong v-if="!isClosedForBet" class="countdown">距封盘 {{ formatDuration(closeRemainSec) }}</strong>
        <strong v-else class="countdown closing">已封盘 · 开奖倒计时 {{ drawRemainSec }}s</strong>
        <span class="pool-info">本期已投 {{ currentIssue.ticketCount }} 注 · 累计 {{ currentIssue.totalBet }} 蛙币</span>
      </div>
      <div class="issue-commit">
        <span>当前余额 <img :src="coinIcon" class="coin-icon" alt="" /><b>{{ loggedIn ? (authState.user?.coin ?? 0) : '未登录' }}</b></span>
        <span class="commit-text" :title="currentIssue.seedCommit">承诺哈希 {{ currentIssue.seedCommit.slice(0, 16) }}…</span>
      </div>
    </section>

    <div v-if="config && !config.enabled" class="maintenance-banner" role="alert">
      幸运双色球当前维护暂停中，请稍后再试或先体验其他玩法。
    </div>

    <div class="lottery-layout">
      <main class="picker-panel">
        <div class="picker-head">
          <div>
            <h2>自选 / 机选号码</h2>
            <p class="picker-sub">
              已选红球 <b>{{ selectedReds.length }}/6</b> · 蓝球 <b>{{ selectedBlue ? pad2(selectedBlue) : '未选' }}</b>
            </p>
          </div>
          <div class="quick-btns">
            <button type="button" class="mini-btn" @click="randomPick">机选一注</button>
            <button type="button" class="mini-btn" @click="clearPick">清空重选</button>
          </div>
        </div>

        <div class="ball-section">
          <p class="ball-title red">红球区（选 6 个）</p>
          <div class="ball-grid red-grid">
            <button
              v-for="n in 33"
              :key="`r-${n}`"
              type="button"
              class="ball red"
              :class="{ selected: selectedReds.includes(n) }"
              :disabled="!selectedReds.includes(n) && selectedReds.length >= 6"
              @click="toggleRed(n)"
            >
              {{ pad2(n) }}
            </button>
          </div>
        </div>

        <div class="ball-section">
          <p class="ball-title blue">蓝球区（选 1 个）</p>
          <div class="ball-grid blue-grid">
            <button
              v-for="n in 16"
              :key="`b-${n}`"
              type="button"
              class="ball blue"
              :class="{ selected: selectedBlue === n }"
              @click="selectBlue(n)"
            >
              {{ pad2(n) }}
            </button>
          </div>
        </div>

        <div class="bet-bar">
          <div class="mult-group">
            <span>投注倍数</span>
            <button
              v-for="m in multipleOptions"
              :key="m"
              type="button"
              class="mult-pill"
              :class="{ active: multiple === m }"
              @click="multiple = m"
            >
              {{ m }}倍
            </button>
          </div>

          <button
            type="button"
            class="buy-btn"
            :disabled="loggedIn ? !canSubmit : false"
            @click="buyTicket"
          >
            {{
              !loggedIn
                ? '登录后投注'
                : busy
                  ? '提交中…'
                  : isClosedForBet
                    ? '本期封盘开奖中…'
                    : `确认投注 · ${betAmount} 蛙币`
            }}
          </button>
        </div>

        <p v-if="notice" class="notice-ok">{{ notice }}</p>
        <p v-if="error" class="error-box" role="alert">
          {{ error }}
          <router-link v-if="error.includes('不足')" to="/recharge" class="inline-link">去充值 ↗</router-link>
        </p>

        <section v-if="loggedIn" class="tickets-box">
          <header class="box-head">
            <h3>我的投注记录</h3>
            <span>最近 {{ myTickets.length }} 注</span>
          </header>
          <p v-if="!myTickets.length" class="empty">还没有双色球投注记录，选一组号码试试运气吧。</p>
          <ul v-else class="ticket-list">
            <li v-for="t in myTickets" :key="t.ticketId">
              <div class="ticket-top">
                <span class="t-issue">{{ t.issueNo }} 期</span>
                <span class="t-balls">
                  <i v-for="r in t.redBalls" :key="r" class="dot red">{{ pad2(r) }}</i>
                  <i class="dot blue">{{ pad2(t.blueBall) }}</i>
                </span>
                <span class="t-meta">{{ t.multiple }}倍 · {{ t.betAmount }}币</span>
                <span
                  class="t-status"
                  :class="{
                    won: t.status === 'WON',
                    lost: t.status === 'LOST',
                    pending: t.status === 'PENDING'
                  }"
                >
                  {{
                    t.status === 'PENDING'
                      ? '待开奖'
                      : t.status === 'WON'
                        ? `${t.prizeName} +${t.payoutAmount}`
                        : `未中奖 (${t.redHits}+${t.blueHit ? 1 : 0})`
                  }}
                </span>
              </div>
            </li>
          </ul>
        </section>
      </main>

      <aside class="sidebar">
        <section class="panel">
          <h3>近期开奖与公平验证</h3>
          <p v-if="!recentIssues.length" class="empty">暂无已开奖期号，等待首期开奖。</p>
          <ul v-else class="issue-history">
            <li v-for="item in recentIssues" :key="item.issueId">
              <div class="ih-head">
                <strong>{{ item.issueNo }} 期</strong>
                <span>{{ formatDate(item.settledAt) }}</span>
              </div>
              <div class="t-balls">
                <i v-for="r in item.redBalls" :key="r" class="dot red">{{ pad2(r) }}</i>
                <i v-if="item.blueBall" class="dot blue">{{ pad2(item.blueBall) }}</i>
              </div>
              <div class="ih-foot">
                <span>共 {{ item.ticketCount }} 注 · 派奖 {{ item.totalPayout }}</span>
                <button
                  type="button"
                  class="verify-toggle"
                  @click="verifyOpenId = verifyOpenId === item.issueId ? null : item.issueId"
                >
                  {{ verifyOpenId === item.issueId ? '收起' : '公平验证' }}
                </button>
              </div>
              <div v-if="verifyOpenId === item.issueId" class="verify-drawer">
                <p><strong>Commit：</strong><code>{{ item.seedCommit }}</code></p>
                <p><strong>Seed：</strong><code>{{ item.serverSeed }}</code></p>
                <div class="verify-actions">
                  <button type="button" class="mini-verify" @click="verifySeed(item)">本地核验 SHA-256</button>
                  <span v-if="verifyStatus[item.issueId]" class="verify-msg">{{ verifyStatus[item.issueId] }}</span>
                </div>
              </div>
            </li>
          </ul>
        </section>

        <section class="panel">
          <h3>固定赔率奖级</h3>
          <p class="panel-sub">单注 {{ config?.unitPrice ?? 10 }} 蛙币，中奖按单注投注额 × 倍数派奖（单注封顶 {{ config?.maxPayout ?? 500000 }} 蛙币）。</p>
          <ul class="tier-list">
            <li v-for="tier in config?.prizeTiers ?? []" :key="tier.level">
              <span class="tier-name">{{ tier.label }}</span>
              <span class="tier-rule">{{ tier.rule }}</span>
              <b class="tier-mult">×{{ tier.multiplier }}</b>
            </li>
          </ul>
        </section>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.lottery-page { padding: 40px 0 36px; }
.page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 22px; }
.eyebrow { margin: 0 0 8px; color: var(--gold); font-size: 10px; letter-spacing: 0.2em; }
h1 { margin: 0; font-size: clamp(30px, 4.2vw, 42px); letter-spacing: -0.04em; }
.lede { margin: 8px 0 0; color: var(--muted); font-size: 12.5px; }
.head-actions { display: flex; gap: 10px; flex-wrap: wrap; }
.ghost-link {
  padding: 8px 14px; border: 1px solid var(--line-strong); border-radius: 8px;
  color: #d2ddd7; font-size: 12px; text-decoration: none;
}
.ghost-link:hover { border-color: var(--gold); color: var(--gold-hi); }

.issue-banner {
  display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 14px;
  margin-bottom: 20px; padding: 15px 20px;
  border: 1px solid rgba(232, 189, 112, 0.28); border-radius: 14px;
  background: linear-gradient(125deg, rgba(23, 34, 41, 0.95), rgba(17, 36, 31, 0.9));
}
.issue-main { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; }
.issue-tag {
  padding: 4px 10px; border: 1px solid rgba(232, 189, 112, 0.45); border-radius: 999px;
  background: rgba(232, 189, 112, 0.12); color: var(--gold-hi); font-size: 12px; font-weight: 700;
}
.countdown { color: var(--mint); font-size: 15px; font-variant-numeric: tabular-nums; }
.countdown.closing { color: #f4a49d; }
.pool-info { color: var(--muted); font-size: 12px; }
.issue-commit { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; font-size: 12px; color: var(--muted); }
.issue-commit b { color: var(--gold-hi); font-variant-numeric: tabular-nums; }
.coin-icon { width: 14px; height: 14px; margin: 0 3px; vertical-align: -2px; }
.commit-text { font-family: ui-monospace, monospace; font-size: 11px; color: var(--faint); }

.maintenance-banner {
  margin-bottom: 18px; padding: 12px 15px; border: 1px solid rgba(240, 133, 124, 0.4);
  border-radius: 10px; background: rgba(180, 35, 24, 0.14); color: #f4a49d; font-size: 12.5px;
}

.lottery-layout { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(275px, 0.85fr); gap: 22px; align-items: start; }
.picker-panel {
  padding: 22px; border: 1px solid var(--line-strong); border-radius: 16px;
  background: linear-gradient(160deg, #121d24, #0c1419);
}
.picker-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 18px; flex-wrap: wrap; }
.picker-head h2 { margin: 0; font-size: 18px; }
.picker-sub { margin: 4px 0 0; color: var(--muted); font-size: 12px; }
.picker-sub b { color: var(--gold-hi); }
.quick-btns { display: flex; gap: 8px; }
.mini-btn {
  padding: 7px 12px; border: 1px solid var(--line-strong); border-radius: 8px;
  background: rgba(255, 255, 255, 0.04); color: var(--text); font-size: 12px; cursor: pointer;
}
.mini-btn:hover { border-color: var(--gold); color: var(--gold-hi); }

.ball-section { margin-bottom: 18px; }
.ball-title { margin: 0 0 10px; font-size: 12px; font-weight: 650; }
.ball-title.red { color: #f29a94; }
.ball-title.blue { color: #8acbff; }
.ball-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(38px, 1fr)); gap: 8px; }
.ball {
  height: 38px; border-radius: 50%; border: 1px solid var(--line-strong);
  background: rgba(255, 255, 255, 0.03); color: #d4e0da; font-size: 12.5px;
  font-variant-numeric: tabular-nums; cursor: pointer; transition: transform 120ms ease, background 120ms ease;
}
.ball:hover:not(:disabled) { transform: translateY(-1px); border-color: var(--gold); }
.ball:disabled { opacity: 0.35; cursor: not-allowed; }
.ball.red.selected {
  border-color: #ff8c85; background: linear-gradient(145deg, #e0564f, #a92f29); color: #fff; font-weight: 700;
  box-shadow: 0 4px 12px rgba(224, 86, 79, 0.35);
}
.ball.blue.selected {
  border-color: #8fd0ff; background: linear-gradient(145deg, #3a8ee6, #1f5ca8); color: #fff; font-weight: 700;
  box-shadow: 0 4px 12px rgba(58, 142, 230, 0.35);
}

.bet-bar {
  display: flex; flex-direction: column; gap: 14px; padding-top: 16px; border-top: 1px solid var(--line);
}
.mult-group { display: flex; align-items: center; flex-wrap: wrap; gap: 7px; font-size: 12px; color: var(--muted); }
.mult-pill {
  padding: 6px 11px; border: 1px solid var(--line-strong); border-radius: 8px;
  background: rgba(255, 255, 255, 0.03); color: var(--text); font-size: 12px; cursor: pointer;
}
.mult-pill.active { border-color: var(--gold-hi); background: var(--gold-hi); color: var(--ink); font-weight: 700; }
.buy-btn {
  width: 100%; height: 48px; border: 1px solid var(--gold-hi); border-radius: 10px;
  background: linear-gradient(135deg, #f2d49a, #cf9448); color: #24190a; font-size: 14.5px; font-weight: 750; cursor: pointer;
}
.buy-btn:disabled { opacity: 0.52; cursor: not-allowed; }

.notice-ok {
  margin: 12px 0 0; padding: 10px 13px; border: 1px solid rgba(130, 213, 170, 0.35);
  border-radius: 8px; background: rgba(130, 213, 170, 0.1); color: var(--mint); font-size: 12.5px;
}
.error-box {
  margin: 12px 0 0; padding: 10px 13px; border: 1px solid rgba(240, 133, 124, 0.35);
  border-radius: 8px; background: rgba(180, 35, 24, 0.12); color: #f0857c; font-size: 12.5px;
}
.inline-link { margin-left: 10px; color: var(--gold-hi); text-decoration: underline; }

.tickets-box { margin-top: 22px; padding-top: 18px; border-top: 1px solid var(--line); }
.box-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.box-head h3 { margin: 0; font-size: 14px; }
.box-head span { color: var(--faint); font-size: 11px; }
.empty { color: var(--faint); font-size: 12px; margin: 8px 0; }
.ticket-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 7px; }
.ticket-list li {
  padding: 10px 12px; border: 1px solid var(--line); border-radius: 9px; background: rgba(255, 255, 255, 0.02);
}
.ticket-top { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; font-size: 12px; }
.t-issue { color: var(--gold-hi); font-weight: 650; font-variant-numeric: tabular-nums; }
.t-balls { display: inline-flex; align-items: center; flex-wrap: wrap; gap: 4px; }
.dot {
  width: 23px; height: 23px; display: grid; place-items: center; border-radius: 50%;
  font-style: normal; font-size: 11px; font-weight: 700; font-variant-numeric: tabular-nums;
}
.dot.red { background: rgba(224, 86, 79, 0.22); border: 1px solid rgba(224, 86, 79, 0.55); color: #ffb3ae; }
.dot.blue { background: rgba(58, 142, 230, 0.24); border: 1px solid rgba(58, 142, 230, 0.6); color: #a8d7ff; }
.t-meta { color: var(--muted); font-size: 11px; margin-left: auto; }
.t-status { font-size: 11.5px; font-weight: 700; }
.t-status.pending { color: var(--gold); }
.t-status.won { color: var(--mint); }
.t-status.lost { color: var(--faint); }

.sidebar { display: flex; flex-direction: column; gap: 14px; }
.panel { padding: 18px; border: 1px solid var(--line); border-radius: 12px; background: rgba(17, 26, 32, 0.85); }
.panel h3 { margin: 0 0 8px; font-size: 14px; }
.panel-sub { margin: 0 0 12px; color: var(--faint); font-size: 11px; line-height: 1.55; }
.issue-history { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 10px; }
.issue-history li { padding: 10px; border: 1px solid var(--line); border-radius: 9px; background: rgba(255, 255, 255, 0.02); }
.ih-head { display: flex; justify-content: space-between; margin-bottom: 8px; font-size: 12px; }
.ih-head strong { color: var(--gold-hi); }
.ih-head span { color: var(--faint); font-size: 11px; }
.ih-foot { display: flex; justify-content: space-between; align-items: center; margin-top: 8px; font-size: 11px; color: var(--muted); }
.verify-toggle {
  padding: 3px 8px; border: 1px solid var(--line-strong); border-radius: 6px;
  background: transparent; color: var(--muted); font-size: 10.5px; cursor: pointer;
}
.verify-toggle:hover { border-color: var(--gold); color: var(--gold-hi); }
.verify-drawer { margin-top: 8px; padding-top: 8px; border-top: 1px dashed var(--line); font-size: 11px; color: var(--muted); }
.verify-drawer p { margin: 4px 0; word-break: break-all; }
.verify-drawer code { color: #d5e2dc; }
.verify-actions { display: flex; align-items: center; gap: 8px; margin-top: 6px; flex-wrap: wrap; }
.mini-verify {
  padding: 4px 9px; border: 1px solid rgba(232, 189, 112, 0.45); border-radius: 6px;
  background: rgba(232, 189, 112, 0.1); color: var(--gold-hi); font-size: 11px; cursor: pointer;
}
.verify-msg { color: var(--mint); }

.tier-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.tier-list li {
  display: flex; align-items: center; gap: 8px; padding: 7px 10px;
  border-radius: 8px; background: rgba(255, 255, 255, 0.025); font-size: 12px;
}
.tier-name { color: var(--text); font-weight: 600; min-width: 52px; }
.tier-rule { color: var(--muted); font-size: 11px; }
.tier-mult { margin-left: auto; color: var(--gold-hi); font-variant-numeric: tabular-nums; }

@media (max-width: 880px) {
  .lottery-layout { grid-template-columns: 1fr; }
  .page-head { flex-direction: column; align-items: flex-start; }
}
</style>
