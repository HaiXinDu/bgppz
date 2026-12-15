<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { api } from '../api'
import type { GameRuleState, GameRuleValidation, GameRuleVersion } from '../gameRules'
import { can } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { formatTime } from '../utils/format'

const props = defineProps<{ gameCode: string; gameName: string }>()
const emit = defineEmits<{ close: [] }>()
const state = ref<GameRuleState | null>(null)
const versions = ref<GameRuleVersion[]>([])
const text = ref('')
const savedText = ref('')
const reason = ref('')
const busy = ref(false)
const loading = ref(false)
const error = ref('')
const validation = ref<GameRuleValidation | null>(null)
const dirty = computed(() => text.value !== savedText.value)
const root = computed(() => `/api/admin/games/${encodeURIComponent(props.gameCode)}/rules`)
const writable = computed(() => can('system:config'))
let loadSequence = 0

function applyState(value: GameRuleState) {
  state.value = value
  text.value = JSON.stringify(value.draft?.rules ?? value.active?.rules ?? value.defaults, null, 2)
  savedText.value = text.value
  validation.value = null
}

async function load() {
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
    if (sequence === loadSequence) error.value = message(e)
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}

function message(e: unknown): string {
  return e instanceof Error ? e.message : String(e)
}

function parseRules(): Record<string, unknown> {
  const value: unknown = JSON.parse(text.value)
  if (!value || Array.isArray(value) || typeof value !== 'object') {
    throw new Error('规则必须为 JSON 对象')
  }
  return value as Record<string, unknown>
}

async function perform(action: () => Promise<void>) {
  busy.value = true
  error.value = ''
  try {
    await action()
  } catch (e) {
    error.value = message(e)
  } finally {
    busy.value = false
  }
}

function validate() {
  void perform(async () => {
    validation.value = null
    validation.value = await api<GameRuleValidation>(`${root.value}/validate`, {
      method: 'POST', body: JSON.stringify({ rules: parseRules() })
    })
    notify('规则校验通过')
  })
}

function save() {
  void perform(async () => {
    const value = await api<GameRuleState>(`${root.value}/draft`, {
      method: 'PUT',
      body: JSON.stringify({ expectedRevision: state.value?.draft?.revision ?? 0, rules: parseRules() })
    })
    applyState(value)
    notify('草稿已保存')
  })
}

async function reloadHistory() {
  versions.value = await api<GameRuleVersion[]>(`${root.value}/versions`)
}

function publish() {
  if (!state.value?.draft || dirty.value || !reason.value.trim()) return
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
    notify('规则版本已发布，新局生效')
    await reloadHistory()
  })
}

function rollback(version: GameRuleVersion) {
  if (!reason.value.trim() || dirty.value) return
  if (!window.confirm(`将 v${version.version} 的规则发布为新版本？`)) return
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
    notify('已发布回滚版本，新局生效')
    await reloadHistory()
  })
}

function restoreDefaults() {
  if (!state.value) return
  text.value = JSON.stringify(state.value.defaults, null, 2)
}

function reload() {
  if (dirty.value && !window.confirm('编辑内容尚未保存，确认重新加载并放弃修改？')) return
  void load()
}

function close() {
  if (dirty.value && !window.confirm('编辑内容尚未保存，确认关闭？')) return
  emit('close')
}

watch(text, () => { validation.value = null })
watch(() => props.gameCode, load, { immediate: true })
</script>

