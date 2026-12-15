<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, type SystemInfo } from '../api'
import { notify } from '../composables/useToast'
import { formatNumber, formatUptime } from '../utils/format'

const systemInfo = ref<SystemInfo | null>(null)

async function loadSystem() {
  try {
    systemInfo.value = await api<SystemInfo>('/api/sys/system')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

onMounted(loadSystem)
</script>

<template>
  <div class="tab-stack">
    <div v-if="systemInfo" class="kpis">
      <article class="kpi win">
        <span>运行时长</span>
        <strong>{{ formatUptime(systemInfo.uptimeSeconds) }}</strong>
      </article>
      <article class="kpi">
        <span>JVM 堆内存</span>
        <strong>{{ formatNumber(systemInfo.heapUsedMb) }} / {{ formatNumber(systemInfo.heapMaxMb) }} MB</strong>
      </article>
      <article class="kpi">
        <span>活跃线程</span>
        <strong>{{ formatNumber(systemInfo.threads) }}</strong>
      </article>
      <article class="kpi gold">
        <span>在线牌桌</span>
        <strong>{{ systemInfo.tablesOnline }}</strong>
        <small>超级管理员 {{ systemInfo.superAdmins }} 人</small>
      </article>
    </div>

    <section class="card">
      <header class="card-head">
        <h3>运行环境信息</h3>
        <button type="button" class="btn mini" @click="loadSystem">刷新</button>
      </header>
      <p v-if="systemInfo" class="tip">Java 运行时版本：{{ systemInfo.javaVersion }}</p>
      <p v-else class="empty">正在读取系统状态…</p>
    </section>
  </div>
</template>

<style scoped>
.tab-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
</style>
