<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { WzDrawer } from '@wz/ui'
import { api, type Policy, type PolicyPlayerOption } from '../api'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import {
  formatFreqText,
  formatPolicyTarget,
  parseUserIds,
  policyModeLabel,
  strengthLevelLabel,
  toPct
} from '../utils/format'

const props = defineProps<{
  open: boolean
  policy: Policy | null
}>()

const emit = defineEmits<{
  close: []
  saved: []
}>()

const dashboard = useDashboardStore()
const ui = useUiStore()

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
  { key: 'free', label: '不限连发', cooldownWindow: 10, cooldownMax: 10, dailyQuota: 500 },
  { key: 'balanced', label: '适度防连刷（每5局限2次）', cooldownWindow: 5, cooldownMax: 2, dailyQuota: 50 },
  { key: 'strict', label: '严格防察觉（每20局限1次）', cooldownWindow: 20, cooldownMax: 1, dailyQuota: 20 }
]

const newbieQuickGames = [3, 5, 10, 20]

function blankForm() {
  return {
    name: '',
    gameCode: 'ddzz',
    gameMode: 'ALL' as 'ALL' | 'CLASSIC' | 'NO_SHUFFLE',
    targetType: 'NEWBIE' as 'NEWBIE' | 'USER' | 'USER_GROUP',
    targetValue: '5',
    winrateMinPct: 58,
    winrateMaxPct: 68,
    hitRate: 1,
    maxSwaps: 4,
    cooldownWindow: 10,
    cooldownMax: 10,
    dailyQuota: 500,
    priority: 10,
    status: 'ACTIVE' as 'ACTIVE' | 'PAUSED'
  }
}

const form = reactive(blankForm())
const selectedPlayerIds = ref<string[]>([])
const playerKeyword = ref('')
const showAdvanced = ref(false)
const formError = ref('')
const saving = ref(false)
let searchTimer: number | undefined

function hydrate(policy: Policy | null) {
  formError.value = ''
  showAdvanced.value = false
  playerKeyword.value = ''
  if (!policy) {
    Object.assign(form, blankForm())
    selectedPlayerIds.value = []
    return
  }
  const normalizedTarget =
    policy.targetType === 'USER' || policy.targetType === 'USER_GROUP' ? policy.targetType : 'NEWBIE'
  const normalizedMode =
    policy.gameMode === 'CLASSIC' || policy.gameMode === 'NO_SHUFFLE' ? policy.gameMode : 'ALL'
  Object.assign(form, {
    name: policy.name,
    gameCode: policy.gameCode || 'ddzz',
    gameMode: normalizedMode,
    targetType: normalizedTarget,
    targetValue: policy.targetValue,
    winrateMinPct: toPct(policy.targetWinrateMin),
    winrateMaxPct: toPct(policy.targetWinrateMax),
    hitRate: typeof policy.hitRate === 'number' && Number.isFinite(policy.hitRate) ? policy.hitRate : 1,
    maxSwaps: policy.maxSwaps,
    cooldownWindow: policy.cooldownWindow,
    cooldownMax: policy.cooldownMax,
    dailyQuota: policy.dailyQuota,
    priority: policy.priority,
    status: policy.active ? 'ACTIVE' : 'PAUSED'
  })
  if (normalizedTarget === 'USER') {
    selectedPlayerIds.value = parseUserIds(policy.targetValue)
    if (!dashboard.policyPlayersLoaded) void dashboard.loadPolicyPlayers('')
  } else {
    selectedPlayerIds.value = []
  }
}

watch(
  () => [props.open, props.policy] as const,
  ([isOpen, pol]) => {
    if (isOpen) hydrate(pol)
  },
  { immediate: true }
)

watch(
  () => form.targetType,
  (next, prev) => {
    if (next === 'USER') {
      selectedPlayerIds.value = parseUserIds(form.targetValue)
      form.targetValue = selectedPlayerIds.value.join(',')
      if (!dashboard.policyPlayersLoaded) void dashboard.loadPolicyPlayers('')
    } else if (next === 'NEWBIE') {
      selectedPlayerIds.value = []
      if (prev !== 'NEWBIE' && !/^[1-9]\d*$/.test(form.targetValue)) {
        form.targetValue = '5'
      }
    } else {
      selectedPlayerIds.value = []
      if (prev !== 'USER_GROUP' && (/^[1-9]\d*$/.test(form.targetValue) || form.targetValue.includes(','))) {
        form.targetValue = 'VIP'
      }
    }
  }
)

watch(playerKeyword, (val) => {
  if (searchTimer) window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => {
    if (form.targetType === 'USER') void dashboard.loadPolicyPlayers(val)
  }, 260)
})

