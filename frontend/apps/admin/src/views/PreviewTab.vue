<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { api, type PreviewResult } from '../api'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { ddzzModeLabel, policyModeLabel, toPct } from '../utils/format'

const dashboard = useDashboardStore()
const ui = useUiStore()

const preview = ref<PreviewResult | null>(null)
const batchResults = ref<PreviewResult[]>([])
const form = reactive({
  userId: '',
  totalGames: 0,
  gameMode: 'CLASSIC' as 'CLASSIC' | 'NO_SHUFFLE'
})
const error = ref('')
const busy = ref(false)
const batchBusy = ref(false)

const checkpoints = [0, 1, 3, 5, 10, 20]

function validateInputs(): { uid: string; totalGames: number } | null {
  error.value = ''
  const uid = form.userId.trim()
  if (!/^[1-9]\d*$/.test(uid)) {
    error.value = '请选择玩家或填写正整数用户 ID'
    return null
  }
  const totalGames = Number(form.totalGames)
  if (!Number.isInteger(totalGames) || totalGames < 0) {
    error.value = '已打局数必须是大于等于 0 的整数'
    return null
  }
  return { uid, totalGames }
}

async function runPreview() {
  if (busy.value) return
  const valid = validateInputs()
  if (!valid) return
  busy.value = true
  try {
    preview.value = await api<PreviewResult>(
      `/api/admin/policies/preview?userId=${encodeURIComponent(valid.uid)}&totalGames=${valid.totalGames}&gameMode=${encodeURIComponent(form.gameMode)}`
    )
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    busy.value = false
  }
}

async function runBatchCurve() {
  if (batchBusy.value) return
  const valid = validateInputs()
  if (!valid) return
  batchBusy.value = true
  try {
    batchResults.value = await Promise.all(
      checkpoints.map((games) =>
        api<PreviewResult>(
          `/api/admin/policies/preview?userId=${encodeURIComponent(valid.uid)}&totalGames=${games}&gameMode=${encodeURIComponent(form.gameMode)}`
        )
      )
    )
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    batchBusy.value = false
  }
}

function previewKpis(result: PreviewResult): KpiItem[] {
  const modeText = ddzzModeLabel(result.gameMode ?? form.gameMode)
  const items: KpiItem[] = [
    {
      label: '全局总开关',
      value: result.killSwitchEnabled ? '运行中' : '已暂停',
      tone: result.killSwitchEnabled ? 'win' : 'loss'
    },
    {
      label: '模拟目标',
      value: `用户 #${result.userId}`,
      sub: `模拟模式：${modeText} · 已打 ${result.totalGames} 局`
    }
  ]
  if (result.hit) {
    items.push(
      {
        label: '命中策略',
        value: result.policyName || `#${result.policyId}`,
        sub: `策略 #${result.policyId} · ${policyModeLabel(result.policyGameMode)} · 最多换 ${result.maxSwaps ?? 0} 张`,
        tone: 'gold'
      },
      {
        label: '期望胜率区间',
        value: result.targetWinrate
          ? `${toPct(result.targetWinrate[0])}% ~ ${toPct(result.targetWinrate[1])}%`
          : '—',
        sub: '命中后将在该区间内调控手牌强度',
        tone: 'win'
      }
    )
  } else {
    items.push({
      label: '命中结果',
      value: '纯随机发牌',
      sub: result.killSwitchEnabled ? '当前条件下无匹配的生效策略' : '全部干预策略已阻断'
    })
  }
  return items
}

onMounted(async () => {
  if (!dashboard.policyPlayersLoaded) {
    const list = await dashboard.loadPolicyPlayers('')
    if (!form.userId && list.length) form.userId = list[0].id
  } else if (!form.userId && dashboard.policyPlayers.length) {
    form.userId = dashboard.policyPlayers[0].id
  }
})
</script>

