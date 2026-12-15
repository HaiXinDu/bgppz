<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import { formatRtp, type RuleVersionReport } from '../gameRules'

const props = defineProps<{ root: string; current: number }>()
const report = ref<RuleVersionReport | null>(null)
const loading = ref(false)
const error = ref('')
const controller = new AbortController()

async function refresh() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    report.value = await api<RuleVersionReport>(props.root + '/version-stats', { signal: controller.signal })
  } catch (e) {
    if (!controller.signal.aborted) error.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

onMounted(refresh)
onBeforeUnmount(() => controller.abort())
</script>

<template>
  <div class="report" :aria-busy="loading">
    <div class="summary">
      <small>仅统计已结算且与真人流水相符的局次，v0 为内置规则。</small>
      <button type="button" class="btn mini" :disabled="loading" @click="refresh">
        {{ loading ? '统计中…' : '刷新统计' }}
      </button>
    </div>
    <p v-if="error" class="alert" role="alert">{{ error }}</p>
    <template v-else-if="report">
      <div v-if="report.versions.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>版本</th><th>真实局数</th><th>有效投入</th><th>实际返还</th><th>实际 RTP</th><th>基准 RTP</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in report.versions" :key="row.version">
              <td><strong :class="{ 'txt-gold': row.version === current }">v{{ row.version }}</strong></td>
              <td>{{ row.rounds.toLocaleString() }}</td>
              <td>{{ row.totalBet.toLocaleString() }}</td>
              <td>{{ row.totalPayout.toLocaleString() }}</td>
              <td>
                <strong>{{ formatRtp(row.actualRtp) }}</strong>
                <div v-if="row.actualRtp != null" aria-hidden="true" class="track">
                  <i :style="{ width: Math.min(100, row.actualRtp) + '%' }" />
                </div>
              </td>
              <td>{{ formatRtp(row.expectedRtp) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">暂无可统计的规则版本</p>
      <small>{{ report.referenceMethod }}</small>
      <small v-if="report.betAmount != null">
        {{ report.strategy }} · 单局初始投入 {{ report.betAmount.toLocaleString() }} · 赔付上限 {{ report.payoutLimit.toLocaleString() }}
      </small>
    </template>
  </div>
</template>

<style scoped>
.report { display: grid; min-width: 0; gap: 10px; }
.summary { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; }
small { font-size: 12px; color: var(--text-secondary); }
table { width: 100%; white-space: nowrap; }
td:not(:first-child), th:not(:first-child) { text-align: right; }
.track { height: 3px; background: var(--border-default); margin-top: 5px; border-radius: 4px; }
.track i { display: block; height: 100%; border-radius: inherit; background: var(--accent-gold); }
</style>