function togglePlayer(player: PolicyPlayerOption) {
  dashboard.policyPlayerCache[player.id] = player
  const idx = selectedPlayerIds.value.indexOf(player.id)
  if (idx >= 0) selectedPlayerIds.value.splice(idx, 1)
  else selectedPlayerIds.value.push(player.id)
  form.targetValue = selectedPlayerIds.value.join(',')
}

function removePlayer(id: string) {
  selectedPlayerIds.value = selectedPlayerIds.value.filter((i) => i !== id)
  form.targetValue = selectedPlayerIds.value.join(',')
}

function playerChipLabel(id: string): string {
  const p = dashboard.policyPlayerCache[id]
  return p ? `${p.nickname} (@${p.username})` : `用户 #${id}`
}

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

const autoName = computed(() => {
  const target =
    form.targetType === 'NEWBIE'
      ? `新手前${form.targetValue || 5}局`
      : form.targetType === 'USER'
        ? `指定玩家(${selectedPlayerIds.value.length}人)`
        : `人群包(${form.targetValue || 'VIP'})`
  const level = strengthLevelLabel((Number(form.winrateMinPct) || 0) / 100, (Number(form.winrateMaxPct) || 0) / 100)
  return `${target}·${level}`.slice(0, 64)
})

const summaryText = computed(() => {
  const modeLabel = policyModeLabel(form.gameMode)
  const target = formatPolicyTarget(
    { targetType: form.targetType, targetValue: form.targetValue },
    dashboard.policyPlayerCache
  )
  const level = strengthLevelLabel((Number(form.winrateMinPct) || 0) / 100, (Number(form.winrateMaxPct) || 0) / 100)
  const freq = formatFreqText(Number(form.cooldownWindow) || 1, Number(form.cooldownMax) || 0)
  const state = form.status === 'ACTIVE' ? '保存后立即生效。' : '当前为停用状态，暂不生效。'
  return `在「${modeLabel}」下对「${target}」触发「${level}」（目标胜率 ${form.winrateMinPct}%~${form.winrateMaxPct}%，最多换 ${form.maxSwaps} 张），${freq}，日配额 ${form.dailyQuota}。${state}`
})

function selectStrength(tier: StrengthTier) {
  form.winrateMinPct = tier.winrateMinPct
  form.winrateMaxPct = tier.winrateMaxPct
  form.maxSwaps = tier.maxSwaps
}

function selectFreq(preset: FreqPreset) {
  form.cooldownWindow = preset.cooldownWindow
  form.cooldownMax = preset.cooldownMax
  form.dailyQuota = preset.dailyQuota
}

function validate(): string {
  if (!form.gameCode.trim()) return '游戏编码不能为空'
  const val = form.targetValue.trim()
  if (form.targetType === 'NEWBIE' && !/^[1-9]\d*$/.test(val)) {
    return '新手局数需为大于 0 的整数（例如 5）'
  }
  if (form.targetType === 'USER' && !selectedPlayerIds.value.length) {
    return '请至少选择一位指定玩家'
  }
  if (form.targetType === 'USER_GROUP' && !val) {
    return '请填写用户分组标识（例如 VIP）'
  }
  const wMin = Number(form.winrateMinPct)
  const wMax = Number(form.winrateMaxPct)
  if (!Number.isFinite(wMin) || !Number.isFinite(wMax) || wMin < 0 || wMax > 100 || wMin >= wMax) {
    return '目标胜率区间需在 0%~100% 之间，且下限小于上限'
  }
  if (form.maxSwaps < 0 || form.maxSwaps > 17) return '最大换牌数需在 0~17 之间'
  if (form.cooldownWindow < 1 || form.cooldownWindow > 1000) return '冷却窗口需在 1~1000 局之间'
  if (form.cooldownMax < 0 || form.cooldownMax > form.cooldownWindow) return '窗口最多触发次数不能超过冷却窗口'
  return ''
}

