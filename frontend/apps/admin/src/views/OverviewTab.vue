<script setup lang="ts">
import { computed } from 'vue'
import type { AuditRecord, HandRow, Stats, TrendPoint } from '../api'
import { can, type Tab } from '../composables/useAdminSession'
import { formatTime, percent, shortDate } from '../utils/format'

const props = defineProps<{
  stats: Stats | null
  trend: TrendPoint[]
  hands: HandRow[]
  audits: AuditRecord[]
  loading: boolean
}>()

const emit = defineEmits<{
  openReplay: [handId: string]
  switchTab: [tab: Tab]
}>()

const todayHands = computed(() => props.trend[props.trend.length - 1]?.hands ?? 0)
const yesterdayHands = computed(() => props.trend[props.trend.length - 2]?.hands ?? 0)
const handDelta = computed(() => todayHands.value - yesterdayHands.value)
const trendMax = computed(() => Math.max(1, ...props.trend.map((point) => point.hands)))
const syntheticRate = computed(() => {
  const sessions = props.stats?.sessions ?? 0
  const synthetic = props.stats?.syntheticSessions ?? 0
  return sessions === 0 ? 0 : (synthetic / sessions) * 100
})

function barHeight(value: number): string {
  return `${Math.max(2, (value / trendMax.value) * 100)}%`
}

function synthHeight(point: TrendPoint): string {
  if (!point.sessions) return '0%'
  return `${Math.min(100, (point.synthetic / point.sessions) * 100)}%`
}
</script>

<template>
  <div class="tab-stack">
    <div v-if="loading && can('stats:read') && !stats" class="skeleton-grid">
      <div v-for="n in 4" :key="n" class="skeleton-box"></div>
    </div>

    <div v-if="can('stats:read') && stats" class="kpis">
      <article class="kpi">
        <span>累计对局</span>
        <strong>{{ stats.hands }}</strong>
        <small class="tabular">今日 {{ todayHands }}（{{ handDelta >= 0 ? `+${handDelta}` : handDelta }} vs 昨日）</small>
      </article>
      <article class="kpi">
        <span>玩家席次</span>
        <strong>{{ stats.sessions }}</strong>
        <small class="tabular">策略命中 {{ stats.syntheticSessions }}（{{ syntheticRate.toFixed(1) }}%）</small>
      </article>
      <article class="kpi gold">
        <span>生效策略</span>
        <strong>{{ stats.activePolicies }}</strong>
        <small>{{ stats.killSwitchEnabled ? '总开关已暂停干预' : '策略调度运行中' }}</small>
      </article>
      <article class="kpi">
        <span>出牌流水</span>
        <strong>{{ stats.plays }}</strong>
        <small>全部写入审计与复盘表</small>
      </article>
    </div>

    <section v-if="can('hand:read') && trend.length" class="card">
      <header class="card-head">
        <h3>近 7 日对局与策略命中趋势</h3>
        <span class="tip">柱高为日总对局，绿线比例为策略命中占比</span>
      </header>
      <div class="trend-bars">
        <div v-for="point in trend" :key="point.date" class="t-col">
          <div class="t-track" :title="`${point.date}: ${point.hands} 局 / 命中 ${point.synthetic}`">
            <div class="t-bar" :style="{ height: barHeight(point.hands) }">
              <div class="t-synth" :style="{ height: synthHeight(point) }"></div>
            </div>
          </div>
          <span class="t-val tabular">{{ point.hands }}</span>
          <span class="t-date tabular">{{ shortDate(point.date) }}</span>
        </div>
      </div>
    </section>

    <div class="two-col">
      <section v-if="can('hand:read')" class="card">
        <header class="card-head">
          <h3>最近对局</h3>
          <button type="button" class="btn mini ghost" @click="emit('switchTab', 'replay')">查看全部</button>
        </header>
        <div v-if="hands.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>局号</th>
                <th>底分/倍数</th>
                <th>策略命中</th>
                <th>时间</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="row in hands.slice(0, 8)"
                :key="row.id"
                :class="{ clickable: can('hand:replay') }"
                @click="can('hand:replay') && emit('openReplay', row.id)"
              >
                <td class="mono tabular">#{{ row.id }}</td>
                <td class="tabular">{{ row.base_score }} · ×{{ row.multiplier }}</td>
                <td>
                  <span class="tag" :class="row.synthetic_count > 0 ? 'warn' : 'muted'">
                    {{ row.synthetic_count > 0 ? `${row.synthetic_count} 席` : '纯随机' }}
                  </span>
                </td>
                <td class="tabular">{{ formatTime(row.started_at) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无对局记录</p>
      </section>

      <section v-if="can('audit:read')" class="card">
        <header class="card-head">
          <h3>最近操作审计</h3>
          <button type="button" class="btn mini ghost" @click="emit('switchTab', 'audit')">查看全部</button>
        </header>
        <div v-if="audits.length" class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>动作</th>
                <th>操作人</th>
                <th>时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in audits.slice(0, 8)" :key="item.id">
                <td><span class="tag muted">{{ item.action }}</span></td>
                <td>{{ item.actor }}</td>
                <td class="tabular">{{ formatTime(item.created_at) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无审计流水</p>
      </section>
    </div>

    <div v-if="!can('stats:read') && !can('hand:read') && !can('audit:read')" class="card">
      <p class="empty">当前账号在概览页没有可查看的数据模块，请使用左侧菜单进入已授权页面。</p>
    </div>
  </div>
</template>

<style scoped>
.tab-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.skeleton-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.skeleton-box {
  height: 92px;
  border-radius: var(--radius-md);
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid var(--border-subtle);
}

.trend-bars {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 12px;
  align-items: end;
  padding-top: 10px;
}

.t-col {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.t-track {
  width: 100%;
  max-width: 48px;
  height: 126px;
  display: flex;
  align-items: flex-end;
  padding: 4px;
  border-radius: var(--radius-md);
  background: var(--bg-inset);
  border: 1px solid var(--border-subtle);
}

.t-bar {
  width: 100%;
  border-radius: 6px;
  background: linear-gradient(180deg, var(--accent-gold-hi), var(--accent-gold-deep));
  display: flex;
  align-items: flex-end;
  overflow: hidden;
  transition: height 240ms var(--ease-snappy);
}

.t-synth {
  width: 100%;
  background: rgba(46, 229, 157, 0.72);
}

.t-val {
  font-size: 12px;
  font-weight: 700;
}

.t-date {
  color: var(--text-muted);
  font-size: 11px;
}

.two-col {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 960px) {
  .two-col,
  .skeleton-grid {
    grid-template-columns: 1fr;
  }
}
</style>