<template>
  <section class="card rule-panel" :aria-busy="loading || busy">
    <header class="card-head">
      <h3>概率与规则 · {{ gameName }}</h3>
      <button type="button" class="btn ghost mini" :disabled="busy" @click="close">关闭</button>
    </header>
    <p class="rule-notice">发布或回滚只影响新对局。轮盘和双色球从下一轮或下一期开始使用新规则，进行中的对局保留原版本。</p>
    <p v-if="gameCode === 'mahjong'" class="rule-hint">机器人难度可填 CURRENT（标准）或 EASY（简单）。</p>
    <p v-if="gameCode === 'ddzz'" class="rule-hint">本局允许发牌策略时，平台总开关和原策略条件仍须同时满足。</p>
    <p v-if="gameCode === 'holdem'" class="rule-hint">抽水和庄家跟注偏移以基点计。100 基点等于 1 个百分点，正偏移会提高跟注意愿。</p>
    <p v-if="loading" class="rule-hint" role="status">正在加载规则…</p>
    <p v-if="error" class="rule-error" role="alert">{{ error }}</p>
    <template v-if="state">
      <div class="rule-meta">
        <span>已发布版本 {{ state.active ? `v${state.active.version}` : '暂无' }}</span>
        <span>草稿修订 {{ state.draft?.revision ?? 0 }}</span>
        <span v-if="dirty" class="tag warn">有未保存修改</span>
      </div>
      <label class="rule-editor-label" for="game-rule-json">规则 JSON</label>
      <textarea
        id="game-rule-json"
        v-model="text"
        class="rule-editor"
        spellcheck="false"
        :readonly="!writable"
        :disabled="busy"
      />
      <div v-if="writable" class="rule-actions">
        <button type="button" class="btn" :disabled="busy" @click="validate">校验规则</button>
        <button type="button" class="btn primary" :disabled="busy" @click="save">保存草稿</button>
        <button type="button" class="btn ghost" :disabled="busy" @click="restoreDefaults">载入默认参数</button>
      </div>
      <p v-if="validation" class="rule-hash" role="status">校验通过 · SHA-256 {{ validation.rulesHash }}</p>
      <div v-if="writable" class="rule-publish">
        <label for="game-rule-reason">发布 / 回滚原因</label>
        <input id="game-rule-reason" v-model="reason" maxlength="255" :disabled="busy" placeholder="填写本次规则变更原因" />
        <button type="button" class="btn primary" :disabled="busy || dirty || !state.draft || !reason.trim()" @click="publish">发布已保存草稿</button>
        <small v-if="dirty">发布或回滚前请先保存草稿，或重新加载以放弃修改。</small>
      </div>
      <div class="rule-history-head">
        <h4>最近 50 个版本</h4>
        <button type="button" class="btn mini" :disabled="busy" @click="reload">重新加载</button>
      </div>
      <div v-if="versions.length" class="table-wrap">
        <table class="tabular">
          <thead><tr><th>版本</th><th>发布人 / 时间</th><th>原因</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="version in versions" :key="version.id">
              <td>v{{ version.version }} <span v-if="state.active?.id === version.id" class="tag">当前发布</span></td>
              <td>{{ version.createdBy }}<br /><small>{{ formatTime(version.createdAt) }}</small></td>
              <td class="rule-reason">{{ version.reason }}</td>
              <td>
                <button type="button" class="btn mini" :disabled="busy" @click="text = JSON.stringify(version.rules, null, 2)">载入编辑</button>
                <button v-if="writable" type="button" class="btn mini" :disabled="busy || dirty || !reason.trim() || state.active?.id === version.id" @click="rollback(version)">回滚发布</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">尚无已发布版本，可从默认参数保存第一份草稿。</p>
    </template>
    <button v-else-if="!loading" type="button" class="btn" @click="reload">重试加载</button>
  </section>
</template>

<style scoped>
.rule-panel { border-color: var(--border-gold); }
.rule-notice { padding: 11px 13px; border: 1px solid var(--border-gold); border-radius: var(--radius-sm); background: rgba(226, 181, 102, 0.05); color: var(--text-secondary); line-height: 1.65; font-size: 12.5px; }
.rule-hint { margin: 9px 0 0; color: var(--text-secondary); font-size: 12.5px; line-height: 1.6; }
.rule-meta, .rule-actions, .rule-history-head { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; margin: 14px 0; }
.rule-meta { color: var(--text-secondary); font-size: 12px; }
.rule-history-head { justify-content: space-between; }
.rule-history-head h4 { margin: 0; color: var(--text-primary); font-size: 13px; font-weight: 700; }
.rule-editor-label { display: block; margin: 12px 0 8px; color: var(--text-secondary); font-size: 12px; font-weight: 600; }
.rule-editor { box-sizing: border-box; width: 100%; min-height: 310px; resize: vertical; padding: 13px 14px; border-radius: var(--radius-md); border: 1px solid var(--border-default); background: var(--bg-inset); color: var(--text-primary); font-family: var(--font-mono); font-size: 12.5px; line-height: 1.65; outline: none; transition: border-color var(--dur-fast) ease, box-shadow var(--dur-fast) ease; }
.rule-editor:focus { border-color: var(--accent-gold); box-shadow: 0 0 0 3px rgba(226, 181, 102, 0.11); }
.rule-publish { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; margin-top: 16px; }
.rule-publish label { color: var(--text-secondary); font-size: 12px; font-weight: 600; }
.rule-publish input { box-sizing: border-box; width: 100%; max-width: 640px; height: 36px; padding: 0 12px; border-radius: var(--radius-sm); border: 1px solid var(--border-default); background: var(--bg-inset); color: var(--text-primary); font-size: 12.5px; outline: none; }
.rule-publish input:focus { border-color: var(--accent-gold); box-shadow: 0 0 0 3px rgba(226, 181, 102, 0.11); }
.rule-error { color: var(--accent-loss); }
.rule-hash { overflow-wrap: anywhere; font-size: 12px; color: var(--text-secondary); }
.rule-reason { max-width: 280px; overflow-wrap: anywhere; }
</style>
