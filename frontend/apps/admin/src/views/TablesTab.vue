<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import {
  api,
  type LotteryAdminIssue,
  type MahjongAdminMatch,
  type MahjongAdminTable,
  type OnlineTable,
  type RouletteAdminRound
} from '../api'
import CopyChip from '../components/ui/CopyChip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { ddzzModeLabel, formatNumber, formatTime, mahjongWinTypeLabel, statusLabel } from '../utils/format'

type LiveSubTab = 'ddzz' | 'mahjong' | 'lottery' | 'roulette'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const subTab = ref<LiveSubTab>(auth.can('table:read') ? 'ddzz' : 'mahjong')
const keyword = ref('')
const autoPoll = ref(false)
const loading = ref(false)
const ddzzTables = ref<OnlineTable[]>([])
const mahjongTables = ref<MahjongAdminTable[]>([])
const mahjongMatches = ref<MahjongAdminMatch[]>([])
const lotteryIssues = ref<LotteryAdminIssue[]>([])
const rouletteRounds = ref<RouletteAdminRound[]>([])

const lotteryBusyNo = ref('')
const rouletteBusy = ref(false)
let timer: number | undefined

const filteredDdzz = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return ddzzTables.value
  return ddzzTables.value.filter(
    (t) =>
      t.roomCode.toLowerCase().includes(kw) ||
      t.seats.some((s) => (s.nickname ?? '').toLowerCase().includes(kw))
  )
})

const openLotteryCount = computed(() => lotteryIssues.value.filter((i) => i.status === 'OPEN').length)
const bettingRouletteCount = computed(() => rouletteRounds.value.filter((r) => r.status === 'BETTING').length)

async function loadAll() {
  loading.value = true
  try {
    const [ddzz, mjTables, mjMatches, lotteries, roulettes] = await Promise.all([
      auth.can('table:read') ? api<OnlineTable[]>('/api/sys/tables').catch(() => []) : Promise.resolve([]),
      auth.can('stats:read') ? api<MahjongAdminTable[]>('/api/admin/mahjong/tables').catch(() => []) : Promise.resolve([]),
      auth.can('stats:read') ? api<MahjongAdminMatch[]>('/api/admin/mahjong/matches?limit=15').catch(() => []) : Promise.resolve([]),
      auth.can('stats:read') ? api<LotteryAdminIssue[]>('/api/admin/lottery/issues?limit=15').catch(() => []) : Promise.resolve([]),
      auth.can('stats:read') ? api<RouletteAdminRound[]>('/api/admin/roulette/rounds?limit=15').catch(() => []) : Promise.resolve([])
    ])
    ddzzTables.value = ddzz
    mahjongTables.value = mjTables
    mahjongMatches.value = mjMatches
    lotteryIssues.value = lotteries
    rouletteRounds.value = roulettes
    dashboard.badges.onlineTables = ddzz.length + mjTables.length
  } finally {
    loading.value = false
  }
}

