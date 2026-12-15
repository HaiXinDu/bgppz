<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type SystemInfo } from '../api'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useUiStore } from '../stores/ui'
import { formatNumber, formatUptime } from '../utils/format'

const ui = useUiStore()

const systemInfo = ref<SystemInfo | null>(null)
const loading = ref(false)
const autoPoll = ref(false)
let timer: number | undefined

const heapPercent = computed(() => {
  if (!systemInfo.value || !systemInfo.value.heapMaxMb) return 0
  return Math.min(100, Math.round((systemInfo.value.heapUsedMb / systemInfo.value.heapMaxMb) * 100))
})

const heapTone = computed<'win' | 'warn' | 'loss'>(() => {
  if (heapPercent.value >= 85) return 'loss'
  if (heapPercent.value >= 65) return 'warn'
  return 'win'
})

const kpis = computed<KpiItem[]>(() => {
  if (!systemInfo.value) return []
  return [
    {
      label: '服务连续运行时长',
      value: formatUptime(systemInfo.value.uptimeSeconds),
      tone: 'win',
      sub: '进程健康运行中'
    },
    {
      label: 'JVM 堆内存使用率',
      value: `${heapPercent.value}%`,
      tone: heapTone.value,
      sub: `${formatNumber(systemInfo.value.heapUsedMb)} / ${formatNumber(systemInfo.value.heapMaxMb)} MB`
    },
    {
      label: '活跃工作线程',
      value: formatNumber(systemInfo.value.threads),
      sub: '当前 JVM 活动线程数'
    },
    {
      label: '在线斗地主牌桌',
      value: formatNumber(systemInfo.value.tablesOnline),
      tone: 'gold',
      sub: `超级管理员账号 ${systemInfo.value.superAdmins} 人`
    }
  ]
})

async function loadSystem() {
  loading.value = true
  try {
    systemInfo.value = await api<SystemInfo>('/api/sys/system')
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadSystem()
  timer = window.setInterval(() => {
    if (autoPoll.value) void loadSystem()
  }, 15_000)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})

defineExpose({ reload: loadSystem })
</script>

<template>
  <div class="view-stack">
    <KpiStrip :items="kpis" :loading="loading && !systemInfo" :skeleton-count="4" :columns="4" />

    <div class="grid-2">
      <section class="card">
        <header class="card-head">
          <div>
            <h3>JVM 堆内存实时水位</h3>
            <p class="card-sub">超过 85% 建议排查大对象缓存或扩容内存上限</p>
          </div>
          <StatusBadge :tone="heapTone === 'loss' ? 'danger' : heapTone" dot>
            {{ heapTone === 'loss' ? '高负载' : heapTone === 'warn' ? '中等水位' : '健康充裕' }}
          </StatusBadge>
        </header>

        <div v-if="systemInfo" class="meter-box tabular">
          <div class="meter-head">
            <span>已使用 <strong>{{ formatNumber(systemInfo.heapUsedMb) }} MB</strong></span>
            <span>上限 <strong>{{ formatNumber(systemInfo.heapMaxMb) }} MB</strong></span>
          </div>
          <div class="meter-track">
            <div class="meter-fill" :class="heapTone" :style="{ width: `${heapPercent}%` }"></div>
          </div>
          <div class="meter-ticks">
            <span>0%</span>
            <span>50%</span>
            <span>85% 警戒</span>
            <span>100%</span>
          </div>
        </div>
        <p v-else class="empty">正在读取内存水位…</p>
      </section>

      <section class="card">
        <header class="card-head">
          <div>
            <h3>运行环境与节点清单</h3>
            <p class="card-sub">后端核心运行参数</p>
          </div>
          <div class="sys-ops">
            <label class="poll-check">
              <input v-model="autoPoll" type="checkbox" />
              <span>15s 刷新</span>
            </label>
            <button type="button" class="btn mini" :disabled="loading" @click="loadSystem">
              <WzIcon name="refresh" :size="13" />
              <span>刷新</span>
            </button>
          </div>
        </header>

        <div v-if="systemInfo" class="env-list tabular">
          <div class="env-row"><span>Java 运行时</span><strong class="mono">{{ systemInfo.javaVersion }}</strong></div>
          <div class="env-row"><span>服务已运行</span><strong>{{ formatUptime(systemInfo.uptimeSeconds) }}</strong></div>
          <div class="env-row"><span>在线斗地主牌桌</span><strong>{{ systemInfo.tablesOnline }} 桌</strong></div>
          <div class="env-row"><span>超级管理员数量</span><strong>{{ systemInfo.superAdmins }} 人</strong></div>
        </div>
        <p v-else class="empty">正在读取运行环境…</p>
      </section>
    </div>
  </div>
</template>

<style scoped>
.meter-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.meter-head {
  display: flex;
  justify-content: space-between;
  font-size: 12.5px;
  color: var(--text-secondary);
}

.meter-head strong {
  color: var(--text-primary);
}

.meter-track {
  height: 12px;
  border-radius: 999px;
  background: var(--bg-inset);
  border: 1px solid var(--border-subtle);
  overflow: hidden;
}

.meter-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 320ms var(--ease-snappy);
}

.meter-fill.win { background: linear-gradient(90deg, #10b981, #34d399); }
.meter-fill.warn { background: linear-gradient(90deg, #d97706, #f59e0b); }
.meter-fill.loss { background: linear-gradient(90deg, #e11d48, #f43f5e); }

.meter-ticks {
  display: flex;
  justify-content: space-between;
  font-size: 10.5px;
  color: var(--text-muted);
}

.sys-ops {
  display: flex;
  align-items: center;
  gap: 10px;
}

.poll-check {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--text-secondary);
  cursor: pointer;
}

.poll-check input {
  accent-color: var(--accent-gold);
}

.env-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.env-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 9px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  font-size: 12.5px;
}

.env-row span {
  color: var(--text-muted);
}
</style>
