<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { api, type AiBotsStatus, type AiBurstResult } from '../api'
import { useAuthStore } from '../stores/auth'
import { useUiStore } from '../stores/ui'
import { formatNumber, formatTime } from '../utils/format'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'

const auth = useAuthStore()
const ui = useUiStore()
const can = (perm: string) => auth.can(perm)
const notify = (text: string, kind: 'ok' | 'error' = 'ok') => ui.notify(text, kind)

const GAME_LABELS: Record<string, string> = {
  ddzz: '斗地主',
  mahjong: '欢乐麻将',
  slot: '幸运老虎机',
  roulette: '幸运轮盘',
  lottery: '幸运双色球',
  blackjack: '21 点',
  baccarat: '经典百家乐',
  holdem: '德州扑克'
}

const ALL_GAMES = Object.keys(GAME_LABELS)
const SKIP_LABELS: Record<string, string> = {
  UNAVAILABLE: '游戏未开放',
  NO_PLAYER: '暂无可用玩家',
  NOT_READY: '当前未开放下注',
  LIMIT: '已达本期限额',
  NO_FUNDS: '可用余额不足',
  REJECTED: '操作未通过游戏规则校验',
  ERROR: '执行异常'
}

const STYLE_LABELS: Record<string, string> = {
  CONSERVATIVE: '稳健',
  NORMAL: '均衡',
  BOLD: '激进'
}

const status = ref<AiBotsStatus | null>(null)
const loading = ref(false)
const saving = ref(false)
const bursting = ref(false)
const rebalancing = ref(false)
const lastBurst = ref<AiBurstResult | null>(null)
const adding = ref(false)
const onlyOnline = ref(false)

const form = reactive({
  enabled: true,
  disguiseTables: true,
  targetOnline: 12,
  activityLevel: 'NORMAL' as 'LOW' | 'NORMAL' | 'HIGH',
  enabledGames: [...ALL_GAMES]
})

const newBot = reactive({
  nickname: '',
  style: 'NORMAL' as 'CONSERVATIVE' | 'NORMAL' | 'BOLD',
  preferredGames: ['ddzz', 'mahjong', 'slot', 'roulette'] as string[]
})

const canManage = computed(() => can('system:config'))
const running = computed(() => status.value?.config.enabled && status.value.config.targetOnline > 0
  && status.value.config.enabledGames.length > 0)
const kpis = computed<KpiItem[]>(() => {
  const data = status.value
  if (!data) return []
  const auto = running.value && data.schedulerEnabled !== false
  return [
    {
      label: '运行状态',
      value: !running.value ? '已暂停' : auto ? '运行中' : '仅手动',
      tone: auto ? 'win' : 'muted',
      sub: running.value && data.config.disguiseTables ? '牌桌伪装真人已开启' : '牌桌显示机器人标识'
    },
    {
      label: '当前在线 AI',
      value: formatNumber(data.onlineBots),
      tone: 'gold',
      sub: `目标在线 ${data.config.targetOnline} 人`
    },
    {
      label: 'AI 玩家池',
      value: `${formatNumber(data.activeBots)} / ${formatNumber(data.totalBots)}`,
      sub: '已启用 / 总计账号'
    },
    {
      label: '本次启动已模拟',
      value: formatNumber(data.totalSimulatedRounds),
      sub: `待续局 ${data.pendingHands ?? 0}`
    }
  ]
})
const dirty = computed(() => {
  const saved = status.value?.config
  return !!saved && (form.enabled !== saved.enabled || form.disguiseTables !== saved.disguiseTables
    || form.activityLevel !== saved.activityLevel || form.targetOnline !== saved.targetOnline
    || ALL_GAMES.some(game => saved.enabledGames.includes(game) !== form.enabledGames.includes(game)))
})
const burstMessage = computed(() => {
  switch (lastBurst.value?.status) {
    case 'BUSY': return '已有模拟任务在运行，请稍后再试'
    case 'PAUSED': return '模拟已暂停'
    case 'TABLES_ONLY': return '多人牌桌在有玩家等待时自动补位'
    default: return `本轮已执行 ${lastBurst.value?.executedActions ?? 0} 次`
  }
})

const filteredBots = computed(() => {
  if (!status.value) return []
  return onlyOnline.value ? status.value.bots.filter((b) => b.online) : status.value.bots
})

function syncForm(data: AiBotsStatus) {
  form.enabled = data.config.enabled
  form.disguiseTables = data.config.disguiseTables
  form.targetOnline = data.config.targetOnline
  form.activityLevel = data.config.activityLevel
  form.enabledGames = [...data.config.enabledGames]
}

