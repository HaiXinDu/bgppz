<script setup lang="ts">
import { computed, ref } from 'vue'
import { api, type AlertRecord } from '../api'
import { can } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { formatTime } from '../utils/format'

const props = defineProps<{
  alerts: AlertRecord[]
}>()

const emit = defineEmits<{
  refresh: []
}>()

const alertFilter = ref<'ALL' | 'PRELIMINARY' | 'CONFIRMED'>('ALL')
const running = ref(false)

const filteredAlerts = computed(() => {
  if (alertFilter.value === 'ALL') return props.alerts
  return props.alerts.filter((alert) =>
    alertFilter.value === 'PRELIMINARY' ? alert.sample_count < 30 : alert.sample_count >= 30
  )
})

async function runMonitor() {
  running.value = true
  try {
    const result = await api<{ newAlerts: number; baselineSamples: number }>('/api/admin/monitor/run', {
      method: 'POST'
    })
    notify(`检测完成：基线 ${result.baselineSamples} 条，新增告警 ${result.newAlerts} 条`)
    emit('refresh')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    running.value = false
  }
}
</script>

<template>
  <section class="card">
    <header class="card-head">
      <h3>KS 分布告警记录</h3>
      <div class="filters">
        <select v-model="alertFilter">
          <option value="ALL">全部告警</option>
          <option value="PRELIMINARY">初步观察 (&lt; 30 局)</option>
          <option value="CONFIRMED">已确认 (≥ 30 局)</option>
        </select>
        <button v-if="can('alert:run')" type="button" class="btn primary" :disabled="running" @click="runMonitor">
          {{ running ? '检测中…' : '立即检测' }}
        </button>
      </div>
    </header>

    <div v-if="filteredAlerts.length" class="table-wrap">
      <table class="tabular">
        <thead>
          <tr><th>玩家</th><th>样本数</th><th>KS 统计量</th><th>P 值</th><th>级别</th><th>时间</th></tr>
        </thead>
        <tbody>
          <tr v-for="a in filteredAlerts" :key="a.id">
            <td><strong>{{ a.nickname || `#${a.user_id}` }}</strong> <small class="tip">#{{ a.user_id }}</small></td>
            <td>{{ a.sample_count }}</td>
            <td>{{ a.ks_statistic.toFixed(4) }}</td>
            <td>{{ a.p_value.toFixed(4) }}</td>
            <td>
              <span class="tag" :class="a.sample_count >= 30 ? 'danger' : 'warn'">
                {{ a.sample_count >= 30 ? '已确认' : '初步' }}
              </span>
            </td>
            <td>{{ formatTime(a.created_at) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="empty">{{ alerts.length ? '当前筛选下没有告警记录' : '暂无分布告警记录' }}</p>
  </section>
</template>
