<script setup lang="ts">
import { computed } from 'vue'
import type { AuditRecord, HandRow, Stats, TrendPoint } from '../api'
import { can, type Tab } from '../composables/useAdminSession'
import { auditActionLabel, formatNumber, formatTime, shortDate } from '../utils/format'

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
  if (value <= 0) return '0%'
  return `${Math.max(4, (value / trendMax.value) * 100)}%`
}

function synthHeight(point: TrendPoint): string {
  if (!point.sessions) return '0%'
  return `${Math.min(100, (point.synthetic / point.sessions) * 100)}%`
}

function synthRate(point: TrendPoint): string {
  if (!point.sessions) return '0.0'
  return ((point.synthetic / point.sessions) * 100).toFixed(1)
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
        <strong>{{ formatNumber(stats.hands) }}</strong>
        <small class="tabular">今日 {{ formatNumber(todayHands) }}（{{ handDelta >= 0 ? '+' : '' }}{{ formatNumber(handDelta) }} vs 昨日）</small>
      </article>
      <article class="kpi">
        <span>玩家席次</span>
        <strong>{{ formatNumber(stats.sessions) }}</strong>
        <small class="tabular">策略命中 {{ formatNumber(stats.syntheticSessions) }}（{{ syntheticRate.toFixed(1) }}%）</small>
      </article>
      <article class="kpi gold">
        <span>生效策略</span>
        <strong>{{ formatNumber(stats.activePolicies) }}</strong>
        <small>{{ stats.killSwitchEnabled ? '总开关已暂停干预' : '策略调度运行中' }}</small>
      </article>
      <article class="kpi">
        <span>出牌流水</span>
        <strong>{{ formatNumber(stats.plays) }}</strong>
        <small>全部写入审计与复盘表</small>
      </article>
    </div>

    <section v-if="can('hand:read') && trend.length" class="card">
      <header class="card-head">
        <h3>近 7 日对局与策略命中趋势</h3>
        <div class="trend-legend">
          <span><i class="dot gold"></i>对局数</span>
          <span><i class="dot win"></i>策略命中占比</span>
        </div>
      </header>
      <div class="trend-bars">
        <div v-for="point in trend" :key="point.date" class="t-col" :class="{ zero: point.hands === 0 }">
          <div
            class="t-track"
            :title="`${point.date}: ${point.hands} 局 / 策略命中 ${point.synthetic} 席（${synthRate(point)}%）`"
          >
            <div class="t-bar" :style="{ height: barHeight(point.hands) }">
              <div class="t-synth" :style="{ height: synthHeight(point) }"></div>
            </div>
          </div>
          <span class="t-val tabular">{{ formatNumber(point.hands) }}</span>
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
                <td><span class="tag muted" :title="item.action">{{ auditActionLabel(item.action) }}</span></td>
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
  height: 96px;
  border-radius: var(--radius-lg);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.03), rgba(255, 255, 255, 0.012));
  border: 1px solid var(--border-subtle);
  animation: wz-breathe 1.8s ease-in-out infinite;
}

.skeleton-box:nth-child(2) { animation-delay: 160ms; }
.skeleton-box:nth-child(3) { animation-delay: 320ms; }
.skeleton-box:nth-child(4) { animation-delay: 480ms; }

.trend-legend {
  display: flex;
  align-items: center;
  gap: 16px;
  color: var(--text-muted);
  font-size: 11.5px;
}

.trend-legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 999px;
  display: inline-block;
}

.dot.gold {
  background: var(--accent-gold);
  box-shadow: 0 0 0 3px rgba(226, 181, 102, 0.14);
}

.dot.win {
  background: var(--accent-win);
  box-shadow: 0 0 0 3px rgba(79, 209, 158, 0.12);
}

.trend-bars {
  position: relative;
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 14px;
  align-items: end;
  padding: 16px 6px 0;
}

.trend-bars::before {
  content: '';
  position: absolute;
  top: 16px;
  left: 0;
  right: 0;
  height: 140px;
  background: repeating-linear-gradient(
    to top,
    rgba(255, 255, 255, 0.045) 0,
    rgba(255, 255, 255, 0.045) 1px,
    transparent 1px,
    transparent 35px
  );
  pointer-events: none;
}

.t-col {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 7px;
}

.t-track {
  width: 100%;
  max-width: 40px;
  height: 140px;
  display: flex;
  align-items: flex-end;
  justify-content: center;
}

.t-bar {
  width: 100%;
  max-width: 34px;
  border-radius: 6px 6px 2px 2px;
  background: linear-gradient(180deg, #f7dc9f 0%, #e2b566 55%, #b98a45 100%);
  display: flex;
  align-items: flex-end;
  overflow: hidden;
  box-shadow: 0 6px 16px rgba(0, 0, 0, 0.25);
  transition: height 240ms var(--ease-snappy);
}

.t-synth {
  width: 100%;
  background: linear-gradient(180deg, rgba(79, 209, 158, 0.94), rgba(56, 170, 130, 0.94));
}

.t-val {
  font-size: 12px;
  font-weight: 700;
  color: var(--text-primary);
}

.t-col.zero .t-val {
  color: var(--text-muted);
  font-weight: 600;
}

.t-date {
  color: var(--text-muted);
  font-size: 10.5px;
  letter-spacing: 0.04em;
}

.two-col {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 960px) {
  .two-col,
  .skeleton-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 640px) {
  .trend-bars {
    gap: 6px;
    padding-left: 0;
    padding-right: 0;
  }
  .t-bar {
    max-width: 24px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .skeleton-box {
    animation: none;
  }
}
</style>