async function loadStatus() {
  if (loading.value || saving.value) return
  loading.value = true
  try {
    const data = await api<AiBotsStatus>('/api/admin/bots/status')
    if (!dirty.value) syncForm(data)
    status.value = data
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

function toggleGame(code: string) {
  const idx = form.enabledGames.indexOf(code)
  if (idx >= 0) {
    form.enabledGames.splice(idx, 1)
  } else {
    form.enabledGames.push(code)
  }
}

function toggleNewBotGame(code: string) {
  const idx = newBot.preferredGames.indexOf(code)
  if (idx >= 0) {
    newBot.preferredGames.splice(idx, 1)
  } else {
    newBot.preferredGames.push(code)
  }
}

async function saveConfig() {
  saving.value = true
  try {
    const data = await api<AiBotsStatus>('/api/admin/bots/config', {
      method: 'PUT',
      body: JSON.stringify({
        enabled: form.enabled,
        disguiseTables: form.disguiseTables,
        targetOnline: Number(form.targetOnline),
        activityLevel: form.activityLevel,
        enabledGames: form.enabledGames
      })
    })
    status.value = data
    syncForm(data)
    lastBurst.value = null
    notify('AI 模拟玩家配置已保存并立即生效')
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    saving.value = false
  }
}

async function runBurst() {
  if (bursting.value) return
  bursting.value = true
  try {
    lastBurst.value = await api<AiBurstResult>('/api/admin/bots/burst', { method: 'POST' })
    await loadStatus()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    bursting.value = false
  }
}

async function rebalance() {
  if (rebalancing.value) return
  rebalancing.value = true
  try {
    const res = await api<{ toppedUp: number; onlineBots: number }>(
      '/api/admin/bots/rebalance',
      { method: 'POST' }
    )
    notify(`队列已重排，当前在线 ${res.onlineBots} 名，已为 ${res.toppedUp} 名 AI 补足筹码`)
    await loadStatus()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    rebalancing.value = false
  }
}

async function addPersona() {
  if (!newBot.nickname.trim()) {
    notify('请填写 AI 玩家昵称', 'error')
    return
  }
  adding.value = true
  try {
    await api('/api/admin/bots/personas', {
      method: 'POST',
      body: JSON.stringify({
        nickname: newBot.nickname.trim(),
        style: newBot.style,
        preferredGames: newBot.preferredGames
      })
    })
    newBot.nickname = ''
    notify('已新增 AI 模拟玩家')
    await loadStatus()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    adding.value = false
  }
}

async function toggleBotActive(userId: string, nextActive: boolean) {
  try {
    await api(`/api/admin/bots/personas/${userId}/active?active=${nextActive}`, { method: 'POST' })
    notify(nextActive ? '已启用该 AI 玩家' : '已暂停该 AI 玩家')
    await loadStatus()
  } catch (e) {
    notify(e instanceof Error ? e.message : String(e), 'error')
  }
}

onMounted(loadStatus)
defineExpose({ reload: loadStatus })
</script>

<template>
  <div class="tab-stack">
    <KpiStrip v-if="status || loading" :items="kpis" :loading="loading && !status" />

    <section class="card">
      <header class="card-head">
        <h3>AI 模拟调度配置</h3>
        <div class="head-actions">
          <button type="button" class="btn mini" :disabled="loading" @click="loadStatus">刷新</button>
          <button
            v-if="canManage"
            type="button"
            class="btn mini"
            :disabled="bursting || rebalancing || saving || !running"
            @click="runBurst"
          >
            {{ bursting ? '模拟中…' : '立即模拟一轮' }}
          </button>
          <button v-if="canManage" type="button" class="btn mini" :disabled="bursting || rebalancing || saving" @click="rebalance">重排在线 & 补币</button>
        </div>
      </header>

      <div v-if="lastBurst" class="burst-result" role="status">
        <strong>{{ burstMessage }}</strong>
        <span v-for="(count, code) in lastBurst.byGame" :key="code">{{ GAME_LABELS[code] ?? code }} × {{ count }}</span>
        <span v-for="(reason, code) in lastBurst.skippedByGame" :key="code" class="skipped">
          {{ GAME_LABELS[code] ?? code }} · {{ SKIP_LABELS[reason] ?? reason }}
        </span>
      </div>

      <div class="config-grid">
        <label class="switch-row">
          <input v-model="form.enabled" type="checkbox" :disabled="!canManage" />
          <div>
            <strong>启用 AI 模拟玩家</strong>
            <small>自动刷新大厅在线人数，并按人类节奏游玩已开启的各款游戏</small>
          </div>
        </label>

        <label class="switch-row">
          <input v-model="form.disguiseTables" type="checkbox" :disabled="!canManage" />
          <div>
            <strong>多人牌桌伪装真人</strong>
            <small>斗地主、欢乐麻将匹配桌补位 AI 使用真实昵称、隐藏机器人标签并模拟真人思考耗时（练习模式不受影响）</small>
          </div>
        </label>

        <div class="field-row">
          <label>
            <span>目标在线人数（{{ form.targetOnline }} 人）</span>
            <input
              v-model.number="form.targetOnline"
              type="range"
              min="0"
              max="64"
              step="1"
              :disabled="!canManage"
            />
          </label>

          <label>
            <span>模拟活跃度</span>
            <select v-model="form.activityLevel" :disabled="!canManage">
              <option value="LOW">低速（偶尔下注）</option>
              <option value="NORMAL">正常（自然节奏）</option>
              <option value="HIGH">活跃（高频热闹）</option>
            </select>
          </label>
        </div>

        <div class="games-section">
          <span class="sec-label">参与模拟的游戏</span>
          <div class="game-chips">
            <button
              v-for="code in ALL_GAMES"
              :key="code"
              type="button"
              class="game-chip"
              :aria-pressed="form.enabledGames.includes(code)"
              :class="{ on: form.enabledGames.includes(code) }"
              :disabled="!canManage"
              @click="toggleGame(code)"
            >
              <strong>{{ GAME_LABELS[code] }}</strong>
              <small v-if="status">
                在线 {{ status.onlineByGame[code] ?? 0 }} ·
                <template v-if="code === 'ddzz' || code === 'mahjong'">牌桌补位</template>
                <template v-else>已模拟 {{ status.roundsByGame[code] ?? 0 }}</template>
              </small>
            </button>
          </div>
        </div>

        <div v-if="canManage" class="save-bar">
          <button type="button" class="btn primary" :disabled="saving || loading || bursting || rebalancing" @click="saveConfig">
            {{ saving ? '保存中…' : '保存配置' }}
          </button>
          <span v-if="dirty" class="tip">有未保存的更改，模拟仍使用已保存的配置</span>
          <span v-else-if="status?.config.updatedBy" class="tip">
            最近更新：{{ status.config.updatedBy }}
          </span>
        </div>
      </div>
    </section>

    <section v-if="canManage" class="card">
      <header class="card-head">
        <h3>新增自定义 AI 玩家</h3>
      </header>
      <div class="add-row">
        <input
          v-model="newBot.nickname"
          type="text"
          maxlength="24"
          placeholder="输入自然昵称（如：林深见鹿、阿明不熬夜）"
        />
        <select v-model="newBot.style">
          <option value="CONSERVATIVE">稳健风格</option>
          <option value="NORMAL">均衡风格</option>
          <option value="BOLD">激进风格</option>
        </select>
        <button type="button" class="btn primary" :disabled="adding" @click="addPersona">
          {{ adding ? '创建中…' : '添加 AI 玩家' }}
        </button>
      </div>
      <div class="mini-games">
        <span>偏好游戏：</span>
        <button
          v-for="code in ALL_GAMES"
          :key="code"
          type="button"
          class="mini-chip"
          :aria-pressed="newBot.preferredGames.includes(code)"
          :class="{ on: newBot.preferredGames.includes(code) }"
          @click="toggleNewBotGame(code)"
        >
          {{ GAME_LABELS[code] }}
        </button>
      </div>
    </section>

    <section class="card">
      <header class="card-head">
        <h3>AI 玩家名册（{{ filteredBots.length }}）</h3>
        <label class="inline-check">
          <input v-model="onlyOnline" type="checkbox" />
          <span>仅看当前在线</span>
        </label>
      </header>

      <div v-if="status && filteredBots.length" class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>昵称</th>
              <th>状态</th>
              <th>当前游戏</th>
              <th>对局风格</th>
              <th>虚拟蛙币</th>
              <th>已模拟局数</th>
              <th>最近完成</th>
              <th>偏好游戏</th>
              <th v-if="canManage">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="bot in filteredBots" :key="bot.userId">
              <td>
                <strong>{{ bot.nickname }}</strong>
                <small class="sub-id">{{ bot.username }}</small>
              </td>
              <td>
                <span class="pill" :class="bot.online ? 'on' : bot.active ? 'idle' : 'off'">
                  {{ bot.online ? '在线' : bot.active ? '休息中' : '已停用' }}
                </span>
              </td>
              <td>
                {{ bot.currentGame ? GAME_LABELS[bot.currentGame] ?? bot.currentGame : '—' }}
                <small v-if="bot.pendingGame" class="sub-id">{{ GAME_LABELS[bot.pendingGame] ?? bot.pendingGame }} · 待续局</small>
              </td>
              <td>{{ STYLE_LABELS[bot.style] ?? bot.style }}</td>
              <td class="tabular">{{ formatNumber(bot.coin) }}</td>
              <td class="tabular">{{ formatNumber(bot.roundsPlayed) }}</td>
              <td>
                {{ bot.lastGame ? GAME_LABELS[bot.lastGame] ?? bot.lastGame : '—' }}
                <small v-if="bot.lastActionAt" class="sub-id tabular">{{ formatTime(bot.lastActionAt) }}</small>
              </td>
              <td class="pref-cell">
                {{ bot.preferredGames.map((g) => GAME_LABELS[g] ?? g).join('、') }}
              </td>
              <td v-if="canManage">
                <button
                  type="button"
                  class="btn mini"
                  @click="toggleBotActive(bot.userId, !bot.active)"
                >
                  {{ bot.active ? '暂停' : '启用' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">暂无匹配的 AI 玩家记录</p>
    </section>
  </div>
</template>

<style scoped>
.tab-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.config-grid {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.burst-result {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px 16px;
  margin-bottom: 14px;
  padding: 10px 14px;
  border-left: 3px solid var(--accent-gold, #d4af37);
  background: rgba(212, 175, 55, .06);
  color: var(--text-primary);
  font-size: 13px;
}

.burst-result .skipped { color: var(--text-secondary); }

.switch-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.02);
  cursor: pointer;
}

.switch-row input {
  margin-top: 3px;
}

.switch-row strong {
  display: block;
  font-size: 13.5px;
  color: var(--text-primary);
}

.switch-row small {
  display: block;
  margin-top: 3px;
  font-size: 12px;
  color: var(--text-muted);
}

.field-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 14px;
}

.field-row label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12.5px;
  color: var(--text-muted);
}

.field-row select {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated, #15181d);
  color: var(--text-primary);
}

.games-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sec-label {
  font-size: 12.5px;
  color: var(--text-muted);
}

.game-chips {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(165px, 1fr));
  gap: 8px;
}

.game-chip {
  text-align: left;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.02);
  color: var(--text-muted);
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}