async function submit() {
  if (saving.value) return
  formError.value = validate()
  if (formError.value) return

  const payload = {
    name: (form.name.trim() || autoName.value).slice(0, 64),
    gameCode: form.gameCode.trim(),
    gameMode: form.gameMode,
    targetType: form.targetType,
    targetValue: form.targetValue.trim(),
    winrateMin: Number((Number(form.winrateMinPct) / 100).toFixed(4)),
    winrateMax: Number((Number(form.winrateMaxPct) / 100).toFixed(4)),
    hitRate: form.hitRate,
    maxSwaps: Math.trunc(Number(form.maxSwaps)),
    cooldownWindow: Math.trunc(Number(form.cooldownWindow)),
    cooldownMax: Math.trunc(Number(form.cooldownMax)),
    dailyQuota: Math.trunc(Number(form.dailyQuota)),
    priority: Math.trunc(Number(form.priority)),
    status: form.status
  }

  saving.value = true
  try {
    if (props.policy) {
      await api(`/api/admin/policies/${props.policy.id}`, {
        method: 'PUT',
        body: JSON.stringify(payload)
      })
      ui.notify(`策略 #${props.policy.id} 已更新`)
    } else {
      await api('/api/admin/policies', {
        method: 'POST',
        body: JSON.stringify(payload)
      })
      ui.notify('新策略已创建')
    }
    emit('saved')
    emit('close')
  } catch (e) {
    formError.value = e instanceof Error ? e.message : String(e)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <WzDrawer
    :open="open"
    :title="policy ? `编辑策略 #${policy.id}` : '新建策略'"
    subtitle="三步完成目标人群、牌力强度与频控保护配置"
    width="600px"
    @close="emit('close')"
  >
    <div class="policy-drawer">
      <!-- Live Summary Sticky Banner -->
      <p class="summary-banner">{{ summaryText }}</p>

      <p v-if="formError" class="alert" role="alert">{{ formError }}</p>

      <!-- Step 1 -->
      <section class="step-card">
        <header>
          <span class="step-num">1</span>
          <h4>目标人群</h4>
        </header>

        <div class="seg-tabs">
          <button type="button" class="seg-tab" :class="{ on: form.targetType === 'NEWBIE' }" @click="form.targetType = 'NEWBIE'">
            新手前几局
          </button>
          <button type="button" class="seg-tab" :class="{ on: form.targetType === 'USER' }" @click="form.targetType = 'USER'">
            指定玩家
          </button>
          <button type="button" class="seg-tab" :class="{ on: form.targetType === 'USER_GROUP' }" @click="form.targetType = 'USER_GROUP'">
            用户分组
          </button>
        </div>

        <div class="mode-field">
          <span class="field-caption">适用模式</span>
          <div class="seg-tabs" role="group" aria-label="适用模式">
            <button type="button" class="seg-tab" :class="{ on: form.gameMode === 'ALL' }" @click="form.gameMode = 'ALL'">
              全部模式
            </button>
            <button type="button" class="seg-tab" :class="{ on: form.gameMode === 'CLASSIC' }" @click="form.gameMode = 'CLASSIC'">
              经典模式
            </button>
            <button type="button" class="seg-tab" :class="{ on: form.gameMode === 'NO_SHUFFLE' }" @click="form.gameMode = 'NO_SHUFFLE'">
              不洗牌模式
            </button>
          </div>
        </div>

        <div v-if="form.targetType === 'NEWBIE'" class="inline-picker">
          <span class="tip">前</span>
          <button
            v-for="g in newbieQuickGames"
            :key="g"
            type="button"
            class="pill"
            :class="{ on: form.targetValue === String(g) }"
            @click="form.targetValue = String(g)"
          >
            {{ g }} 局
          </button>
          <input v-model="form.targetValue" class="input num-input tabular" placeholder="自定义局数" />
        </div>

        <div v-else-if="form.targetType === 'USER'" class="player-picker">
          <input v-model="playerKeyword" class="input" placeholder="搜索玩家昵称 / 用户名" />
          <div v-if="selectedPlayerIds.length" class="chip-wrap">
            <button
              v-for="id in selectedPlayerIds"
              :key="id"
              type="button"
              class="pill on"
              @click="removePlayer(id)"
            >
              {{ playerChipLabel(id) }} ×
            </button>
          </div>
          <div class="player-grid">
            <button
              v-for="pl in dashboard.policyPlayers"
              :key="pl.id"
              type="button"
              class="player-opt"
              :class="{ on: selectedPlayerIds.includes(pl.id) }"
              @click="togglePlayer(pl)"
            >
              <strong>{{ pl.nickname }}</strong>
              <small>@{{ pl.username }} · #{{ pl.id }}</small>
            </button>
            <span v-if="dashboard.policyPlayersLoading" class="tip">搜索中…</span>
          </div>
        </div>

        <div v-else class="inline-picker">
          <input v-model="form.targetValue" class="input" placeholder="输入人群分组编码（例如 VIP）" style="flex: 1" />
        </div>
      </section>

      <!-- Step 2 -->
      <section class="step-card">
        <header>
          <span class="step-num">2</span>
          <h4>牌力强度档位</h4>
        </header>

        <div class="tier-grid">
          <button
            v-for="t in strengthTiers"
            :key="t.key"
            type="button"
            class="tier-card"
            :class="{ on: activeStrengthKey === t.key }"
            @click="selectStrength(t)"
          >
            <div class="tc-head">
              <strong>{{ t.label }}</strong>
              <span class="tag muted">{{ t.badge }}</span>
            </div>
            <small>{{ t.desc }}</small>
            <span class="tc-meta tabular">{{ t.winrateMinPct }}%~{{ t.winrateMaxPct }}% · 换牌≤{{ t.maxSwaps }}</span>
          </button>
        </div>
      </section>

      <!-- Step 3 -->
      <section class="step-card">
        <header>
          <span class="step-num">3</span>
          <h4>频控保护与高级参数</h4>
        </header>

        <div class="pill-row">
          <button
            v-for="f in freqPresets"
            :key="f.key"
            type="button"
            class="pill"
            :class="{ on: activeFreqKey === f.key }"
            @click="selectFreq(f)"
          >
            {{ f.label }}
          </button>
        </div>

        <button type="button" class="btn mini ghost" style="align-self: flex-start" @click="showAdvanced = !showAdvanced">
          {{ showAdvanced ? '收起精细参数' : '展开精细参数（名称 / 胜率 / 优先级 / 配额）' }}
        </button>

        <div v-if="showAdvanced" class="form-grid">
          <label class="wide">
            规则名称（留空自动生成）
            <input v-model="form.name" :placeholder="autoName" />
          </label>
          <label>胜率下限 %<input v-model.number="form.winrateMinPct" type="number" /></label>
          <label>胜率上限 %<input v-model.number="form.winrateMaxPct" type="number" /></label>
          <label>最大换牌数 (0~17)<input v-model.number="form.maxSwaps" type="number" min="0" max="17" /></label>
          <label>冷却窗口局数<input v-model.number="form.cooldownWindow" type="number" min="1" /></label>
          <label>窗口最多触发<input v-model.number="form.cooldownMax" type="number" min="0" /></label>
          <label>每日触发配额<input v-model.number="form.dailyQuota" type="number" min="0" /></label>
          <label>优先级（数字越小优先级越高）<input v-model.number="form.priority" type="number" min="0" /></label>
        </div>
      </section>

      <footer class="drawer-foot">
        <label class="active-check">
          <input
            type="checkbox"
            :checked="form.status === 'ACTIVE'"
            @change="form.status = ($event.target as HTMLInputElement).checked ? 'ACTIVE' : 'PAUSED'"
          />
          <span>保存后立即启用</span>
        </label>
        <div class="foot-btns">
          <button type="button" class="btn ghost" :disabled="saving" @click="emit('close')">取消</button>
          <button type="button" class="btn primary" :disabled="saving" @click="submit">
            {{ saving ? '保存中…' : policy ? '保存修改' : '创建规则' }}
          </button>
        </div>
      </footer>
    </div>
  </WzDrawer>
</template>

<style scoped>
.policy-drawer {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.summary-banner {
  margin: 0;
  padding: 11px 13px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-win);
  background: var(--accent-win-soft);
  color: var(--accent-win);
  font-size: 12.5px;
  line-height: 1.55;
}

.step-card {
  padding: 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.step-card header {
  display: flex;
  align-items: center;
  gap: 8px;
}

.step-num {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: var(--accent-gold-soft);
  border: 1px solid var(--border-gold);
  color: var(--accent-gold-hi);
  font-size: 11px;
  font-weight: 800;
}

.step-card h4 {
  margin: 0;
  font-size: 13px;
  color: var(--text-primary);
}

.mode-field {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.field-caption {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-secondary);
}

.inline-picker,
.pill-row,
.chip-wrap {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px;
}

.pill {
  height: 30px;
  padding: 0 11px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.pill.on {
  border-color: var(--border-gold);
  background: var(--accent-gold-soft);
  color: var(--accent-gold-hi);
}

.num-input {
  width: 96px;
  height: 30px;
}

.player-picker {
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.player-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 7px;
  max-height: 170px;
  overflow-y: auto;
}

.player-opt {
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  text-align: left;
  cursor: pointer;
}

.player-opt.on {
  border-color: var(--border-gold);
  background: var(--accent-gold-soft);
}

.player-opt strong {
  display: block;
  font-size: 12.5px;
  color: var(--text-primary);
}

.player-opt small {
  color: var(--text-muted);
  font-size: 11px;
}

.tier-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.tier-card {
  padding: 11px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 5px;
  cursor: pointer;
}

.tier-card.on {
  border-color: var(--border-gold);
  background: var(--accent-gold-soft);
}

.tc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  font-size: 12.5px;
}

.tier-card small {
  color: var(--text-muted);
  font-size: 11px;
  line-height: 1.4;
}

.tc-meta {
  font-size: 10.5px;
  color: var(--accent-gold-hi);
  font-weight: 600;
}

.drawer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--border-subtle);
}

.active-check {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 12.5px;
  color: var(--text-secondary);
  cursor: pointer;
}

.active-check input {
  accent-color: var(--accent-gold);
}

.foot-btns {
  display: flex;
  gap: 8px;
}

@media (max-width: 600px) {
  .tier-grid,
  .player-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
