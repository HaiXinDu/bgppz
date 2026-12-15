<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { api, type Policy, type PolicyPlayerOption } from '../api'
import { can } from '../composables/useAdminSession'
import {
  loadPolicyPlayers,
  policyPlayerCache,
  policyPlayers,
  policyPlayersLoaded,
  policyPlayersLoading
} from '../composables/usePolicyPlayers'
import { notify } from '../composables/useToast'
import {
  formatFreqText,
  formatPolicyTarget,
  hitOutOfTenLabel,
  parseUserIds,
  strengthLevelLabel,
  toPct
} from '../utils/format'

const props = defineProps<{
  policies: Policy[]
}>()

const emit = defineEmits<{
  updated: []
}>()

interface StrengthTier {
  key: 'mild' | 'strong' | 'super'
  label: string
  badge: string
  desc: string
  winrateMinPct: number
  winrateMaxPct: number
  maxSwaps: number
}

interface FreqPreset {
  key: 'free' | 'balanced' | 'strict'
  label: string
  cooldownWindow: number
  cooldownMax: number
  dailyQuota: number
}

const strengthTiers: StrengthTier[] = [
  { key: 'mild', label: '小幅好牌', badge: '很自然', desc: '手牌更顺，玩家几乎察觉不到', winrateMinPct: 52, winrateMaxPct: 58, maxSwaps: 2 },
  { key: 'strong', label: '明显好牌', badge: '推荐', desc: '常拿大牌/顺子，胜率明显更高', winrateMinPct: 58, winrateMaxPct: 68, maxSwaps: 4 },
  { key: 'super', label: '超强王炸牌', badge: '强压制', desc: '更容易拿王、2 或炸弹，牌力很强', winrateMinPct: 68, winrateMaxPct: 80, maxSwaps: 6 }
]

const freqPresets: FreqPreset[] = [
  { key: 'free', label: '不限连发（按概率出）', cooldownWindow: 10, cooldownMax: 10, dailyQuota: 500 },
  { key: 'balanced', label: '适度防连刷（每5局限2次）', cooldownWindow: 5, cooldownMax: 2, dailyQuota: 50 },
  { key: 'strict', label: '严格防察觉（每20局限1次）', cooldownWindow: 20, cooldownMax: 1, dailyQuota: 20 }
]

const probQuickOptions = [
  { label: '偶尔 20%', value: 20 },
  { label: '适中 30%', value: 30 },
  { label: '一半 50%', value: 50 },
  { label: '很高 80%', value: 80 },
  { label: '必出 100%', value: 100 }
]

const newbieQuickGames = [3, 5, 10]

function blankPolicy() {
  return {
    name: '',
    gameCode: 'ddzz',
    targetType: 'NEWBIE',
    targetValue: '5',
    winrateMinPct: 58,
    winrateMaxPct: 68,
    hitRatePct: 50,
    maxSwaps: 4,
    cooldownWindow: 10,
    cooldownMax: 10,
    dailyQuota: 500,
    priority: 10,
    status: 'ACTIVE'
  }
}

const form = reactive(blankPolicy())
const editingId = ref<number | null>(null)
const formError = ref('')
const showAdvancedPolicy = ref(false)
const savingPolicy = ref(false)
const policyFormCardRef = ref<HTMLElement | null>(null)
const policyFilter = reactive({ keyword: '', status: 'ALL' })
const policyPlayerKeyword = ref('')
const selectedPlayerIds = ref<string[]>([])
let playerSearchTimer: number | undefined

function syncTargetValueFromSelection() {
  form.targetValue = selectedPlayerIds.value.join(',')
}

function togglePlayerSelection(player: PolicyPlayerOption) {
  policyPlayerCache[player.id] = player
  const idx = selectedPlayerIds.value.indexOf(player.id)
  if (idx >= 0) selectedPlayerIds.value.splice(idx, 1)
  else selectedPlayerIds.value.push(player.id)
  syncTargetValueFromSelection()
}

function removeSelectedPlayer(id: string) {
  selectedPlayerIds.value = selectedPlayerIds.value.filter((item) => item !== id)
  syncTargetValueFromSelection()
}

function formatPlayerChip(id: string): string {
  const player = policyPlayerCache[id]
  return player ? `${player.nickname} (@${player.username}) · #${player.id}` : `玩家 #${id}`
}

