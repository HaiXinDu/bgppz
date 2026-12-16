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
import { ensureGameAuth, syncGameBalance } from '../lib/gameAuth'
import { ApiError, http } from '../lib/http'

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
const verifyOpenId = ref<string | null>(null)
const recordTab = ref<'tickets' | 'issues'>('tickets')

const clock = useServerClock(1000)
let pollTimer: number | undefined
let drawRefreshTimer: number | undefined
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
const closeRemainSec = computed(() => clock.remainSeconds(currentIssue.value?.closeAtMs))
const drawRemainSec = computed(() => clock.remainSeconds(currentIssue.value?.drawAtMs))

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
  if (idx >= 0) selectedReds.value = selectedReds.value.filter((v) => v !== n)
  else if (selectedReds.value.length < 6) selectedReds.value = [...selectedReds.value, n].sort((a, b) => a - b)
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

let loadingData = false

async function loadData(silent = false) {
  if (silent && document.hidden) return
  if (loadingData) return
  loadingData = true
  try {
    const [cfg, issues, , tickets] = await Promise.all([
      http<LotteryConfigView>('/api/lottery/config'),
      http<IssueView[]>('/api/lottery/issues?limit=10'),
      loggedIn.value ? syncGameBalance() : Promise.resolve(),
      loggedIn.value ? http<TicketView[]>('/api/lottery/tickets?limit=20').catch(() => null) : Promise.resolve(null)
    ])
    config.value = cfg
    recentIssues.value = issues
    clock.syncServerTime(cfg.serverTimeMs)
    if (multipleOptions.value.length && !multipleOptions.value.includes(multiple.value)) {
      multiple.value = multipleOptions.value[0]
    }
    if (tickets) myTickets.value = tickets
  } catch (e) {
    if (!silent) error.value = e instanceof ApiError ? e.message : '加载双色球数据失败'
  } finally {
    loadingData = false
  }
}