<template>
  <div class="view-stack">
    <section class="card">
      <header class="card-head">
        <div>
          <h3>策略命中预览模拟器</h3>
          <p class="card-sub">验证指定玩家在单局或多阶段局数节点下命中的发牌规则，不产生任何实际牌局</p>
        </div>
      </header>

      <div class="form-grid">
        <label>
          快速选择玩家
          <select v-model="form.userId">
            <option value="">手动填写 ID</option>
            <option v-for="p in dashboard.policyPlayers" :key="p.id" :value="p.id">
              {{ p.nickname }} (@{{ p.username }} · #{{ p.id }})
            </option>
          </select>
        </label>
        <label>
          用户 ID
          <input v-model="form.userId" class="tabular" placeholder="正整数 ID" />
        </label>
        <label>
          模拟已打局数
          <input v-model.number="form.totalGames" class="tabular" type="number" min="0" />
        </label>
        <label>
          斗地主模式
          <select v-model="form.gameMode">
            <option value="CLASSIC">经典模式</option>
            <option value="NO_SHUFFLE">不洗牌模式</option>
          </select>
        </label>
      </div>

      <p v-if="error" class="alert" style="margin-top: 12px">{{ error }}</p>

      <div class="act-row">
        <button type="button" class="btn primary" :disabled="busy" @click="runPreview">
          {{ busy ? '检测中…' : '执行单点命中检测' }}
        </button>
        <button type="button" class="btn" :disabled="batchBusy" @click="runBatchCurve">
          {{ batchBusy ? '推演中…' : '多局数阶段预演（0 / 1 / 3 / 5 / 10 / 20 局）' }}
        </button>
      </div>
    </section>

    <section v-if="preview" class="card highlight-card">
      <header class="card-head">
        <div class="card-title-group">
          <h3>单点模拟结果</h3>
          <StatusBadge :tone="(preview.gameMode ?? form.gameMode) === 'NO_SHUFFLE' ? 'gold' : 'info'">
            {{ ddzzModeLabel(preview.gameMode ?? form.gameMode) }}
          </StatusBadge>
        </div>
        <StatusBadge :tone="preview.hit ? 'win' : 'muted'" dot>
          {{ preview.hit ? '命中发牌策略' : '纯随机发牌（未命中）' }}
        </StatusBadge>
      </header>
      <KpiStrip :items="previewKpis(preview)" :columns="preview.hit ? 4 : 3" />
    </section>

    <section v-if="batchResults.length" class="card">
      <header class="card-head">
        <div>
          <h3>多阶段局数命中轨迹 · 用户 #{{ batchResults[0].userId }}</h3>
          <p class="card-sub">
            模拟模式：{{ ddzzModeLabel(batchResults[0].gameMode ?? form.gameMode) }} · 直观验证新手保护期切出点与高优先级策略覆盖范围
          </p>
        </div>
      </header>

      <div class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>已打局数节点</th>
              <th>命中状态</th>
              <th>命中策略</th>
              <th>适用模式</th>
              <th>胜率目标</th>
              <th class="num">最大换牌数</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in batchResults" :key="row.totalGames">
              <td><strong>第 {{ row.totalGames }} 局</strong></td>
              <td>
                <StatusBadge :tone="row.hit ? 'gold' : 'muted'" dot>
                  {{ row.hit ? '命中策略' : '纯随机' }}
                </StatusBadge>
              </td>
              <td>{{ row.hit ? `${row.policyName} (#${row.policyId})` : '—' }}</td>
              <td>
                <StatusBadge v-if="row.hit" :tone="row.policyGameMode === 'NO_SHUFFLE' ? 'gold' : row.policyGameMode === 'CLASSIC' ? 'info' : 'muted'">
                  {{ policyModeLabel(row.policyGameMode) }}
                </StatusBadge>
                <span v-else class="txt-muted">—</span>
              </td>
              <td>
                {{ row.hit && row.targetWinrate ? `${toPct(row.targetWinrate[0])}% ~ ${toPct(row.targetWinrate[1])}%` : '—' }}
              </td>
              <td class="num">{{ row.hit ? `${row.maxSwaps ?? 0} 张` : '—' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<style scoped>
.act-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 14px;
}

.highlight-card {
  border-color: var(--border-gold);
}
</style>
