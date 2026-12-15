<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type AuditPage, type AuditRecord, type HandPage, type HandRow, type TrendPoint } from '../api'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import TrendChart from '../components/ui/TrendChart.vue'
import { useAuthStore, type Tab } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { auditActionLabel, formatNumber, formatTime } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()

const trendDays = ref(7)
const trend = ref<TrendPoint[]>([])
const trendLoading = ref(false)
const hands = ref<HandRow[]>([])
const audits = ref<AuditRecord[]>([])
const loading = ref(false)
let pollTimer: number | undefined

const todayHands = computed(() => trend.value[trend.value.length - 1]?.hands ?? 0)
const yesterdayHands = computed(() => trend.value[trend.value.length - 2]?.hands ?? 0)
const handDelta = computed(() => todayHands.value - yesterdayHands.value)

const syntheticRate = computed(() => {
  const sessions = dashboard.stats?.sessions ?? 0
  const synthetic = dashboard.stats?.syntheticSessions ?? 0
  return sessions === 0 ? 0 : (synthetic / sessions) * 100
})

const totalBet = computed(() => dashboard.games.reduce((sum, g) => sum + g.totalBet, 0))
const totalPayout = computed(() => dashboard.games.reduce((sum, g) => sum + g.totalPayout, 0))
const houseNet = computed(() => dashboard.games.reduce((sum, g) => sum + g.houseNet, 0))
const overallRtp = computed(() => (totalBet.value > 0 ? (totalPayout.value / totalBet.value) * 100 : 0))

const rankedGames = computed(() =>
  [...dashboard.games]
    .sort((a, b) => b.totalBet - a.totalBet)
    .slice(0, 6)
)

const maxGameBet = computed(() => Math.max(1, ...rankedGames.value.map((g) => g.totalBet)))

const kpiItems = computed<KpiItem[]>(() => {
  const items: KpiItem[] = []
  if (auth.can('stats:read') && dashboard.stats) {
    items.push(
      {
        label: '全平台累计下注',
        value: formatNumber(totalBet.value),
        sub: `累计派奖 ${formatNumber(totalPayout.value)} · 综合 RTP ${overallRtp.value.toFixed(1)}%`
      },
      {
        label: '全平台净损益',
        value: `${houseNet.value > 0 ? '+' : ''}${formatNumber(houseNet.value)}`,
        sub: `开放玩法 ${dashboard.games.filter((g) => g.enabled && !g.comingSoon).length} / ${dashboard.games.length}`,
        tone: houseNet.value >= 0 ? 'win' : 'loss',
        clickable: true
      },
      {
        label: '累计对局数',
        value: formatNumber(dashboard.stats.hands),
        sub: `今日 ${formatNumber(todayHands.value)} 局`,
        delta: `${handDelta.value >= 0 ? '+' : ''}${formatNumber(handDelta.value)} 较昨日`,
        deltaTone: handDelta.value > 0 ? 'win' : handDelta.value < 0 ? 'loss' : 'muted',
        clickable: auth.canTab('replay')
      },
      {
        label: '策略命中占比',
        value: `${syntheticRate.value.toFixed(1)}%`,
        sub: `命中 ${formatNumber(dashboard.stats.syntheticSessions)} / ${formatNumber(dashboard.stats.sessions)} 席`
      },
      {
        label: '生效发牌策略',
        value: `${formatNumber(dashboard.stats.activePolicies)} 项`,
        sub: dashboard.stats.killSwitchEnabled ? '总开关已暂停干预' : '策略引擎调度中',
        tone: dashboard.stats.killSwitchEnabled ? 'loss' : 'gold',
        clickable: auth.canTab('policy')
      },
      {
        label: '累计出牌流水',
        value: formatNumber(dashboard.stats.plays),
        sub: '全链路写入审计与复盘库'
      }
    )
  }
  return items
})

function onKpiSelect(idx: number) {
  if (idx === 1) auth.setTab('games')
  else if (idx === 2) auth.setTab('replay')
  else if (idx === 4) auth.setTab('policy')
}

async function loadTrend(days = trendDays.value) {
  if (!auth.can('hand:read')) return
  trendLoading.value = true
  try {
    trend.value = await api<TrendPoint[]>(`/api/admin/trend?days=${days}`)
  } catch {
    trend.value = []
  } finally {
    trendLoading.value = false
  }
}

async function loadOverviewData() {
  loading.value = true
  const tasks: Promise<unknown>[] = [dashboard.refreshBadges()]

  if (auth.can('hand:read')) {
    tasks.push(
      loadTrend(trendDays.value),
      api<HandPage>('/api/admin/hands?limit=8&offset=0')
        .then((page) => {
          hands.value = page.items
        })
        .catch(() => {})
    )
  }
  if (auth.can('audit:read')) {
    tasks.push(
      api<AuditPage>('/api/admin/audits?limit=8&offset=0')
        .then((page) => {
          audits.value = page.items
        })
        .catch(() => {})
    )
  }

  try {
    await Promise.all(tasks)
  } finally {
    loading.value = false
  }
}