async function dissolveDdzz(table: OnlineTable) {
  const ok = await ui.confirm({
    title: `解散斗地主牌桌 ${table.roomCode}？`,
    message: '解散后桌内所有在线玩家会被立即请出牌桌，且该桌面状态不可恢复。',
    detail: `当前第 ${table.roundNo} 局 · 底分 ${table.baseScore}`,
    confirmText: '确认解散',
    tone: 'danger'
  })
  if (!ok) return
  try {
    await api(`/api/sys/tables/${encodeURIComponent(table.id)}/dissolve`, { method: 'POST' })
    ui.notify(`牌桌 ${table.roomCode} 已解散`)
    await loadAll()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function dissolveMahjong(table: MahjongAdminTable) {
  const ok = await ui.confirm({
    title: `解散麻将牌桌 ${table.roomCode}？`,
    message: '解散后将强制结束该麻将房间并清理在线桌面状态。',
    detail: `真人 ${table.humans} / 占座 ${table.occupied}`,
    confirmText: '确认解散',
    tone: 'danger'
  })
  if (!ok) return
  try {
    await api(`/api/admin/mahjong/tables/${encodeURIComponent(table.tableId)}/dissolve`, { method: 'POST' })
    ui.notify(`麻将房 ${table.roomCode} 已解散`)
    await loadAll()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

async function drawLotteryNow(issueNo: string) {
  const ok = await ui.confirm({
    title: `立即开奖第 ${issueNo} 期？`,
    message: '将立刻封盘生成开奖号码并自动派发本期所有中奖蛙币，操作不可撤销。',
    confirmText: '确认立即开奖',
    tone: 'warn'
  })
  if (!ok) return
  lotteryBusyNo.value = issueNo
  try {
    await api(`/api/admin/lottery/issues/${encodeURIComponent(issueNo)}/draw-now`, { method: 'POST' })
    ui.notify(`第 ${issueNo} 期已完成开奖与派奖`)
    await loadAll()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    lotteryBusyNo.value = ''
  }
}

async function settleRouletteNow() {
  const ok = await ui.confirm({
    title: '立即封盘并结算当前轮盘局次？',
    message: '确认后将立刻终止本轮投注、生成落点号码并完成全场派奖。',
    confirmText: '确认立即结算',
    tone: 'warn'
  })
  if (!ok) return
  rouletteBusy.value = true
  try {
    const res = await api<RouletteAdminRound>('/api/admin/roulette/round/settle-now', { method: 'POST' })
    ui.notify(`轮盘第 ${res.roundNo} 局已结算（落点 ${res.winningNumber}）`)
    await loadAll()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    rouletteBusy.value = false
  }
}

function rouletteBallClass(color?: string | null): string {
  const c = (color || '').toUpperCase()
  if (c === 'RED') return 'red'
  if (c === 'GREEN') return 'green'
  return 'black'
}

onMounted(() => {
  void loadAll()
  timer = window.setInterval(() => {
    if (autoPoll.value) void loadAll()
  }, 15_000)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})

defineExpose({ reload: loadAll })
</script>

<template>
  <div class="view-stack">
    <!-- Top Live Ops Sub-navigation -->
    <div class="live-bar">
      <div class="seg-tabs" role="tablist">
        <button
          v-if="auth.can('table:read')"
          type="button"
          class="seg-tab"
          :class="{ on: subTab === 'ddzz' }"
          @click="subTab = 'ddzz'"
        >
          <WzIcon name="spade" :size="13" />
          <span>斗地主牌桌</span>
          <span class="seg-count">{{ ddzzTables.length }}</span>
        </button>

        <button
          v-if="auth.can('stats:read')"
          type="button"
          class="seg-tab"
          :class="{ on: subTab === 'mahjong' }"
          @click="subTab = 'mahjong'"
        >
          <WzIcon name="mahjong" :size="13" />
          <span>麻将场控与战绩</span>
          <span class="seg-count">{{ mahjongTables.length }}</span>
        </button>

        <button
          v-if="auth.can('stats:read')"
          type="button"
          class="seg-tab"
          :class="{ on: subTab === 'lottery' }"
          @click="subTab = 'lottery'"
        >
          <WzIcon name="lottery" :size="13" />
          <span>双色球期次</span>
          <span v-if="openLotteryCount" class="seg-count">{{ openLotteryCount }}</span>
        </button>

        <button
          v-if="auth.can('stats:read')"
          type="button"
          class="seg-tab"
          :class="{ on: subTab === 'roulette' }"
          @click="subTab = 'roulette'"
        >
          <WzIcon name="roulette" :size="13" />
          <span>轮盘回合</span>
          <span v-if="bettingRouletteCount" class="seg-count">{{ bettingRouletteCount }}</span>
        </button>
      </div>

      <div class="live-controls">
        <label class="poll-check">
          <input v-model="autoPoll" type="checkbox" />
          <span>15s 自动刷新</span>
        </label>
        <button type="button" class="btn mini" :disabled="loading" @click="loadAll">
          <WzIcon name="refresh" :size="13" />
          <span>{{ loading ? '刷新中…' : '刷新场控' }}</span>
        </button>
      </div>
    </div>

    <!-- Subtab 1: DDZZ Online Tables -->
    <section v-if="subTab === 'ddzz'" class="card">
      <header class="card-head">
        <div>
          <h3>在线斗地主牌桌（{{ filteredDdzz.length }}）</h3>
          <p class="card-sub">实时展示座位在线状态与积分，异常牌桌可一键解散</p>
        </div>
        <input v-model="keyword" class="input" placeholder="搜索房号 / 玩家昵称" />
      </header>

      <div v-if="filteredDdzz.length" class="table-grid">
        <article v-for="t in filteredDdzz" :key="t.id" class="room-card">
          <div class="room-head">
            <div class="room-id">
              <CopyChip :value="t.roomCode" label="房号" />
              <StatusBadge :tone="t.gameMode === 'NO_SHUFFLE' ? 'gold' : 'muted'">
                {{ ddzzModeLabel(t.gameMode) }}
              </StatusBadge>
              <StatusBadge :tone="t.status === 'PLAYING' ? 'win' : 'info'" dot>
                {{ statusLabel(t.status) }}
              </StatusBadge>
            </div>
            <button
              v-if="auth.can('table:dissolve')"
              type="button"
              class="btn mini danger"
              @click="dissolveDdzz(t)"
            >
              解散
            </button>
          </div>

          <div class="room-meta tabular">
            <span>第 {{ t.roundNo }} 局</span>
            <span>底分 {{ t.baseScore }}</span>
            <span>在线 {{ t.seats.filter((s) => s.occupied && s.online).length }} / {{ t.seats.length }}</span>
          </div>

          <div class="seat-list">
            <div v-for="s in t.seats" :key="s.seat" class="seat-chip">
              <span class="seat-idx">座{{ s.seat + 1 }}</span>
              <template v-if="s.occupied">
                <i class="presence" :class="s.online ? 'online' : 'offline'"></i>
                <strong class="seat-name">{{ s.nickname || `#${s.userId}` }}</strong>
                <span class="seat-score tabular">{{ s.score }}</span>
              </template>
              <span v-else class="txt-muted">空位</span>
            </div>
          </div>
        </article>
      </div>
      <p v-else class="empty">{{ loading ? '正在同步在线牌桌…' : '当前没有符合条件的在线斗地主牌桌' }}</p>
    </section>

    <!-- Subtab 2: Mahjong Tables & Matches -->
    <div v-else-if="subTab === 'mahjong'" class="grid-2">
      <section class="card">
        <header class="card-head">
          <h3>麻将在座牌桌（{{ mahjongTables.length }}）</h3>
        </header>
        <div v-if="mahjongTables.length" class="table-wrap">
          <table class="tabular">
            <thead>
              <tr>
                <th>房号</th>
                <th>状态</th>
                <th>真人 / 占座</th>
                <th>模式</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="t in mahjongTables" :key="t.tableId">
                <td><CopyChip :value="t.roomCode" label="麻将房号" /></td>
                <td><StatusBadge tone="info" dot>{{ statusLabel(t.status) }}</StatusBadge></td>
                <td>{{ t.humans }} / {{ t.occupied }}</td>
                <td><StatusBadge :tone="t.practice ? 'muted' : 'gold'">{{ t.practice ? '练习房' : '对战房' }}</StatusBadge></td>
                <td>
                  <button
                    v-if="auth.can('table:dissolve')"
                    type="button"
                    class="btn mini danger"
                    @click="dissolveMahjong(t)"
                  >
                    解散
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">当前没有进行中的麻将牌桌</p>
      </section>

      <section class="card">
        <header class="card-head">
          <h3>麻将近期完赛记录</h3>
        </header>
        <div v-if="mahjongMatches.length" class="table-wrap">
          <table class="tabular">
            <thead>
              <tr>
                <th>房号</th>
                <th>胡牌方式</th>
                <th>番型摘要</th>
                <th class="num">结束时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="m in mahjongMatches" :key="m.id">
                <td class="mono">{{ m.roomCode }}</td>
                <td>{{ mahjongWinTypeLabel(m.winType) }} · ×{{ m.multiplier }}</td>
                <td>{{ m.fanSummary || '平胡' }}</td>
                <td class="num">{{ formatTime(m.endedAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无麻将完赛记录</p>
      </section>
    </div>

    <!-- Subtab 3: Lottery Issues -->
    <section v-else-if="subTab === 'lottery'" class="card">
      <header class="card-head">
        <div>
          <h3>双色球近期期次</h3>
          <p class="card-sub">查看每期投注、开奖号码与派奖明细，支持提前手动开奖</p>
        </div>
      </header>
      <div v-if="lotteryIssues.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>期号</th>
              <th>状态</th>
              <th>开奖号码</th>
              <th class="num">注数 / 中奖人数</th>
              <th class="num">总投注 / 派奖</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="i in lotteryIssues" :key="i.issueId">
              <td class="mono"><strong>{{ i.issueNo }}</strong></td>
              <td>
                <StatusBadge :tone="i.status === 'OPEN' ? 'warn' : 'muted'" :dot="i.status === 'OPEN'" :pulse="i.status === 'OPEN'">
                  {{ statusLabel(i.status) }}
                </StatusBadge>
              </td>
              <td>
                <div v-if="i.redBalls?.length" class="ball-row">
                  <span v-for="r in i.redBalls" :key="r" class="ball red">{{ String(r).padStart(2, '0') }}</span>
                  <span v-if="i.blueBall !== null" class="ball blue">{{ String(i.blueBall).padStart(2, '0') }}</span>
                </div>
                <span v-else class="txt-muted">待开奖</span>
              </td>
              <td class="num">{{ formatNumber(i.ticketCount) }} / {{ formatNumber(i.winnerCount) }}</td>
              <td class="num">{{ formatNumber(i.totalBet) }} / {{ formatNumber(i.totalPayout) }}</td>
              <td>
                <button
                  v-if="auth.can('system:config') && i.status === 'OPEN'"
                  type="button"
                  class="btn mini primary"
                  :disabled="lotteryBusyNo === i.issueNo"
                  @click="drawLotteryNow(i.issueNo)"
                >
                  {{ lotteryBusyNo === i.issueNo ? '开奖中…' : '立即开奖' }}
                </button>
                <span v-else class="txt-muted">{{ i.settledAt ? formatTime(i.settledAt) : '—' }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">暂无双色球期次数据</p>
    </section>

    <!-- Subtab 4: Roulette Rounds -->
    <section v-else-if="subTab === 'roulette'" class="card">
      <header class="card-head">
        <div>
          <h3>轮盘近期回合</h3>
          <p class="card-sub">实时监控落点颜色、押注总额与派奖情况</p>
        </div>
        <button
          v-if="auth.can('system:config')"
          type="button"
          class="btn mini primary"
          :disabled="rouletteBusy"
          @click="settleRouletteNow"
        >
          {{ rouletteBusy ? '结算中…' : '立即结算当前局' }}
        </button>
      </header>
      <div v-if="rouletteRounds.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>回合编号</th>
              <th>状态</th>
              <th>开奖落点</th>
              <th class="num">下注笔数 / 中奖</th>
              <th class="num">总押注 / 总派奖</th>
              <th class="num">结算时间</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in rouletteRounds" :key="r.roundId">
              <td class="mono"><strong>{{ r.roundNo }}</strong></td>
              <td>
                <StatusBadge :tone="r.status === 'BETTING' ? 'warn' : 'muted'" :dot="r.status === 'BETTING'" :pulse="r.status === 'BETTING'">
                  {{ statusLabel(r.status) }}
                </StatusBadge>
              </td>
              <td>
                <span v-if="r.winningNumber !== null" class="ball" :class="rouletteBallClass(r.winningColor)">
                  {{ r.winningNumber }}
                </span>
                <span v-else class="txt-muted">—</span>
              </td>
              <td class="num">{{ formatNumber(r.betCount) }} / {{ formatNumber(r.winnerCount) }}</td>
              <td class="num">{{ formatNumber(r.totalBet) }} / {{ formatNumber(r.totalPayout) }}</td>
              <td class="num">{{ formatTime(r.settledAt) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">暂无轮盘回合记录</p>
    </section>
  </div>
</template>

<style scoped>
.live-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.live-controls {
  display: flex;
  align-items: center;
  gap: 12px;
}

.poll-check {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-secondary);
  cursor: pointer;
}

.poll-check input {
  accent-color: var(--accent-gold);
}

.table-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(310px, 1fr));
  gap: 12px;
}

.room-card {
  padding: 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.room-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.room-id {
  display: flex;
  align-items: center;
  gap: 8px;
}

.room-meta {
  display: flex;
  gap: 14px;
  font-size: 11.5px;
  color: var(--text-muted);
}

.seat-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.seat-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 9px;
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid var(--border-subtle);
  font-size: 12px;
}

.seat-idx {
  font-size: 10.5px;
  color: var(--text-muted);
  width: 24px;
}

.presence {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex: none;
}

.presence.online { background: var(--accent-win); }
.presence.offline { background: var(--accent-warn); }

.seat-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.seat-score {
  color: var(--accent-gold-hi);
  font-weight: 700;
}

.ball-row {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}
</style>
