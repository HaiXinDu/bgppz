<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { WzDrawer } from '@wz/ui'
import { api } from '../api'
import type { GameRuleState, GameRuleValidation, GameRuleVersion } from '../gameRules'
import CopyChip from './ui/CopyChip.vue'
import StatusBadge from './ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useUiStore } from '../stores/ui'
import { formatTime } from '../utils/format'
import GameRulePreview from './GameRulePreview.vue'
import GameVersionStats from './GameVersionStats.vue'

const props = defineProps<{
  open: boolean
  gameCode: string
  gameName: string
}>()

const emit = defineEmits<{ close: [] }>()

const auth = useAuthStore()
const ui = useUiStore()

const state = ref<GameRuleState | null>(null)
const versions = ref<GameRuleVersion[]>([])
const showStats = ref(false)
const text = ref('')
const savedText = ref('')
const reason = ref('')
const mode = ref<'form' | 'json' | 'diff'>('form')
const busy = ref(false)
const loading = ref(false)
const error = ref('')
const validation = ref<GameRuleValidation | null>(null)
let loadSequence = 0

const dirty = computed(() => text.value !== savedText.value)
const root = computed(() => `/api/admin/games/${encodeURIComponent(props.gameCode)}/rules`)
const writable = computed(() => auth.can('system:config'))

const parsedObject = computed<Record<string, unknown> | null>(() => {
  try {
    const val: unknown = JSON.parse(text.value)
    if (!val || Array.isArray(val) || typeof val !== 'object') return null
    return val as Record<string, unknown>
  } catch {
    return null
  }
})

const activeBaseline = computed<Record<string, unknown>>(() => {
  return state.value?.active?.rules ?? state.value?.defaults ?? {}
})

interface DiffRow {
  key: string
  before: string
  after: string
  changed: boolean
}

const diffRows = computed<DiffRow[]>(() => {
  const current = parsedObject.value
  if (!current) return []
  const base = activeBaseline.value
  const keys = Array.from(new Set([...Object.keys(base), ...Object.keys(current)]))
  return keys.map((key) => {
    const before = key in base ? JSON.stringify(base[key]) : '—'
    const after = key in current ? JSON.stringify(current[key]) : '—'
    return { key, before, after, changed: before !== after }
  })
})

const changedCount = computed(() => diffRows.value.filter((r) => r.changed).length)

function formatFieldLabel(key: string): string {
  const dict: Record<string, string> = {
    botDifficulty: '机器人难度',
    allowDealPolicy: '允许发牌干预策略',
    rakeBps: '抽水比例 (bps)',
    dealerCallBiasBps: '庄家跟注偏移 (bps)',
    targetRtp: '目标返还率 (RTP)',
    houseEdgeBps: '庄家优势 (bps)',
    maxMultiplier: '最大倍率',
    baseWinRate: '基础胜率',
    jackpotRate: '大奖概率',
    bonusRate: '奖励概率',
    wildWeight: '百搭权重',
    scatterWeight: '分散符权重'
  }
  return dict[key] ?? key
}

function updateField(key: string, nextValue: unknown) {
  const obj = parsedObject.value
  if (!obj) return
  const clone = { ...obj, [key]: nextValue }
  text.value = JSON.stringify(clone, null, 2)
}

function applyState(value: GameRuleState) {
  state.value = value
  text.value = JSON.stringify(value.draft?.rules ?? value.active?.rules ?? value.defaults, null, 2)
  savedText.value = text.value
  validation.value = null
}