watch(trendDays, (next) => {
  void loadTrend(next)
})

function go(tab: Tab) {
  auth.setTab(tab)
}

function startPolling() {
  stopPolling()
  pollTimer = window.setInterval(() => {
    if (dashboard.autoRefresh && auth.authed && auth.tab === 'overview') {
      void loadOverviewData()
    }
  }, 30_000)
}

function stopPolling() {
  if (pollTimer) {
    window.clearInterval(pollTimer)
    pollTimer = undefined
  }
}

onMounted(() => {
  void loadOverviewData()
  startPolling()
})

onUnmounted(stopPolling)

defineExpose({ reload: loadOverviewData })
</script>

<template>
  <div class="view-stack">
    <!-- Operational Action Strip -->
    <section
      v-if="auth.canAny('recharge:read', 'alert:read', 'table:read', 'stats:read')"
      class="action-strip"
      aria-label="待办与实时运行态势"
    >
      <button
        v-if="auth.canTab('recharge')"
        type="button"
        class="action-pill"
        :class="{ alert: dashboard.badges.pendingRecharge > 0 }"
        @click="go('recharge')"
      >
        <WzIcon name="wallet" :size="15" />
        <span>待审核充值</span>
        <strong class="tabular">{{ dashboard.badges.pendingRecharge }}</strong>
        <WzIcon name="arrow-right" :size="13" class="arrow" />
      </button>

      <button
        v-if="auth.canTab('alerts')"
        type="button"
        class="action-pill"
        :class="{ danger: dashboard.badges.confirmedAlerts > 0 }"
        @click="go('alerts')"
      >
        <WzIcon name="bell" :size="15" />
        <span>已确认分布告警</span>
        <strong class="tabular">{{ dashboard.badges.confirmedAlerts }}</strong>
        <WzIcon name="arrow-right" :size="13" class="arrow" />
      </button>

      <button
        v-if="auth.canTab('tables')"
        type="button"
        class="action-pill info"
        @click="go('tables')"
      >
        <WzIcon name="table" :size="15" />
        <span>实时在线牌桌</span>
        <strong class="tabular">{{ dashboard.badges.onlineTables }}</strong>
        <WzIcon name="arrow-right" :size="13" class="arrow" />
      </button>

      <div
        v-if="auth.can('stats:read') && dashboard.stats"
        class="action-pill static"
        :class="dashboard.stats.killSwitchEnabled ? 'danger' : 'win'"
      >
        <WzIcon name="zap" :size="15" />
        <span>发牌干预引擎</span>
        <StatusBadge
          :tone="dashboard.stats.killSwitchEnabled ? 'danger' : 'win'"
          dot
          :pulse="!dashboard.stats.killSwitchEnabled"
        >
          {{ dashboard.stats.killSwitchEnabled ? '全局已暂停' : '正常运行中' }}
        </StatusBadge>
      </div>
    </section>

    <!-- Primary KPI Strip -->
    <KpiStrip
      v-if="auth.can('stats:read')"
      :items="kpiItems"
      :loading="loading && !dashboard.stats"
      :skeleton-count="6"
      :columns="3"
      @select="onKpiSelect"
    />

    <!-- Trend + Game Revenue Leaderboard -->
    <div v-if="auth.canAny('hand:read', 'stats:read')" class="grid-2-1">
      <TrendChart
        v-if="auth.can('hand:read')"
        v-model:days="trendDays"
        :points="trend"
        :loading="trendLoading"
      />

      <section v-if="auth.can('stats:read')" class="card">
        <header class="card-head">
          <div>
            <h3>游戏营收排行</h3>
            <p class="card-sub">按累计下注排序 · 实测 RTP 对照</p>
          </div>
          <button type="button" class="btn mini ghost" @click="go('games')">管理全部</button>
        </header>

        <div v-if="rankedGames.length" class="game-rank-list">
          <div v-for="g in rankedGames" :key="g.gameCode" class="rank-row">
            <div class="rank-top">
              <div class="rank-name">
                <strong>{{ g.name }}</strong>
                <StatusBadge :tone="g.comingSoon ? 'warn' : g.enabled ? 'win' : 'danger'">
                  {{ g.comingSoon ? '敬请期待' : g.enabled ? '开放' : '维护' }}
                </StatusBadge>
              </div>
              <span class="tabular" :class="g.houseNet >= 0 ? 'txt-win' : 'txt-loss'">
                {{ g.houseNet > 0 ? '+' : '' }}{{ formatNumber(g.houseNet) }}
              </span>
            </div>
            <div class="rank-bar">
              <div
                class="rank-fill"
                :style="{ width: `${Math.max(4, (g.totalBet / maxGameBet) * 100)}%` }"
              ></div>
            </div>
            <div class="rank-meta tabular">
              <span>下注 {{ formatNumber(g.totalBet) }}</span>
              <span>RTP {{ g.actualRtp.toFixed(1) }}%</span>
            </div>
          </div>
        </div>
        <p v-else class="empty">暂无游戏统计数据</p>
      </section>
    </div>

    <!-- Recent Hands & Recent Audits -->
    <div v-if="auth.canAny('hand:read', 'audit:read')" class="grid-2">
      <section v-if="auth.can('hand:read')" class="card">
        <header class="card-head">
          <div>
            <h3>最近斗地主对局</h3>
            <p class="card-sub">点击任意行直达完整牌局复盘</p>
          </div>
          <button type="button" class="btn mini ghost" @click="go('replay')">查看全部</button>
        </header>
        <div v-if="hands.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>局号</th>
                <th>底分 / 倍数</th>
                <th>策略命中</th>
                <th class="num">开始时间</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="row in hands"
                :key="row.id"
                :class="{ clickable: auth.can('hand:replay') }"
                @click="auth.can('hand:replay') && dashboard.openReplay(row.id)"
              >
                <td class="mono tabular"><strong>#{{ row.id }}</strong></td>
                <td class="tabular">{{ row.base_score }} · ×{{ row.multiplier }}</td>
                <td>
                  <StatusBadge :tone="row.synthetic_count > 0 ? 'warn' : 'muted'">
                    {{ row.synthetic_count > 0 ? `命中 ${row.synthetic_count} 席` : '纯随机' }}
                  </StatusBadge>
                </td>
                <td class="num">{{ formatTime(row.started_at) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无近期对局记录</p>
      </section>

      <section v-if="auth.can('audit:read')" class="card">
        <header class="card-head">
          <div>
            <h3>最近操作审计</h3>
            <p class="card-sub">后台敏感变更实时追踪</p>
          </div>
          <button type="button" class="btn mini ghost" @click="go('audit')">查看全部</button>
        </header>
        <div v-if="audits.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>动作</th>
                <th>操作人</th>
                <th class="num">时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in audits" :key="item.id">
                <td>
                  <StatusBadge tone="muted" :title="item.action">
                    {{ auditActionLabel(item.action) }}
                  </StatusBadge>
                </td>
                <td>{{ item.actor }}</td>
                <td class="num">{{ formatTime(item.created_at) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无审计流水</p>
      </section>
    </div>

    <div
      v-if="!auth.canAny('stats:read', 'hand:read', 'audit:read')"
      class="card"
    >
      <p class="empty">当前账号在概览页没有可查看的数据模块，请通过左侧菜单进入已授权工作台。</p>
    </div>
  </div>
</template>

<style scoped>
.action-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 10px;
}

.action-pill {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 11px 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, background var(--dur-fast) ease, transform var(--dur-fast) ease;
}

.action-pill.static {
  cursor: default;
}

.action-pill:not(.static):hover {
  border-color: var(--border-gold);
  background: var(--bg-elevated);
  color: var(--text-primary);
}

.action-pill strong {
  margin-left: auto;
  font-size: 16px;
  font-weight: 800;
  color: var(--text-primary);
}

.action-pill .arrow {
  opacity: 0.45;
}

.action-pill:not(.static):hover .arrow {
  opacity: 1;
  color: var(--accent-gold);
}

.action-pill.alert {
  border-color: var(--border-warn);
  background: linear-gradient(90deg, rgba(245, 158, 11, 0.1), var(--bg-surface) 70%);
}
.action-pill.alert strong { color: var(--accent-warn); }

.action-pill.danger {
  border-color: var(--border-loss);
  background: linear-gradient(90deg, rgba(244, 63, 94, 0.1), var(--bg-surface) 70%);
}
.action-pill.danger strong { color: var(--accent-loss-hi); }

.action-pill.info strong { color: var(--accent-info); }
.action-pill.win { border-color: rgba(52, 211, 153, 0.25); }

.action-pill.static :deep(.sb) {
  margin-left: auto;
}

.game-rank-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.rank-row {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.rank-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12.5px;
}

.rank-name {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}

.rank-name strong {
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rank-bar {
  height: 6px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.06);
  overflow: hidden;
}

.rank-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--accent-gold-deep), var(--accent-gold-hi));
}

.rank-meta {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: var(--text-muted);
}
</style>