watch(policyPlayerKeyword, (val) => {
  if (playerSearchTimer) window.clearTimeout(playerSearchTimer)
  playerSearchTimer = window.setTimeout(() => {
    if (form.targetType === 'USER') {
      void loadPolicyPlayers(val)
    }
  }, 300)
})

watch(
  () => form.targetType,
  (next, prev) => {
    if (next === 'ALL') {
      selectedPlayerIds.value = []
      form.targetValue = '*'
    } else if (next === 'USER') {
      selectedPlayerIds.value = form.targetValue === '*' ? [] : parseUserIds(form.targetValue)
      syncTargetValueFromSelection()
      if (!policyPlayersLoaded.value) void loadPolicyPlayers()
    } else {
      selectedPlayerIds.value = []
      if ((prev === 'ALL' || prev === 'USER') && (form.targetValue === '*' || !form.targetValue || form.targetValue.includes(','))) {
        form.targetValue = '5'
      }
    }
  }
)

const activeStrengthKey = computed(() => {
  const min = Number(form.winrateMinPct)
  const max = Number(form.winrateMaxPct)
  return strengthTiers.find((t) => t.winrateMinPct === min && t.winrateMaxPct === max)?.key ?? 'custom'
})

const activeFreqKey = computed(() => {
  const win = Number(form.cooldownWindow)
  const max = Number(form.cooldownMax)
  if (max >= win) return 'free'
  return freqPresets.find((f) => f.cooldownWindow === win && f.cooldownMax === max)?.key ?? 'custom'
})

const autoPolicyName = computed(() => {
  const target = form.targetType === 'NEWBIE'
    ? `新手前${form.targetValue || 5}局`
    : form.targetType === 'USER'
      ? `指定玩家(${selectedPlayerIds.value.length}人)`
      : '全部玩家'
  const level = strengthLevelLabel((Number(form.winrateMinPct) || 0) / 100, (Number(form.winrateMaxPct) || 0) / 100)
  const hit = Math.round(Number(form.hitRatePct) || 0)
  return `${target}·${level}(${hit}%)`.slice(0, 64)
})

const policySummary = computed(() => {
  const target = formatPolicyTarget({ targetType: form.targetType, targetValue: form.targetValue }, policyPlayerCache)
  const hit = Math.round(Number(form.hitRatePct) || 0)
  const level = strengthLevelLabel((Number(form.winrateMinPct) || 0) / 100, (Number(form.winrateMaxPct) || 0) / 100)
  const freq = formatFreqText(Number(form.cooldownWindow) || 1, Number(form.cooldownMax) || 0)
  const state = form.status === 'ACTIVE' ? '保存后立即生效。' : '当前为停用状态，保存后暂不生效。'
  return `对「${target}」，${hitOutOfTenLabel(hit)}（${hit}%）拿到「${level}」，${freq}。${state}`
})

const filteredPolicies = computed(() => {
  const keyword = policyFilter.keyword.trim().toLowerCase()
  return props.policies.filter((policy) => {
    const matchKeyword = !keyword
      || policy.name.toLowerCase().includes(keyword)
      || String(policy.id).includes(keyword)
      || policy.targetValue.toLowerCase().includes(keyword)
      || formatPolicyTarget(policy, policyPlayerCache).toLowerCase().includes(keyword)
    const matchStatus = policyFilter.status === 'ALL'
      || (policyFilter.status === 'ACTIVE' ? policy.active : !policy.active)
    return matchKeyword && matchStatus
  })
})

function selectStrengthTier(tier: StrengthTier) {
  form.winrateMinPct = tier.winrateMinPct
  form.winrateMaxPct = tier.winrateMaxPct
  form.maxSwaps = tier.maxSwaps
}

function selectFreqPreset(preset: FreqPreset) {
  form.cooldownWindow = preset.cooldownWindow
  form.cooldownMax = preset.cooldownMax
  form.dailyQuota = preset.dailyQuota
}

function resetForm() {
  Object.assign(form, blankPolicy())
  selectedPlayerIds.value = []
  editingId.value = null
  formError.value = ''
}

