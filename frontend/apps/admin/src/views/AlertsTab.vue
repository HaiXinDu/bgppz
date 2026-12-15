<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type AlertRecord } from '../api'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { formatNumber, formatTime } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const alerts = ref<AlertRecord[]>([])
const loading = ref(false)
const running = ref(false)
const alertFilter = ref<'ALL' | 'CONFIRMED' | 'PRELIMINARY'>('ALL')

const confirmedCount = computed(() => alerts.value.filter((a) => a.sample_count >= 30).length)
const preliminaryCount = computed(() => alerts.value.length - confirmedCount.value)
const lowestPValue = computed(() => {
  if (!alerts.value.length) return null
  return Math.min(...alerts.value.map((a) => a.p_value))
})

const kpis = computed<KpiItem[]>(() => [
  { label: '告警记录总数', value: formatNumber(alerts.value.length), sub: '最近 50 条分布异常' },
  {
    label: '已确认告警 (≥30局)',
    value: formatNumber(confirmedCount.value),
    tone: confirmedCount.value > 0 ? 'loss' : 'win',
    sub: '样本量充足，建议重点核查'
  },
  {
    label: '初步观察 (<30局)',
    value: formatNumber(preliminaryCount.value),
    tone: preliminaryCount.value > 0 ? 'warn' : 'default',
    sub: '样本积累中，持续跟踪'
  },
  {
    label: '最低 P 值',
    value: lowestPValue.value !== null ? lowestPValue.value.toFixed(4) : '—',
    sub: '越接近 0 代表偏离随机基线越显著'
  }
])

const filteredAlerts = computed(() => {
  if (alertFilter.value === 'ALL') return alerts.value
  return alerts.value.filter((a) =>
    alertFilter.value === 'PRELIMINARY' ? a.sample_count < 30 : a.sample_count >= 30
  )
})

async function loadAlerts() {
  loading.value = true
  try {
    alerts.value = await api<AlertRecord[]>('/api/admin/alerts?limit=50')
    dashboard.badges.confirmedAlerts = confirmedCount.value
  } catch (e) {
    alerts.value = []
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

async function runMonitor() {
  running.value = true
  try {
    const result = await api<{ newAlerts: number; baselineSamples: number }>('/api/admin/monitor/run', {
      method: 'POST'
    })
    ui.notify(`检测完成：基线 ${result.baselineSamples} 条，新增告警 ${result.newAlerts} 条`)
    await loadAlerts()
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    running.value = false
  }
}

onMounted(loadAlerts)

defineExpose({ reload: loadAlerts })
</script>

<template>
  <div class="view-stack">
    <KpiStrip :items="kpis" :loading="loading && !alerts.length" :skeleton-count="4" :columns="4" />

    <section class="card">
      <header class="card-head">
        <div>
          <h3>KS 分布告警记录</h3>
          <p class="card-sub">点击玩家行可直接打开用户详情抽屉核查近期对局与蛙币流水</p>
        </div>

        <div class="toolbar">
          <div class="seg-tabs">
            <button type="button" class="seg-tab" :class="{ on: alertFilter === 'ALL' }" @click="alertFilter = 'ALL'">
              全部 <span class="seg-count">{{ alerts.length }}</span>
            </button>
            <button type="button" class="seg-tab" :class="{ on: alertFilter === 'CONFIRMED' }" @click="alertFilter = 'CONFIRMED'">
              已确认 <span class="seg-count">{{ confirmedCount }}</span>
            </button>
            <button type="button" class="seg-tab" :class="{ on: alertFilter === 'PRELIMINARY' }" @click="alertFilter = 'PRELIMINARY'">
              初步观察
            </button>
          </div>

          <button type="button" class="btn mini" :disabled="loading" @click="loadAlerts">
            <WzIcon name="refresh" :size="13" />
          </button>

          <button
            v-if="auth.can('alert:run')"
            type="button"
            class="btn primary"
            :disabled="running"
            @click="runMonitor"
          >
            {{ running ? '检测中…' : '立即执行 KS 检测' }}
          </button>
        </div>
      </header>

      <div v-if="filteredAlerts.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>玩家</th>
              <th class="num">样本局数</th>
              <th>KS 统计量</th>
              <th class="num">P 值</th>
              <th>风险级别</th>
              <th class="num">检测时间</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="a in filteredAlerts"
              :key="a.id"
              :class="{ clickable: auth.can('user:read') }"
              @click="auth.can('user:read') && dashboard.openUserById(a.user_id)"
            >
              <td>
                <strong class="cell-main">{{ a.nickname || `玩家 #${a.user_id}` }}</strong>
                <span class="cell-sub mono">#{{ a.user_id }}</span>
              </td>
              <td class="num"><strong>{{ a.sample_count }}</strong></td>
              <td>
                <div class="ks-meter">
                  <div class="ks-track">
                    <div
                      class="ks-fill"
                      :class="a.sample_count >= 30 ? 'danger' : 'warn'"
                      :style="{ width: `${Math.min(100, Math.round(a.ks_statistic * 100))}%` }"
                    ></div>
                  </div>
                  <span class="mono">{{ a.ks_statistic.toFixed(4) }}</span>
                </div>
              </td>
              <td class="num mono" :class="a.p_value < 0.01 ? 'txt-loss' : 'txt-warn'">
                {{ a.p_value.toFixed(4) }}
              </td>
              <td>
                <StatusBadge :tone="a.sample_count >= 30 ? 'danger' : 'warn'" dot>
                  {{ a.sample_count >= 30 ? '已确认' : '初步观察' }}
                </StatusBadge>
              </td>
              <td class="num">{{ formatTime(a.created_at) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">{{ alerts.length ? '当前筛选下没有告警记录' : '暂无分布告警记录，系统分布平稳' }}</p>
    </section>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ks-meter {
  display: inline-flex;
  align-items: center;
  gap: 9px;
}

.ks-track {
  width: 72px;
  height: 6px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.07);
  overflow: hidden;
}

.ks-fill {
  height: 100%;
  border-radius: 999px;
}

.ks-fill.danger { background: var(--accent-loss); }
.ks-fill.warn { background: var(--accent-warn); }
</style>
