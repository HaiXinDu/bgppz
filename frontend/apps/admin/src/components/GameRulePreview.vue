<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { api } from '../api'
import { formatRtp, type RulePreview } from '../gameRules'
import CopyChip from './ui/CopyChip.vue'

const props = defineProps<{
  root: string
  code: string
  rules: Record<string, unknown> | null
  disabled: boolean
}>()

const competitive = computed(() => ['ddzz', 'mahjong', 'holdem'].includes(props.code))
const samples = ref<number | string>(10000)
const seed = ref('')
const bet = ref<number | string>('')
const result = ref<RulePreview | null>(null)
const running = ref(false)
const error = ref('')
let request: AbortController | undefined

function reset() {
  request?.abort()
  request = undefined
  result.value = null
  error.value = ''
  running.value = false
}

watch([() => props.rules, () => props.root, samples, seed, bet], reset)
onBeforeUnmount(reset)

async function simulate() {
  if (running.value || props.disabled || !props.rules) return
  reset()
  const controller = new AbortController()
  request = controller
  running.value = true
  try {
    const response = await api<RulePreview>(props.root + '/simulate', {
      method: 'POST',
      signal: controller.signal,
      body: JSON.stringify({
        rules: props.rules,
        samples: competitive.value ? undefined : samples.value,
        seed: seed.value.trim() || undefined,
        betAmount: bet.value || undefined
      })
    })
    if (!controller.signal.aborted) result.value = response
  } catch (e) {
    if (!controller.signal.aborted) error.value = e instanceof Error ? e.message : String(e)
  } finally {
    if (!controller.signal.aborted) running.value = false
  }
}
</script>

<template>
  <section class="preview" :aria-busy="running">
    <form class="controls" @submit.prevent="simulate">
      <template v-if="!competitive">
        <label>抽样次数
          <input v-model.number="samples" type="number" class="input tabular" min="1" max="100000" step="1" required :disabled="running" />
        </label>
        <label>单局初始投入
          <input v-model.number="bet" type="number" class="input tabular" min="1" step="1" placeholder="默认最低合法值" :disabled="running" />
        </label>
        <label>固定种子
          <input v-model="seed" class="input" maxlength="128" placeholder="留空随机生成" :disabled="running" />
        </label>
      </template>
      <span v-else class="tip">竞技玩法仅预览参数与适用边界</span>
      <button type="submit" class="btn" :disabled="disabled || running || !rules">
        {{ running ? '模拟中…' : '模拟预览' }}
      </button>
    </form>
    <small v-if="!competitive" class="tip">最多抽样 100000 局。预览使用编辑器参数，不保存或发布。</small>
    <p v-if="error" role="alert" class="alert">{{ error }}</p>
    <div v-if="result" class="result" role="status">
      <header>
        <strong>{{ result.rounds ? '模拟结果' : '参数摘要' }}</strong>
        <span class="tip">耗时 {{ result.elapsedMs.toLocaleString() }} ms</span>
      </header>
      <template v-if="result.rounds">
        <div class="metrics tabular">
          <div><small>模拟 RTP</small><b>{{ formatRtp(result.rtp) }}</b></div>
          <div><small>中奖率</small><b>{{ formatRtp(result.winRate) }}</b></div>
          <div><small>峰值赔付</small><b>{{ result.maxPayout.toLocaleString() }}</b></div>
          <div><small>模拟局数</small><b>{{ result.rounds.toLocaleString() }}</b></div>
          <div><small>总投入</small><b>{{ result.totalBet.toLocaleString() }}</b></div>
          <div><small>总返还</small><b>{{ result.totalPayout.toLocaleString() }}</b></div>
        </div>
        <div class="details">
          <span>单局初始投入 {{ result.betAmount.toLocaleString() }}</span>
          <span :class="{ 'txt-warn': result.capReached }">
            {{ result.capReached ? '已触及赔付上限' : '未触及赔付上限' }} · {{ result.payoutLimit.toLocaleString() }}
          </span>
        </div>
        <div v-if="result.seed" class="details">
          <span>本次种子</span>
          <CopyChip :value="result.seed" label="本次种子" truncate />
        </div>
      </template>
      <template v-else>
        <div class="details"><span>赔付上限 {{ result.payoutLimit.toLocaleString() }}</span></div>
        <div class="details"><code v-for="(value, key) in result.rules" :key="key">{{ key }} = {{ value }}</code></div>
      </template>
      <small>{{ result.strategy }}</small>
      <small v-if="result.rounds">返还大于零即计为中奖，包含和局退本。抽样结果会波动。</small>
    </div>
  </section>
</template>

<style scoped>
.preview, .result { display: grid; gap: 10px; min-width: 0; color: var(--text-secondary); font-size: 13px; }
.controls, .details, header { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 14px; }
.controls { align-items: end; }
label { display: grid; gap: 5px; flex: 1 1 130px; min-width: 0; font-size: 12px; }
label .input { width: 100%; min-width: 0; }
header { justify-content: space-between; }
strong { color: var(--accent-gold-hi); }
.result { padding: 14px; background: var(--bg-inset); border: 1px solid var(--border-default); border-radius: var(--radius-md); }
.metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
b { display: block; font-size: 17px; color: var(--text-primary); margin-top: 3px; overflow-wrap: anywhere; }
small, .details { color: var(--text-secondary); font-size: 12px; overflow-wrap: anywhere; }
@media (max-width: 520px) { .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