function startCreatePolicy() {
  resetForm()
  policyFormCardRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function editPolicy(policy: Policy) {
  Object.assign(form, {
    name: policy.name,
    gameCode: policy.gameCode,
    targetType: policy.targetType,
    targetValue: policy.targetValue,
    winrateMinPct: toPct(policy.targetWinrateMin),
    winrateMaxPct: toPct(policy.targetWinrateMax),
    hitRatePct: toPct(policy.hitRate ?? 1),
    maxSwaps: policy.maxSwaps,
    cooldownWindow: policy.cooldownWindow,
    cooldownMax: policy.cooldownMax,
    dailyQuota: policy.dailyQuota,
    priority: policy.priority,
    status: policy.active ? 'ACTIVE' : 'PAUSED'
  })
  if (policy.targetType === 'USER') {
    selectedPlayerIds.value = parseUserIds(policy.targetValue)
    syncTargetValueFromSelection()
    if (!policyPlayersLoaded.value) void loadPolicyPlayers()
  } else {
    selectedPlayerIds.value = []
  }
  editingId.value = policy.id
  formError.value = ''
  policyFormCardRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function validatePolicy(): string {
  if (!form.gameCode.trim()) return '请选择或填写游戏'
  const rawTarget = form.targetValue.trim()
  if (form.targetType === 'NEWBIE' && !/^[1-9]\d*$/.test(rawTarget)) {
    return '新手局数请填写大于 0 的整数（例如 5）'
  }
  if (form.targetType === 'USER' && !selectedPlayerIds.value.length) {
    return '请至少选择一位指定玩家'
  }
  const wMin = Number(form.winrateMinPct)
  const wMax = Number(form.winrateMaxPct)
  const hRate = Number(form.hitRatePct)
  if (!Number.isFinite(wMin) || !Number.isFinite(wMax) || wMin < 0 || wMax > 100 || wMin >= wMax) {
    return '请填写合法的期望胜率区间（0%~100%，且下限小于上限）'
  }
  if (!Number.isFinite(hRate) || hRate <= 0 || hRate > 100) {
    return '拿到好牌的概率需在 1%~100% 之间'
  }
  if (form.maxSwaps < 0 || form.maxSwaps > 17) return '单局换牌上限需在 0~17 张之间'
  if (form.cooldownWindow < 1 || form.cooldownMax < 0 || form.cooldownMax > form.cooldownWindow) {
    return '冷却窗口参数不合法'
  }
  return ''
}

async function savePolicy() {
  if (savingPolicy.value) return
  formError.value = validatePolicy()
  if (formError.value) return
  const resolvedName = (form.name.trim() || autoPolicyName.value).slice(0, 64)
  const body = {
    name: resolvedName,
    gameCode: form.gameCode.trim(),
    targetType: form.targetType,
    targetValue: form.targetType === 'ALL' ? '*' : form.targetValue.trim(),
    winrateMin: Number((Number(form.winrateMinPct) / 100).toFixed(4)),
    winrateMax: Number((Number(form.winrateMaxPct) / 100).toFixed(4)),
    hitRate: Number((Number(form.hitRatePct) / 100).toFixed(4)),
    maxSwaps: Number(form.maxSwaps),
    cooldownWindow: Number(form.cooldownWindow),
    cooldownMax: Number(form.cooldownMax),
    dailyQuota: Number(form.dailyQuota),
    priority: Number(form.priority),
    status: form.status
  }
  savingPolicy.value = true
  try {
    if (editingId.value) {
      await api(`/api/admin/policies/${editingId.value}`, { method: 'PUT', body: JSON.stringify(body) })
      notify('策略已更新')
    } else {
      await api('/api/admin/policies', { method: 'POST', body: JSON.stringify(body) })
      notify('策略已创建')
    }
    resetForm()
    emit('updated')
  } catch (e) {
    formError.value = e instanceof Error ? e.message : String(e)
  } finally {
    savingPolicy.value = false
  }
}

async function changeStatus(policy: Policy, status: 'ACTIVE' | 'PAUSED') {
  try {
    await api(`/api/admin/policies/${policy.id}/status?status=${status}`, { method: 'POST' })
    notify(`策略 ${policy.id} 已${status === 'ACTIVE' ? '启用' : '停用'}`)
    emit('updated')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

onMounted(() => {
  if (!policyPlayersLoaded.value) void loadPolicyPlayers('')
})
</script>

<template>
  <div class="tab-stack">
    <section class="card">
      <header class="card-head">
        <h3>已配置的发牌规则</h3>
        <div class="filters">
          <input v-model="policyFilter.keyword" placeholder="搜索规则名 / 玩家" />
          <select v-model="policyFilter.status">
            <option value="ALL">全部状态</option>
            <option value="ACTIVE">仅启用</option>
            <option value="PAUSED">已停用</option>
          </select>
          <button v-if="can('policy:write')" type="button" class="btn primary" @click="startCreatePolicy">
            + 新建规则
          </button>
        </div>
      </header>

      <div v-if="filteredPolicies.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>规则名称</th>
              <th>目标对象</th>
              <th>胜率目标 / 触发率</th>
              <th>频控</th>
              <th>状态</th>
              <th v-if="can('policy:write')">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="p in filteredPolicies" :key="p.id">
              <td><strong>{{ p.name }}</strong> <small class="tip">#{{ p.id }}</small></td>
              <td>{{ formatPolicyTarget(p, policyPlayerCache) }}</td>
              <td>{{ toPct(p.targetWinrateMin) }}%~{{ toPct(p.targetWinrateMax) }}% · {{ toPct(p.hitRate ?? 1) }}%</td>
              <td>{{ formatFreqText(p.cooldownWindow, p.cooldownMax) }}</td>
              <td>
                <span class="tag" :class="p.active ? '' : 'muted'">{{ p.active ? '启用中' : '已停用' }}</span>
              </td>
              <td v-if="can('policy:write')" class="op-cell">
                <button type="button" class="btn mini" @click="editPolicy(p)">编辑</button>
                <button
                  type="button"
                  class="btn mini"
                  :class="p.active ? 'danger' : 'primary'"
                  @click="changeStatus(p, p.active ? 'PAUSED' : 'ACTIVE')"
                >
                  {{ p.active ? '停用' : '启用' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">{{ policies.length ? '没有匹配的发牌规则' : '暂无发牌规则' }}</p>
    </section>

    <section v-if="can('policy:write')" ref="policyFormCardRef" class="card policy-editor">
      <header class="card-head">
        <h3>{{ editingId ? `编辑规则 #${editingId}` : '新建策略' }}</h3>
        <button v-if="editingId" type="button" class="btn mini ghost" @click="resetForm">取消编辑</button>
      </header>

      <div class="wizard-step">
        <h4>第 1 步 · 给谁发好牌</h4>
        <div class="pill-row">
          <button type="button" class="pill" :class="{ on: form.targetType === 'NEWBIE' }" @click="form.targetType = 'NEWBIE'">新手前几局</button>
          <button type="button" class="pill" :class="{ on: form.targetType === 'USER' }" @click="form.targetType = 'USER'">指定玩家</button>
          <button type="button" class="pill" :class="{ on: form.targetType === 'ALL' }" @click="form.targetType = 'ALL'">全部玩家</button>
        </div>

        <div v-if="form.targetType === 'NEWBIE'" class="sub-box">
          <span>前</span>
          <button
            v-for="g in newbieQuickGames"
            :key="g"
            type="button"
            class="pill sm"
            :class="{ on: form.targetValue === String(g) }"
            @click="form.targetValue = String(g)"
          >
            {{ g }} 局
          </button>
          <input v-model="form.targetValue" class="num-input tabular" placeholder="局数" />
        </div>

        <div v-if="form.targetType === 'USER'" class="player-picker">
          <input v-model="policyPlayerKeyword" placeholder="搜索玩家昵称 / 用户名" />
          <div v-if="selectedPlayerIds.length" class="selected-chips">
            <button
              v-for="id in selectedPlayerIds"
              :key="id"
              type="button"
              class="chip"
              @click="removeSelectedPlayer(id)"
            >
              {{ formatPlayerChip(id) }} ×
            </button>
          </div>
          <div class="player-grid">
            <button
              v-for="pl in policyPlayers"
              :key="pl.id"
              type="button"
              class="player-opt"
              :class="{ on: selectedPlayerIds.includes(pl.id) }"
              @click="togglePlayerSelection(pl)"
            >
              <strong>{{ pl.nickname }}</strong>
              <small>@{{ pl.username }} · #{{ pl.id }}</small>
            </button>
            <span v-if="policyPlayersLoading" class="tip">正在搜索…</span>
          </div>
        </div>
      </div>

      <div class="wizard-step">
        <h4>第 2 步 · 发多好的牌 & 触发概率</h4>
        <div class="tier-grid">
          <button
            v-for="t in strengthTiers"
            :key="t.key"
            type="button"
            class="tier-card"
            :class="{ on: activeStrengthKey === t.key }"
            @click="selectStrengthTier(t)"
          >
            <div class="tc-top"><strong>{{ t.label }}</strong><span class="tag muted">{{ t.badge }}</span></div>
            <small>{{ t.desc }}</small>
          </button>
        </div>

        <div class="pill-row">
          <button
            v-for="p in probQuickOptions"
            :key="p.value"
            type="button"
            class="pill sm"
            :class="{ on: Number(form.hitRatePct) === p.value }"
            @click="form.hitRatePct = p.value"
          >
            {{ p.label }}
          </button>
        </div>
      </div>

      <div class="wizard-step">
        <h4>第 3 步 · 频控保护 & 生效方式</h4>
        <div class="pill-row">
          <button
            v-for="f in freqPresets"
            :key="f.key"
            type="button"
            class="pill sm"
            :class="{ on: activeFreqKey === f.key }"
            @click="selectFreqPreset(f)"
          >
            {{ f.label }}
          </button>
        </div>

        <button type="button" class="btn mini ghost" @click="showAdvancedPolicy = !showAdvancedPolicy">
          {{ showAdvancedPolicy ? '收起高级参数' : '展开高级参数' }}
        </button>

        <div v-if="showAdvancedPolicy" class="form-grid adv-grid">
          <label>规则名称（留空自动生成）<input v-model="form.name" :placeholder="autoPolicyName" /></label>
          <label>胜率下限 %<input v-model.number="form.winrateMinPct" type="number" /></label>
          <label>胜率上限 %<input v-model.number="form.winrateMaxPct" type="number" /></label>
          <label>触发概率 %<input v-model.number="form.hitRatePct" type="number" /></label>
          <label>最大换牌数<input v-model.number="form.maxSwaps" type="number" /></label>
          <label>冷却窗口局数<input v-model.number="form.cooldownWindow" type="number" /></label>
          <label>窗口最多触发<input v-model.number="form.cooldownMax" type="number" /></label>
          <label>每日配额<input v-model.number="form.dailyQuota" type="number" /></label>
          <label>优先级<input v-model.number="form.priority" type="number" /></label>
        </div>
      </div>

      <p class="summary-bar">{{ policySummary }}</p>
      <p v-if="formError" class="alert">{{ formError }}</p>

      <div class="save-row">
        <label class="active-check">
          <input
            type="checkbox"
            :checked="form.status === 'ACTIVE'"
            @change="form.status = ($event.target as HTMLInputElement).checked ? 'ACTIVE' : 'PAUSED'"
          />
          <span>保存后立即启用</span>
        </label>
        <button type="button" class="btn primary" :disabled="savingPolicy" @click="savePolicy">
          {{ editingId ? '保存修改' : '保存规则' }}
        </button>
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

.op-cell {
  display: flex;
  gap: 6px;
}

.wizard-step {
  padding: 14px 0;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.wizard-step h4 {
  margin: 0;
  font-size: 13px;
  color: var(--accent-gold-hi);
}

.pill-row,
.sub-box,
.selected-chips {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.pill,
.chip {
  height: 32px;
  padding: 0 13px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.pill.sm {
  height: 28px;
  padding: 0 11px;
}

.pill.on,
.chip {
  border-color: var(--border-gold);
  background: rgba(226, 181, 102, 0.14);
  color: var(--accent-gold-hi);
}

.num-input {
  width: 72px;
  height: 28px;
  padding: 0 8px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font-size: 12px;
}

.player-picker {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.player-picker input {
  max-width: 280px;
  height: 34px;
  padding: 0 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
}

.player-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(165px, 1fr));
  gap: 8px;
  max-height: 180px;
  overflow-y: auto;
}

.player-opt {
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  text-align: left;
  cursor: pointer;
}

.player-opt.on {
  border-color: var(--accent-gold);
  background: rgba(226, 181, 102, 0.12);
}

.player-opt strong {
  display: block;
  font-size: 12.5px;
}

.player-opt small {
  color: var(--text-muted);
  font-size: 11px;
}

.tier-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.tier-card {
  padding: 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  text-align: left;
  cursor: pointer;
}

.tier-card.on {
  border-color: var(--accent-gold);
  background: rgba(226, 181, 102, 0.12);
}

.tc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}

.tier-card small {
  color: var(--text-muted);
  font-size: 11.5px;
}

.adv-grid {
  margin-top: 6px;
}

.summary-bar {
  margin: 0 0 12px;
  padding: 10px 14px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-size: 12.5px;
}

.save-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.active-check {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--text-secondary);
  font-size: 12.5px;
}

.active-check input {
  accent-color: var(--accent-gold);
}

@media (max-width: 720px) {
  .tier-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