async function load() {
  if (!props.open || !props.gameCode) return
  const sequence = ++loadSequence
  loading.value = true
  error.value = ''
  state.value = null
  versions.value = []
  reason.value = ''
  try {
    const [value, history] = await Promise.all([
      api<GameRuleState>(root.value),
      api<GameRuleVersion[]>(`${root.value}/versions`)
    ])
    if (sequence !== loadSequence) return
    applyState(value)
    versions.value = history
  } catch (e) {
    if (sequence === loadSequence) error.value = e instanceof Error ? e.message : String(e)
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}

function parseRules(): Record<string, unknown> {
  const value: unknown = JSON.parse(text.value)
  if (!value || Array.isArray(value) || typeof value !== 'object') {
    throw new Error('规则必须为合法 JSON 对象')
  }
  return value as Record<string, unknown>
}

async function perform(action: () => Promise<void>) {
  busy.value = true
  error.value = ''
  try {
    await action()
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
  }
}

function validate() {
  void perform(async () => {
    validation.value = null
    validation.value = await api<GameRuleValidation>(`${root.value}/validate`, {
      method: 'POST',
      body: JSON.stringify({ rules: parseRules() })
    })
    ui.notify('规则校验通过')
  })
}

function save() {
  void perform(async () => {
    const value = await api<GameRuleState>(`${root.value}/draft`, {
      method: 'PUT',
      body: JSON.stringify({ expectedRevision: state.value?.draft?.revision ?? 0, rules: parseRules() })
    })
    applyState(value)
    ui.notify('规则草稿已保存')
  })
}

async function reloadHistory() {
  versions.value = await api<GameRuleVersion[]>(`${root.value}/versions`)
}

async function publish() {
  if (!state.value?.draft || dirty.value || !reason.value.trim()) return
  const ok = await ui.confirm({
    title: `发布「${props.gameName}」新规则版本？`,
    message: '发布后仅影响新开对局（轮盘/双色球从下一轮或下一期生效），进行中对局保持原版本。',
    detail: `变更原因：${reason.value.trim()}`,
    confirmText: '确认发布',
    tone: 'primary'
  })
  if (!ok) return
  void perform(async () => {
    const value = await api<GameRuleState>(`${root.value}/publish`, {
      method: 'POST',
      body: JSON.stringify({
        expectedDraftRevision: state.value!.draft!.revision,
        expectedActiveRevision: state.value!.activeRevision,
        reason: reason.value.trim()
      })
    })
    applyState(value)
    reason.value = ''
    ui.notify('规则版本已发布，新局生效')
    await reloadHistory()
  })
}

async function rollback(version: GameRuleVersion) {
  if (!reason.value.trim() || dirty.value) return
  const ok = await ui.confirm({
    title: `回滚发布至 v${version.version}？`,
    message: `将把历史版本 v${version.version} 的规则内容发布为最新生效版本。`,
    detail: `回滚原因：${reason.value.trim()}`,
    confirmText: '确认回滚发布',
    tone: 'warn'
  })
  if (!ok) return
  void perform(async () => {
    const value = await api<GameRuleState>(`${root.value}/rollback`, {
      method: 'POST',
      body: JSON.stringify({
        versionId: version.id,
        expectedActiveRevision: state.value!.activeRevision,
        reason: reason.value.trim()
      })
    })
    applyState(value)
    reason.value = ''
    ui.notify('已发布回滚版本，新局生效')
    await reloadHistory()
  })
}

function restoreDefaults() {
  if (!state.value) return
  text.value = JSON.stringify(state.value.defaults, null, 2)
  ui.notify('已载入默认参数（尚未保存草稿）')
}

async function handleClose() {
  if (dirty.value) {
    const ok = await ui.confirm({
      title: '放弃未保存的规则修改？',
      message: '当前草稿编辑器中仍有尚未保存的改动，关闭将丢失这些修改。',
      confirmText: '放弃并关闭',
      tone: 'warn'
    })
    if (!ok) return
  }
  emit('close')
}

watch(text, () => {
  validation.value = null
})

watch(
  () => [props.open, props.gameCode] as const,
  ([isOpen, code]) => {
    if (isOpen && code) {
      mode.value = 'form'
      showStats.value = false
      void load()
    } else {
      loadSequence++
    }
  },
  { immediate: true }
)
</script>

<template>
  <WzDrawer
    :open="open"
    :title="`概率与规则 · ${gameName}`"
    :subtitle="gameCode ? `游戏编码 ${gameCode} · 草稿→校验→发布版本工作流` : ''"
    width="760px"
    @close="handleClose"
  >
    <div class="rule-drawer" :aria-busy="loading || busy">
      <p class="notice-gold">
        发布或回滚仅作用于新对局；轮盘与双色球自下一局/下一期生效，进行中对局自动锁定原规则快照。
        <template v-if="gameCode === 'mahjong'"> 机器人难度支持 <code>CURRENT</code>（标准）或 <code>EASY</code>（简单）。</template>
        <template v-else-if="gameCode === 'ddzz'"> 允许发牌策略时，仍须同时满足平台总开关与具体策略条件。</template>
        <template v-else-if="gameCode === 'holdem'"> 抽水与跟注偏移以基点（bps）计，100 bps = 1%。</template>
      </p>

      <div v-if="loading" class="skeleton-stack">
        <div class="skeleton" style="height: 44px"></div>
        <div class="skeleton" style="height: 220px"></div>
      </div>

      <p v-if="error" class="alert" role="alert">{{ error }}</p>

      <template v-if="state">
        <div class="meta-bar">
          <div class="meta-badges">
            <StatusBadge tone="gold">线上版本 {{ state.active ? `v${state.active.version}` : '默认参数' }}</StatusBadge>
            <StatusBadge tone="muted">草稿修订 r{{ state.draft?.revision ?? 0 }}</StatusBadge>
            <StatusBadge v-if="dirty" tone="warn" dot>有未保存修改</StatusBadge>
            <StatusBadge v-if="changedCount > 0" tone="info">{{ changedCount }} 项差异</StatusBadge>
          </div>

          <div class="seg-tabs">
            <button type="button" class="seg-tab" :class="{ on: mode === 'form' }" @click="mode = 'form'">
              参数表单
            </button>
            <button type="button" class="seg-tab" :class="{ on: mode === 'json' }" @click="mode = 'json'">
              JSON 源码
            </button>
            <button type="button" class="seg-tab" :class="{ on: mode === 'diff' }" @click="mode = 'diff'">
              版本 Diff <span v-if="changedCount" class="seg-count">{{ changedCount }}</span>
            </button>
          </div>
        </div>

        <!-- Mode 1: Structured Form -->
        <div v-if="mode === 'form'" class="rule-section">
          <div v-if="parsedObject" class="param-grid">
            <div v-for="(val, key) in parsedObject" :key="key" class="param-item">
              <div class="param-head">
                <strong>{{ formatFieldLabel(String(key)) }}</strong>
                <span class="mono param-key">{{ key }}</span>
              </div>

              <label v-if="typeof val === 'boolean'" class="bool-toggle">
                <input
                  type="checkbox"
                  :checked="val"
                  :disabled="!writable || busy"
                  @change="updateField(String(key), ($event.target as HTMLInputElement).checked)"
                />
                <span>{{ val ? '已开启 (true)' : '已关闭 (false)' }}</span>
              </label>

              <input
                v-else-if="typeof val === 'number'"
                type="number"
                step="any"
                class="input tabular"
                :value="val"
                :disabled="!writable || busy"
                @input="updateField(String(key), Number(($event.target as HTMLInputElement).value))"
              />

              <input
                v-else-if="typeof val === 'string'"
                type="text"
                class="input"
                :value="val"
                :disabled="!writable || busy"
                @input="updateField(String(key), ($event.target as HTMLInputElement).value)"
              />

              <div v-else class="complex-val">
                <code class="mono">{{ JSON.stringify(val) }}</code>
                <button type="button" class="btn mini ghost" @click="mode = 'json'">在 JSON 中编辑</button>
              </div>
            </div>
          </div>
          <p v-else class="alert">当前 JSON 语法无法解析为对象，请切换到「JSON 源码」修正语法。</p>
        </div>

        <!-- Mode 2: Raw JSON -->
        <div v-else-if="mode === 'json'" class="rule-section">
          <textarea
            id="game-rule-json"
            v-model="text"
            class="rule-editor"
            spellcheck="false"
            :readonly="!writable"
            :disabled="busy"
          />
        </div>

        <!-- Mode 3: Diff vs Active -->
        <div v-else class="rule-section">
          <div v-if="diffRows.length" class="table-wrap">
            <table class="tabular">
              <thead>
                <tr>
                  <th>参数项</th>
                  <th>当前线上值</th>
                  <th>编辑器草稿值</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in diffRows" :key="row.key" :class="{ 'diff-changed': row.changed }">
                  <td>
                    <strong class="cell-main">{{ formatFieldLabel(row.key) }}</strong>
                    <span class="cell-sub mono">{{ row.key }}</span>
                  </td>
                  <td class="mono diff-val">{{ row.before }}</td>
                  <td class="mono diff-val" :class="{ 'txt-gold': row.changed }">{{ row.after }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="empty">请先确保 JSON 语法合法以查看差异对比</p>
        </div>

        <!-- Draft Actions -->
        <div v-if="writable" class="rule-actions">
          <button type="button" class="btn" :disabled="busy" @click="validate">校验规则</button>
          <button type="button" class="btn primary" :disabled="busy" @click="save">保存草稿</button>
          <button type="button" class="btn ghost" :disabled="busy" @click="restoreDefaults">载入默认参数</button>
          <button type="button" class="btn ghost" :disabled="busy" @click="load">重新加载</button>
        </div>

        <div v-if="validation" class="ok hash-bar" role="status">
          <span>校验通过 · SHA-256</span>
          <CopyChip :value="validation.rulesHash" label="规则哈希" truncate />
        </div>

        <GameRulePreview
          v-if="writable"
          :root="root"
          :code="gameCode"
          :rules="parsedObject"
          :disabled="busy"
        />

        <!-- Publish Panel -->
        <section v-if="writable" class="publish-box">
          <h4>发布或回滚变更说明</h4>
          <div class="publish-row">
            <input
              id="game-rule-reason"
              v-model="reason"
              class="input"
              maxlength="255"
              :disabled="busy"
              placeholder="必填：说明本次规则发布或回滚的业务原因"
            />
            <button
              type="button"
              class="btn primary"
              :disabled="busy || dirty || !state.draft || !reason.trim()"
              @click="publish"
            >
              发布已保存草稿
            </button>
          </div>
          <small v-if="dirty" class="txt-warn">发布或回滚前请先点击「保存草稿」，或重新加载放弃未保存改动。</small>
        </section>

        <!-- Version History -->
        <section class="history-box">
          <div class="seg-tabs">
            <button type="button" class="seg-tab" :class="{ on: !showStats }" :aria-pressed="!showStats" @click="showStats = false">
              历史版本
            </button>
            <button type="button" class="seg-tab" :class="{ on: showStats }" :aria-pressed="showStats" @click="showStats = true">
              分版本运行统计
            </button>
          </div>
          <GameVersionStats
            v-if="showStats"
            :key="state.activeRevision"
            :root="root"
            :current="state.active?.version ?? 0"
          />
          <template v-else>
          <div class="history-head">
            <h4>历史版本（最近 50 个）</h4>
            <span class="tip">共 {{ versions.length }} 个已发布版本</span>
          </div>
          <div v-if="versions.length" class="table-wrap">
            <table class="tabular">
              <thead>
                <tr>
                  <th>版本</th>
                  <th>发布人 / 时间</th>
                  <th>变更原因</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="version in versions" :key="version.id">
                  <td>
                    <strong>v{{ version.version }}</strong>
                    <StatusBadge v-if="state.active?.id === version.id" tone="win" style="margin-left: 6px">
                      当前线上
                    </StatusBadge>
                  </td>
                  <td>
                    <span class="cell-main">{{ version.createdBy }}</span>
                    <span class="cell-sub">{{ formatTime(version.createdAt) }}</span>
                  </td>
                  <td class="reason-cell">{{ version.reason }}</td>
                  <td>
                    <div class="row-actions">
                      <button
                        type="button"
                        class="btn mini"
                        :disabled="busy"
                        @click="text = JSON.stringify(version.rules, null, 2); ui.notify(`已将 v${version.version} 载入编辑器`)"
                      >
                        载入
                      </button>
                      <button
                        v-if="writable"
                        type="button"
                        class="btn mini danger"
                        :disabled="busy || dirty || !reason.trim() || state.active?.id === version.id"
                        @click="rollback(version)"
                      >
                        回滚
                      </button>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="empty">尚无已发布版本，可基于默认参数保存第一份草稿后发布。</p>
          </template>
        </section>
      </template>

      <button v-else-if="!loading" type="button" class="btn" @click="load">重试加载</button>
    </div>
  </WzDrawer>
</template>

<style scoped>
.rule-drawer {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.skeleton-stack {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.meta-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.meta-badges {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.param-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.param-item {
  padding: 11px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.param-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.param-head strong {
  font-size: 12.5px;
  color: var(--text-primary);
}

.param-key {
  font-size: 10.5px;
  color: var(--text-muted);
}

.bool-toggle {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--text-secondary);
  cursor: pointer;
}

.bool-toggle input {
  accent-color: var(--accent-gold);
}

.complex-val {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.complex-val code {
  font-size: 11px;
  color: var(--text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rule-editor {
  width: 100%;
  min-height: 300px;
  padding: 13px 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-default);
  background: var(--bg-inset);
  color: var(--text-primary);
  font-family: var(--font-mono);
  font-size: 12.5px;
  line-height: 1.65;
  resize: vertical;
  outline: none;
}

.rule-editor:focus {
  border-color: var(--accent-gold);
  box-shadow: 0 0 0 3px rgba(226, 181, 102, 0.12);
}

.diff-changed td {
  background: rgba(226, 181, 102, 0.06);
}

.diff-val {
  font-size: 11.5px;
  word-break: break-all;
}

.rule-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.hash-bar {
  margin: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.publish-box,
.history-box {
  padding: 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.publish-box h4,
.history-box h4 {
  margin: 0;
  font-size: 13px;
  color: var(--accent-gold-hi);
}

.publish-row {
  display: flex;
  gap: 8px;
}

.publish-row .input {
  flex: 1;
  min-width: 0;
}

.history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.reason-cell {
  max-width: 220px;
  overflow-wrap: anywhere;
}

@media (max-width: 640px) {
  .param-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .publish-row {
    flex-direction: column;
  }
}
</style>
