<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  api,
  type AdminGameItem,
  type LotteryAdminIssue,
  type MahjongAdminMatch,
  type MahjongAdminTable,
  type RouletteAdminRound
} from '../api'
import { can } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { formatNumber, formatTime, mahjongWinTypeLabel, statusLabel } from '../utils/format'
import GameRulesPanel from '../components/GameRulesPanel.vue'

const rulesGame = ref<AdminGameItem | null>(null)

const games = ref<AdminGameItem[]>([])
const lotteryIssues = ref<LotteryAdminIssue[]>([])
const rouletteRounds = ref<RouletteAdminRound[]>([])
const mahjongTables = ref<MahjongAdminTable[]>([])
const mahjongMatches = ref<MahjongAdminMatch[]>([])
const editingGame = ref<AdminGameItem | null>(null)
const gameForm = reactive({ enabled: true, minBet: 10, maxBet: 500, maxPayout: 100000 })
const gameBusy = ref(false)
const lotteryBusyNo = ref('')
const rouletteBusy = ref(false)

const activeGameCount = computed(() => games.value.filter((g) => g.enabled && !g.comingSoon).length)
const platformTotalBet = computed(() => games.value.reduce((s, g) => s + g.totalBet, 0))
const platformTotalPayout = computed(() => games.value.reduce((s, g) => s + g.totalPayout, 0))
const platformHouseNet = computed(() => games.value.reduce((s, g) => s + g.houseNet, 0))