async function buyTicket() {
  if (!ensureGameAuth(router)) return
  if (!canSubmit.value) return
  error.value = ''
  notice.value = ''
  busy.value = true
  try {
    const ticket = await http<TicketView>('/api/lottery/tickets', {
      body: {
        redBalls: selectedReds.value,
        blueBall: selectedBlue.value,
        multiple: multiple.value,
        clientReqId: createClientReqId('lot')
      }
    })
    if (ticket.balanceAfter !== null && ticket.balanceAfter !== undefined) {
      updateCoinBalance(ticket.balanceAfter)
    }
    myTickets.value = [ticket, ...myTickets.value].slice(0, 20)
    if (config.value?.currentIssue) {
      config.value.currentIssue.ticketCount += ticket.multiple
      config.value.currentIssue.totalBet += ticket.betAmount
    }
    notice.value = `第 ${ticket.issueNo} 期投注成功（${ticket.betAmount} 蛙币）`
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '投注失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

onMounted(async () => {
  await loadData()
  clock.start(() => {
    const issueNo = currentIssue.value?.issueNo ?? ''
    if (issueNo && drawRemainSec.value === 0 && drawRefreshTriggeredFor !== issueNo) {
      drawRefreshTriggeredFor = issueNo
      if (drawRefreshTimer) window.clearTimeout(drawRefreshTimer)
      drawRefreshTimer = window.setTimeout(() => void loadData(true), 2200)
    }
  })
  pollTimer = window.setInterval(() => void loadData(true), 12000)
})

onUnmounted(() => {
  clock.stop()
  if (pollTimer) window.clearInterval(pollTimer)
  if (drawRefreshTimer) window.clearTimeout(drawRefreshTimer)
})
</script>

<template>
  <GameShell
    title="幸运双色球"
    :subtitle="`红球 6/33 + 蓝球 1/16 · 每 ${config?.issueSeconds ?? 90} 秒开奖 · 单注 ${config?.unitPrice ?? 10} 蛙币`"
    icon="lottery"
    max-width="920px"
    :enabled="config?.enabled ?? true"
    :error="error"
    :notice="notice"
    history-title="投注与开奖"
    rules-title="奖级与固定赔率"
  >
    <WzCard variant="felt" class="lottery-board">
      <div class="issue-bar">
        <div class="ib-left tabular">
          <span class="ib-no">第 {{ currentIssue?.issueNo ?? '—' }} 期</span>
          <span class="ib-meta">{{ currentIssue?.ticketCount ?? 0 }} 注 · 奖池 {{ currentIssue?.totalBet ?? 0 }} 币</span>
        </div>
        <WzBadge :tone="isClosedForBet ? 'gold' : 'win'" dot pulse>
          {{ isClosedForBet ? `已封盘 · 开奖 ${drawRemainSec}s` : `距封盘 ${formatDuration(closeRemainSec)}` }}
        </WzBadge>
      </div>

      <!-- 实时票面预览条 -->
      <div class="ticket-preview">
        <div class="preview-slots">
          <span
            v-for="idx in 6"
            :key="`pr-${idx}`"
            class="slot-ball red tabular"
            :class="{ filled: selectedReds[idx - 1] !== undefined }"
          >
            {{ selectedReds[idx - 1] !== undefined ? pad2(selectedReds[idx - 1]) : '红' }}
          </span>
          <span class="slot-plus">+</span>
          <span class="slot-ball blue tabular" :class="{ filled: selectedBlue !== null }">
            {{ selectedBlue !== null ? pad2(selectedBlue) : '蓝' }}
          </span>
        </div>
        <div class="pick-tools">
          <button type="button" class="tool-btn" :disabled="busy" @click="randomPick">
            <WzIcon name="sparkle" :size="13" />
            <span>机选一注</span>
          </button>
          <button type="button" class="tool-btn" :disabled="busy" @click="clearPick">清空</button>
        </div>
      </div>

      <div class="balls-wrap">
        <div class="ball-section">
          <span class="sec-label">红球区（{{ selectedReds.length }}/6）</span>
          <div class="ball-grid">
            <button
              v-for="n in 33"
              :key="`r-${n}`"
              type="button"
              class="ball red tabular"
              :class="{ selected: selectedReds.includes(n) }"
              :disabled="busy || (!selectedReds.includes(n) && selectedReds.length >= 6)"
              @click="toggleRed(n)"
            >
              {{ pad2(n) }}
            </button>
          </div>
        </div>

        <div class="ball-section">
          <span class="sec-label">蓝球区（{{ selectedBlue ? 1 : 0 }}/1）</span>
          <div class="ball-grid blue-grid">
            <button
              v-for="n in 16"
              :key="`b-${n}`"
              type="button"
              class="ball blue tabular"
              :class="{ selected: selectedBlue === n }"
              :disabled="busy"
              @click="selectBlue(n)"
            >
              {{ pad2(n) }}
            </button>
          </div>
        </div>
      </div>

      <div class="bet-dock">
        <WzChipSelector v-model="multiple" :options="multipleOptions" label="倍投" unit="倍" :disabled="busy" />
        <WzButton variant="primary" size="lg" block :loading="busy" :disabled="!canSubmit" @click="buyTicket">
          {{
            isClosedForBet
              ? '本期已封盘，等待下期'
              : loggedIn
                ? `确认投注 · ${betAmount} 蛙币`
                : '登录后投注'
          }}
        </WzButton>
      </div>
    </WzCard>

    <template #history>
      <div class="drawer-tabs">
        <button type="button" :class="{ active: recordTab === 'tickets' }" @click="recordTab = 'tickets'">我的投注</button>
        <button type="button" :class="{ active: recordTab === 'issues' }" @click="recordTab = 'issues'">往期开奖验算</button>
      </div>

      <template v-if="recordTab === 'tickets'">
        <div v-if="myTickets.length" class="list-stack">
          <div v-for="t in myTickets" :key="t.ticketId" class="item-card">
            <div class="ic-top tabular">
              <strong>{{ t.issueNo }}</strong>
              <WzBadge :tone="t.status === 'WON' ? 'win' : t.status === 'PENDING' ? 'gold' : 'neutral'">
                {{ t.status === 'PENDING' ? '待开奖' : t.status === 'WON' ? `${t.prizeName} +${t.payoutAmount}` : `未中 (${t.redHits}+${t.blueHit ? 1 : 0})` }}
              </WzBadge>
            </div>
            <div class="mini-balls">
              <span v-for="r in t.redBalls" :key="r" class="mb red tabular">{{ pad2(r) }}</span>
              <span class="mb blue tabular">{{ pad2(t.blueBall) }}</span>
              <small class="tabular">{{ t.multiple }}倍 · {{ t.betAmount }} 币</small>
            </div>
          </div>
        </div>
        <WzEmpty v-else icon="lottery" title="暂无投注记录" />
      </template>

      <template v-else>
        <div v-if="recentIssues.length" class="list-stack">
          <article v-for="issue in recentIssues" :key="issue.issueId" class="item-card">
            <div class="ic-top tabular">
              <strong>{{ issue.issueNo }}</strong>
              <small>{{ issue.winnerCount }} 人中奖 · 派奖 {{ issue.totalPayout }}</small>
              <button type="button" class="verify-btn" @click="verifyOpenId = verifyOpenId === issue.issueId ? null : issue.issueId">
                {{ verifyOpenId === issue.issueId ? '收起' : '验算' }}
              </button>
            </div>
            <div class="mini-balls">
              <span v-for="r in issue.redBalls" :key="r" class="mb red tabular">{{ pad2(r) }}</span>
              <span v-if="issue.blueBall !== null" class="mb blue tabular">{{ pad2(issue.blueBall) }}</span>
            </div>
            <div v-if="verifyOpenId === issue.issueId" class="ih-verify">
              <WzFairVerifier encoding="hex" :seed-commit="issue.seedCommit" :server-seed="issue.serverSeed" />
            </div>
          </article>
        </div>
        <WzEmpty v-else icon="lottery" title="暂无历史期次" />
      </template>
    </template>

    <template #rules>
      <div class="tier-list">
        <div v-for="tier in config?.prizeTiers ?? []" :key="tier.level" class="tier-item">
          <div>
            <strong>{{ tier.label }}</strong>
            <small>{{ tier.rule }}</small>
          </div>
          <WzBadge tone="gold" class="tabular">×{{ tier.multiplier }}</WzBadge>
        </div>
      </div>
    </template>
  </GameShell>
</template>

<style scoped>
.lottery-board {
  display: flex;
  flex-direction: column;
  gap: 18px;
  border-color: rgba(245, 196, 105, 0.28);
  background:
    radial-gradient(620px 260px at 50% 0%, rgba(245, 196, 105, 0.1), transparent 72%),
    radial-gradient(840px 420px at 50% 60%, rgba(22, 92, 62, 0.25), transparent 80%),
    linear-gradient(175deg, #0e281d 0%, #071510 100%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.06), var(--shadow-lg);
}

.issue-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  border: 1px solid rgba(245, 196, 105, 0.22);
  background: rgba(6, 14, 11, 0.56);
}

.ib-left { display: flex; align-items: baseline; gap: 12px; flex-wrap: wrap; }
.ib-no { font-size: 18px; font-weight: 800; color: var(--accent-gold-hi); }
.ib-meta { color: var(--text-secondary); font-size: 12px; }

/* 实体黄金票根 */
.ticket-preview {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 14px 18px;
  border-radius: 16px;
  border: 1px dashed rgba(245, 196, 105, 0.42);
  background:
    radial-gradient(circle at 0% 50%, #0b1c14 8px, transparent 9px),
    radial-gradient(circle at 100% 50%, #0b1c14 8px, transparent 9px),
    linear-gradient(135deg, rgba(245, 196, 105, 0.12), rgba(7, 14, 11, 0.72));
  box-shadow: inset 0 1px 0 rgba(255, 232, 168, 0.16), 0 8px 20px rgba(0, 0, 0, 0.35);
}

.preview-slots { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; }
.slot-ball {
  width: 36px; height: 36px; display: grid; place-items: center;
  border-radius: 50%; border: 1.5px dashed rgba(245, 196, 105, 0.28);
  background: rgba(4, 10, 8, 0.5);
  color: var(--text-muted); font-size: 12px; font-weight: 800;
}
.slot-ball.red.filled {
  border: 1px solid #ff9ca6;
  background:
    radial-gradient(circle at 30% 26%, rgba(255, 255, 255, 0.65) 0%, transparent 32%),
    radial-gradient(circle at 35% 32%, #ff6b7a, #b81e2f 78%, #6d0e19 100%);
  color: #fff;
  box-shadow: 0 4px 12px rgba(255, 93, 108, 0.45);
  animation: wz-chip-pop 220ms var(--ease-snappy);
}
.slot-ball.blue.filled {
  border: 1px solid #adddff;
  background:
    radial-gradient(circle at 30% 26%, rgba(255, 255, 255, 0.65) 0%, transparent 32%),
    radial-gradient(circle at 35% 32%, #6ec5ff, #1b6cb5 78%, #0d3a68 100%);
  color: #fff;
  box-shadow: 0 4px 12px rgba(91, 184, 255, 0.45);
  animation: wz-chip-pop 220ms var(--ease-snappy);
}
.slot-plus { color: var(--accent-gold); font-weight: 800; margin: 0 3px; }

.pick-tools { display: flex; gap: 8px; }
.tool-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 32px; padding: 0 13px;
  border-radius: var(--radius-pill); border: 1px solid rgba(245, 196, 105, 0.3);
  background: rgba(245, 196, 105, 0.1); color: var(--accent-gold-hi); font-size: 12px; font-weight: 700; cursor: pointer;
}
.tool-btn:hover:not(:disabled) { border-color: var(--accent-gold-hi); background: rgba(245, 196, 105, 0.18); }

.balls-wrap { display: flex; flex-direction: column; gap: 18px; }
.sec-label { display: block; margin-bottom: 10px; color: var(--text-secondary); font-size: 12px; font-weight: 700; letter-spacing: 0.04em; }
.ball-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(40px, 1fr)); gap: 9px; }

/* 3D 亮面抽奖球 */
.ball {
  height: 40px; border-radius: 50%; border: 1px solid rgba(255, 255, 255, 0.14);
  background: radial-gradient(circle at 34% 28%, rgba(255, 255, 255, 0.08), rgba(7, 12, 16, 0.72));
  color: var(--text-secondary); font-size: 13px; font-weight: 800; cursor: pointer;
  box-shadow: inset 0 -2px 4px rgba(0, 0, 0, 0.45), 0 3px 8px rgba(0, 0, 0, 0.3);
  transition: transform var(--dur-fast) var(--ease-snappy), background var(--dur-fast) ease, box-shadow var(--dur-fast) ease;
}
.ball:hover:not(:disabled) { transform: translateY(-3px) scale(1.04); color: var(--text-primary); border-color: rgba(245, 196, 105, 0.45); }
.ball.red.selected {
  border-color: #ff9ca6;
  background:
    radial-gradient(circle at 30% 25%, rgba(255, 255, 255, 0.65) 0%, transparent 32%),
    radial-gradient(circle at 35% 32%, #ff6b7a, #b81e2f 78%, #6d0e19 100%);
  color: #fff;
  transform: translateY(-2px) scale(1.06);
  box-shadow: 0 5px 16px rgba(255, 93, 108, 0.5);
}
.ball.blue.selected {
  border-color: #adddff;
  background:
    radial-gradient(circle at 30% 25%, rgba(255, 255, 255, 0.65) 0%, transparent 32%),
    radial-gradient(circle at 35% 32%, #6ec5ff, #1b6cb5 78%, #0d3a68 100%);
  color: #fff;
  transform: translateY(-2px) scale(1.06);
  box-shadow: 0 5px 16px rgba(91, 184, 255, 0.5);
}
.ball:disabled { opacity: 0.36; cursor: not-allowed; }

.bet-dock {
  display: flex; flex-direction: column; gap: 12px;
  padding-top: 14px; border-top: 1px solid rgba(255, 255, 255, 0.08);
}

.drawer-tabs { display: flex; gap: 8px; margin-bottom: 14px; }
.drawer-tabs button {
  flex: 1; height: 32px; border-radius: var(--radius-pill); border: 1px solid var(--border-default);
  background: var(--bg-inset); color: var(--text-secondary); font-size: 12.5px; font-weight: 600; cursor: pointer;
}
.drawer-tabs button.active {
  border-color: var(--border-gold); background: rgba(245, 196, 105, 0.14); color: var(--accent-gold-hi);
}

.list-stack { display: flex; flex-direction: column; gap: 10px; }
.item-card { padding: 11px 12px; border-radius: var(--radius-md); border: 1px solid var(--border-subtle); background: var(--bg-inset); }
.ic-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 8px; font-size: 12.5px; }
.ic-top small { color: var(--text-muted); margin-right: auto; }
.mini-balls { display: flex; align-items: center; gap: 5px; flex-wrap: wrap; }
.mini-balls small { color: var(--text-muted); font-size: 11px; margin-left: auto; }
.mb {
  width: 24px; height: 24px; display: grid; place-items: center; border-radius: 50%; font-size: 11px; font-weight: 700;
}
.mb.red { background: rgba(255, 93, 108, 0.22); border: 1px solid var(--border-loss); color: #ffb2b9; }
.mb.blue { background: rgba(91, 184, 255, 0.22); border: 1px solid rgba(91, 184, 255, 0.45); color: #addcff; }
.verify-btn {
  padding: 3px 9px; border-radius: 6px; border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.04); color: var(--text-secondary); font-size: 11px; cursor: pointer;
}
.ih-verify { margin-top: 10px; }

.tier-list { display: flex; flex-direction: column; gap: 8px; }
.tier-item {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  padding: 10px 12px; border-radius: var(--radius-sm); border: 1px solid var(--border-subtle); background: var(--bg-inset);
}
.tier-item strong { display: block; font-size: 13px; }
.tier-item small { color: var(--text-muted); font-size: 11.5px; }
</style>
