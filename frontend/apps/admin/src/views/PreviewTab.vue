<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { api, type PreviewResult } from '../api'
import { loadPolicyPlayers, policyPlayers, policyPlayersLoaded } from '../composables/usePolicyPlayers'
import { notify } from '../composables/useToast'
import { toPct } from '../utils/format'

const preview = ref<PreviewResult | null>(null)
const previewForm = reactive({ userId: '', totalGames: 0 })
const previewError = ref('')
const previewBusy = ref(false)

async function runPreview() {
  if (previewBusy.value) return
  previewError.value = ''
  const uid = previewForm.userId.trim()
  if (!/^[1-9]\d*$/.test(uid)) {
    previewError.value = '请选择玩家或填写正整数用户 ID'
    return
  }
  const totalGames = Number(previewForm.totalGames)
  if (!Number.isInteger(totalGames) || totalGames < 0) {
    previewError.value = '已打局数必须是大于等于 0 的整数'
    return
  }
  previewBusy.value = true
  try {
    preview.value = await api<PreviewResult>(
      `/api/admin/policies/preview?userId=${encodeURIComponent(uid)}&totalGames=${totalGames}`
    )
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    previewBusy.value = false
  }
}

onMounted(async () => {
  if (!policyPlayersLoaded.value) {
    const list = await loadPolicyPlayers('')
    if (!previewForm.userId && list.length) previewForm.userId = list[0].id
  } else if (!previewForm.userId && policyPlayers.value.length) {
    previewForm.userId = policyPlayers.value[0].id
  }
})
</script>

<template>
  <div class="tab-stack">
    <section class="card">
      <header class="card-head">
        <h3>策略命中预览模拟器</h3>
        <span class="tip">模拟指定玩家在当前局数下会命中哪条发牌策略</span>
      </header>

      <div class="form-grid">
        <label>
          选择玩家
          <select v-model="previewForm.userId">
            <option value="">手动填写 ID</option>
            <option v-for="p in policyPlayers" :key="p.id" :value="p.id">
              {{ p.nickname }} (@{{ p.username }} · #{{ p.id }})
            </option>
          </select>
        </label>
        <label>
          用户 ID
          <input v-model="previewForm.userId" placeholder="正整数 ID" />
        </label>
        <label>
          当前已打局数
          <input v-model.number="previewForm.totalGames" type="number" min="0" />
        </label>
      </div>

      <p v-if="previewError" class="alert">{{ previewError }}</p>

      <div class="act-row">
        <button type="button" class="btn primary" :disabled="previewBusy" @click="runPreview">
          {{ previewBusy ? '检测中…' : '执行命中检测' }}
        </button>
      </div>
    </section>

    <section v-if="preview" class="card preview-result">
      <header class="card-head">
        <h3>模拟结果</h3>
        <span class="tag" :class="preview.hit ? '' : 'muted'">
          {{ preview.hit ? '命中策略' : '纯随机发牌（未命中）' }}
        </span>
      </header>

      <div class="kpis">
        <article class="kpi">
          <span>全局总开关</span>
          <strong>{{ preview.killSwitchEnabled ? '已关闭干预' : '运行中' }}</strong>
        </article>
        <article class="kpi">
          <span>目标玩家</span>
          <strong>#{{ preview.userId }}</strong>
          <small>已打 {{ preview.totalGames }} 局</small>
        </article>
        <article v-if="preview.hit" class="kpi gold">
          <span>命中策略</span>
          <strong>{{ preview.policyName }}</strong>
          <small>规则 #{{ preview.policyId }} · 最多换 {{ preview.maxSwaps ?? 0 }} 张</small>
        </article>
        <article v-if="preview.hit && preview.targetWinrate" class="kpi win">
          <span>目标胜率区间</span>
          <strong>{{ toPct(preview.targetWinrate[0]) }}% ~ {{ toPct(preview.targetWinrate[1]) }}%</strong>
          <small>触发概率 {{ toPct(preview.hitRate ?? 1) }}%</small>
        </article>
      </div>
    </section>
  </div>
</template>

<style scoped>
.tab-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.act-row {
  margin-top: 14px;
}

.preview-result {
  border-color: var(--border-gold);
}
</style>