.game-chip.on {
  border-color: rgba(212, 175, 55, 0.55);
  background: rgba(212, 175, 55, 0.1);
  color: var(--text-primary);
}

.game-chip strong {
  display: block;
  font-size: 13px;
}

.game-chip small {
  display: block;
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--text-secondary);
}

.game-chip.on small { color: var(--text-secondary); }
.switch-row input, .inline-check input, .field-row input { accent-color: var(--accent-gold); }

.save-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
}

.add-row {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.add-row input {
  flex: 1;
  min-width: 220px;
  padding: 8px 12px;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated, #15181d);
  color: var(--text-primary);
}

.add-row select {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-elevated, #15181d);
  color: var(--text-primary);
}

.mini-games {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 10px;
  font-size: 12px;
  color: var(--text-muted);
}

.mini-chip {
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-muted);
  font-size: 12px;
  cursor: pointer;
}

.mini-chip.on {
  border-color: rgba(212, 175, 55, 0.6);
  background: rgba(212, 175, 55, 0.14);
  color: var(--text-primary);
}

.inline-check {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--text-muted);
  cursor: pointer;
}

.table-wrap {
  overflow-x: auto;
}

.data-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.data-table th,
.data-table td {
  padding: 9px 10px;
  border-bottom: 1px solid var(--border-subtle);
  text-align: left;
  white-space: nowrap;
}

.data-table th {
  font-size: 12px;
  color: var(--text-muted);
  font-weight: 500;
}

.sub-id {
  display: block;
  font-size: 11px;
  color: var(--text-muted);
}

.pref-cell {
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
}

.pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11.5px;
}

.pill.on {
  background: rgba(46, 204, 113, 0.16);
  color: #5ee69a;
}

.pill.idle {
  background: rgba(255, 255, 255, 0.08);
  color: var(--text-muted);
}

.pill.off {
  background: rgba(231, 76, 60, 0.16);
  color: #f28b82;
}
</style>