async function loadGames() {
  try {
    const [gameRows, issueRows, roundRows, mjTableRows, mjMatchRows] = await Promise.all([
      api<AdminGameItem[]>('/api/admin/games'),
      api<LotteryAdminIssue[]>('/api/admin/lottery/issues?limit=15').catch(() => []),
      api<RouletteAdminRound[]>('/api/admin/roulette/rounds?limit=15').catch(() => []),
      api<MahjongAdminTable[]>('/api/admin/mahjong/tables').catch(() => []),
      api<MahjongAdminMatch[]>('/api/admin/mahjong/matches?limit=12').catch(() => [])
    ])
    games.value = gameRows
    lotteryIssues.value = issueRows
    rouletteRounds.value = roundRows
    mahjongTables.value = mjTableRows
    mahjongMatches.value = mjMatchRows
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

function startEditGame(item: AdminGameItem) {
  editingGame.value = item
  gameForm.enabled = item.enabled
  gameForm.minBet = item.minBet
  gameForm.maxBet = item.maxBet
  gameForm.maxPayout = item.maxPayout
}

async function saveGameConfig() {
  if (!editingGame.value) return
  gameBusy.value = true
  try {
    await api(`/api/admin/games/${encodeURIComponent(editingGame.value.gameCode)}`, {
      method: 'PUT',
      body: JSON.stringify({
        enabled: gameForm.enabled,
        minBet: Number(gameForm.minBet),
        maxBet: Number(gameForm.maxBet),
        maxPayout: Number(gameForm.maxPayout)
      })
    })
    notify(`已更新「${editingGame.value.name}」配置`)
    editingGame.value = null
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    gameBusy.value = false
  }
}

async function drawLotteryNow(issueNo: string) {
  if (!window.confirm(`确认立即提前开奖第 ${issueNo} 期并派奖？`)) return
  lotteryBusyNo.value = issueNo
  try {
    await api(`/api/admin/lottery/issues/${encodeURIComponent(issueNo)}/draw-now`, { method: 'POST' })
    notify(`第 ${issueNo} 期已开奖并完成派奖`)
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    lotteryBusyNo.value = ''
  }
}

async function settleRouletteNow() {
  if (!window.confirm('确认立即封盘并结算当前轮盘局次？')) return
  rouletteBusy.value = true
  try {
    const res = await api<RouletteAdminRound>('/api/admin/roulette/round/settle-now', { method: 'POST' })
    notify(`轮盘第 ${res.roundNo} 局已开奖结算（落点 ${res.winningNumber}）`)
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    rouletteBusy.value = false
  }
}

async function dissolveMahjongTable(tableId: string, roomCode: string) {
  if (!window.confirm(`确认解散麻将房 ${roomCode}？`)) return
  try {
    await api(`/api/admin/mahjong/tables/${encodeURIComponent(tableId)}/dissolve`, { method: 'POST' })
    notify(`麻将房 ${roomCode} 已解散`)
    await loadGames()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

onMounted(loadGames)
</script>

<template>
  <div class="tab-stack">
    <div class="kpis">
      <article class="kpi"><span>开放玩法</span><strong>{{ activeGameCount }} / {{ games.length }}</strong></article>
      <article class="kpi"><span>累计总下注</span><strong>{{ formatNumber(platformTotalBet) }}</strong></article>
      <article class="kpi"><span>累计总派奖</span><strong>{{ formatNumber(platformTotalPayout) }}</strong></article>
      <article class="kpi" :class="platformHouseNet >= 0 ? 'win' : 'loss'">
        <span>平台净损益</span>
        <strong>{{ platformHouseNet > 0 ? `+${formatNumber(platformHouseNet)}` : formatNumber(platformHouseNet) }}</strong>
      </article>
    </div>

    <GameRulesPanel
      v-if="rulesGame"
      :key="rulesGame.gameCode"
      :game-code="rulesGame.gameCode"
      :game-name="rulesGame.name"
      @close="rulesGame = null"
    />

    <section v-if="editingGame" class="card edit-card">
      <header class="card-head">
        <h3>编辑游戏配置 · {{ editingGame.name }} ({{ editingGame.gameCode }})</h3>
      </header>
      <div class="form-grid">
        <label class="inline-check">
          <input v-model="gameForm.enabled" type="checkbox" />
          <span>开放游玩</span>
        </label>
        <label>
          最小下注
          <input v-model.number="gameForm.minBet" type="number" min="1" />
        </label>
        <label>
          最大下注
          <input v-model.number="gameForm.maxBet" type="number" min="1" />
        </label>
        <label>
          单局最高赔付
          <input v-model.number="gameForm.maxPayout" type="number" min="1" />
        </label>
      </div>
      <div class="edit-actions">
        <button type="button" class="btn primary" :disabled="gameBusy" @click="saveGameConfig">保存配置</button>
        <button type="button" class="btn ghost" :disabled="gameBusy" @click="editingGame = null">取消</button>
      </div>
    </section>

    <section class="card">
      <header class="card-head">
        <h3>平台游戏目录与流水统计</h3>
        <button type="button" class="btn mini" @click="loadGames">刷新</button>
      </header>
      <div v-if="games.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>游戏</th>
              <th>状态</th>
              <th>限额</th>
              <th title="入场或初始投注笔数，加倍和加注不重复计数">初投笔数 / 人数</th>
              <th>总下注 / 派奖</th>
              <th>实测 RTP</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="g in games" :key="g.gameCode">
              <td><strong>{{ g.name }}</strong> <small class="tip">{{ g.gameCode }}</small></td>
              <td>
                <span class="tag" :class="g.comingSoon ? 'warn' : g.enabled ? '' : 'danger'">
                  {{ g.comingSoon ? '即将上线' : g.enabled ? '开放中' : '维护中' }}
                </span>
              </td>
              <td>{{ formatNumber(g.minBet) }}–{{ formatNumber(g.maxBet) }}（封顶 {{ formatNumber(g.maxPayout) }}）</td>
              <td>{{ formatNumber(g.rounds) }} / {{ formatNumber(g.uniquePlayers) }}</td>
              <td>{{ formatNumber(g.totalBet) }} / {{ formatNumber(g.totalPayout) }}</td>
              <td>{{ g.actualRtp.toFixed(1) }}%</td>
              <td>
                <button
                  type="button"
                  class="btn mini ghost"
                  @click="rulesGame = g"
                >
                  {{ can('system:config') ? '概率与规则' : '查看规则' }}
                </button>
                <button
                  v-if="can('system:config')"
                  type="button"
                  class="btn mini"
                  @click="startEditGame(g)"
                >
                  调整限额
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">暂无游戏目录数据</p>
    </section>

    <div class="two-col">
      <section class="card">
        <header class="card-head">
          <h3>双色球近期期次</h3>
        </header>
        <div v-if="lotteryIssues.length" class="table-wrap">
          <table class="tabular">
            <thead>
              <tr><th>期号</th><th>状态</th><th>注数 / 派奖</th><th>操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="i in lotteryIssues" :key="i.issueId">
                <td>{{ i.issueNo }}</td>
                <td><span class="tag" :class="i.status === 'OPEN' ? 'warn' : 'muted'" :title="i.status">{{ statusLabel(i.status) }}</span></td>
                <td>{{ formatNumber(i.ticketCount) }} / {{ formatNumber(i.totalPayout) }}</td>
                <td>
                  <button
                    v-if="can('system:config') && i.status === 'OPEN'"
                    type="button"
                    class="btn mini primary"
                    :disabled="lotteryBusyNo === i.issueNo"
                    @click="drawLotteryNow(i.issueNo)"
                  >
                    立即开奖
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无双色球期次</p>
      </section>

      <section class="card">
        <header class="card-head">
          <h3>轮盘近期回合</h3>
          <button
            v-if="can('system:config')"
            type="button"
            class="btn mini primary"
            :disabled="rouletteBusy"
            @click="settleRouletteNow"
          >
            立即结算当前局
          </button>
        </header>
        <div v-if="rouletteRounds.length" class="table-wrap">
          <table class="tabular">
            <thead>
              <tr><th>回合</th><th>状态</th><th>落点</th><th>押注 / 派奖</th></tr>
            </thead>
            <tbody>
              <tr v-for="r in rouletteRounds" :key="r.roundId">
                <td>{{ r.roundNo }}</td>
                <td><span class="tag" :class="r.status === 'BETTING' ? 'warn' : 'muted'" :title="r.status">{{ statusLabel(r.status) }}</span></td>
                <td>{{ r.winningNumber ?? '—' }}</td>
                <td>{{ formatNumber(r.totalBet) }} / {{ formatNumber(r.totalPayout) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无轮盘回合</p>
      </section>
    </div>

    <div class="two-col">
      <section class="card">
        <header class="card-head"><h3>麻将在座牌桌</h3></header>
        <div v-if="mahjongTables.length" class="table-wrap">
          <table class="tabular">
            <thead><tr><th>房号</th><th>状态</th><th>真人/总座</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="t in mahjongTables" :key="t.tableId">
                <td>{{ t.roomCode }}</td>
                <td><span class="tag muted" :title="t.status">{{ statusLabel(t.status) }}</span></td>
                <td>{{ t.humans }} / {{ t.occupied }}</td>
                <td>
                  <button
                    v-if="can('table:dissolve')"
                    type="button"
                    class="btn mini danger"
                    @click="dissolveMahjongTable(t.tableId, t.roomCode)"
                  >
                    解散
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无进行中的麻将牌桌</p>
      </section>

      <section class="card">
        <header class="card-head"><h3>麻将近期对局</h3></header>
        <div v-if="mahjongMatches.length" class="table-wrap">
          <table class="tabular">
            <thead><tr><th>房号</th><th>类型</th><th>番型</th><th>结束时间</th></tr></thead>
            <tbody>
              <tr v-for="m in mahjongMatches" :key="m.id">
                <td>{{ m.roomCode }}</td>
                <td>{{ mahjongWinTypeLabel(m.winType) }} (×{{ m.multiplier }})</td>
                <td>{{ m.fanSummary || '平胡' }}</td>
                <td>{{ formatTime(m.endedAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无麻将完赛记录</p>
      </section>
    </div>
  </div>
</template>

<style scoped>
.tab-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.edit-card {
  border-color: var(--border-gold);
}

.inline-check {
  flex-direction: row !important;
  align-items: center;
  gap: 8px !important;
  align-self: end;
  height: 34px;
}

.edit-actions {
  display: flex;
  gap: 10px;
  margin-top: 14px;
}

.two-col {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 960px) {
  .two-col {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
