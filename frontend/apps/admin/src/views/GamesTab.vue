<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { WzIcon, WzModal } from '@wz/ui'
import { api, type AdminGameItem } from '../api'
import GameRulesPanel from '../components/GameRulesPanel.vue'
import KpiStrip, { type KpiItem } from '../components/ui/KpiStrip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import { formatNumber } from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const games = ref<AdminGameItem[]>([])
const loading = ref(false)
const filter = reactive({ keyword: '', status: 'ALL' as 'ALL' | 'OPEN' | 'MAINTENANCE' | 'SOON' })

const rulesGame = ref<AdminGameItem | null>(null)
const editingGame = ref<AdminGameItem | null>(null)
const gameForm = reactive({ enabled: true, minBet: 10, maxBet: 500, maxPayout: 100000 })
const gameError = ref('')
const gameBusy = ref(false)

const activeCount = computed(() => games.value.filter((g) => g.enabled && !g.comingSoon).length)
const totalBet = computed(() => games.value.reduce((s, g) => s + g.totalBet, 0))
const totalPayout = computed(() => games.value.reduce((s, g) => s + g.totalPayout, 0))
const houseNet = computed(() => games.value.reduce((s, g) => s + g.houseNet, 0))

const kpis = computed<KpiItem[]>(() => [
  {
    label: '已开放玩法',
    value: `${activeCount.value} / ${games.value.length}`,
    sub: `${games.value.filter((g) => !g.enabled && !g.comingSoon).length} 款维护中`
  },
  {
    label: '累计总下注',
    value: formatNumber(totalBet.value),
    sub: `累计参与 ${formatNumber(games.value.reduce((s, g) => s + g.rounds, 0))} 笔`
  },
  {
    label: '累计总派奖',
    value: formatNumber(totalPayout.value),
    sub: `综合 RTP ${totalBet.value > 0 ? ((totalPayout.value / totalBet.value) * 100).toFixed(1) : '0.0'}%`
  },
  {
    label: '平台净损益',
    value: `${houseNet.value > 0 ? '+' : ''}${formatNumber(houseNet.value)}`,
    tone: houseNet.value >= 0 ? 'win' : 'loss',
    sub: '总下注减总派奖'
  }
])

const filteredGames = computed(() => {
  const kw = filter.keyword.trim().toLowerCase()
  return games.value.filter((g) => {
    const matchKw =
      !kw ||
      g.name.toLowerCase().includes(kw) ||
      g.gameCode.toLowerCase().includes(kw) ||
      (g.category || '').toLowerCase().includes(kw)
    const matchStatus =
      filter.status === 'ALL' ||
      (filter.status === 'OPEN' && g.enabled && !g.comingSoon) ||
      (filter.status === 'MAINTENANCE' && !g.enabled && !g.comingSoon) ||
      (filter.status === 'SOON' && g.comingSoon)
    return matchKw && matchStatus
  })
})

async function loadGames() {
  loading.value = true
  try {
    games.value = await api<AdminGameItem[]>('/api/admin/games')
    dashboard.games = games.value
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    loading.value = false
  }
}

function startEditGame(item: AdminGameItem) {
  editingGame.value = item
  gameForm.enabled = item.enabled
  gameForm.minBet = item.minBet
  gameForm.maxBet = item.maxBet
  gameForm.maxPayout = item.maxPayout
  gameError.value = ''
}

function validateGameForm(): string {
  const minBet = Number(gameForm.minBet)
  const maxBet = Number(gameForm.maxBet)
  const maxPayout = Number(gameForm.maxPayout)
  if (!Number.isFinite(minBet) || minBet < 1) return '最小下注需为不小于 1 的整数'
  if (!Number.isFinite(maxBet) || maxBet < minBet || maxBet > 1_000_000) return '最大下注需在 最小下注 ~ 1,000,000 之间'
  if (editingGame.value?.gameCode === 'ddzz' && maxPayout < maxBet * 2) {
    return '斗地主单局赔付上限至少为最高底分的两倍'
  }
  if (!Number.isFinite(maxPayout) || maxPayout < maxBet || maxPayout > 10_000_000) {
    return '单局最高赔付需在 最大下注 ~ 10,000,000 之间'
  }
  return ''
}

async function saveGameConfig() {
  if (!editingGame.value || gameBusy.value) return
  gameError.value = validateGameForm()
  if (gameError.value) return
  gameBusy.value = true
  try {
    await api(`/api/admin/games/${encodeURIComponent(editingGame.value.gameCode)}`, {
      method: 'PUT',
      body: JSON.stringify({
        enabled: gameForm.enabled,
        minBet: Math.trunc(Number(gameForm.minBet)),
        maxBet: Math.trunc(Number(gameForm.maxBet)),
        maxPayout: Math.trunc(Number(gameForm.maxPayout))
      })
    })
    ui.notify(`已更新「${editingGame.value.name}」配置`)
    editingGame.value = null
    await loadGames()
  } catch (e) {
    gameError.value = e instanceof Error ? e.message : String(e)
  } finally {
    gameBusy.value = false
  }
}

function rtpTone(rtp: number): 'win' | 'warn' | 'danger' | 'muted' {
  if (rtp <= 0) return 'muted'
  if (rtp > 105) return 'danger'
  if (rtp > 96) return 'warn'
  return 'win'
}

onMounted(loadGames)

defineExpose({ reload: loadGames })
</script>

<template>
  <div class="view-stack">
    <KpiStrip :items="kpis" :loading="loading && !games.length" :skeleton-count="4" :columns="4" />

    <section class="card">
      <header class="card-head">
        <div>
          <h3>平台游戏目录与流水统计</h3>
          <p class="card-sub">调整游戏开放状态、限额区间及概率规则版本；实时牌桌与期次请前往「实时场控」</p>
        </div>
        <div class="toolbar">
          <div class="seg-tabs">
            <button type="button" class="seg-tab" :class="{ on: filter.status === 'ALL' }" @click="filter.status = 'ALL'">
              全部 <span class="seg-count">{{ games.length }}</span>
            </button>
            <button type="button" class="seg-tab" :class="{ on: filter.status === 'OPEN' }" @click="filter.status = 'OPEN'">
              开放中 <span class="seg-count">{{ activeCount }}</span>
            </button>
            <button type="button" class="seg-tab" :class="{ on: filter.status === 'MAINTENANCE' }" @click="filter.status = 'MAINTENANCE'">
              维护中
            </button>
          </div>

          <input v-model="filter.keyword" class="input" placeholder="搜索游戏名 / 编码" />

          <button
            v-if="auth.canTab('tables')"
            type="button"
            class="btn mini"
            @click="auth.setTab('tables')"
          >
            <WzIcon name="table" :size="13" />
            <span>前往实时场控</span>
          </button>

          <button type="button" class="btn mini" :disabled="loading" @click="loadGames">
            <WzIcon name="refresh" :size="13" />
            <span>刷新</span>
          </button>
        </div>
      </header>

      <div v-if="filteredGames.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>游戏玩法</th>
              <th>开放状态</th>
              <th>下注与赔付限额</th>
              <th class="num" title="入场或初始投注笔数，加倍和加注不重复计数">初投笔数 / 人数</th>
              <th class="num">总下注 / 总派奖</th>
              <th class="num">净损益</th>
              <th class="num">实测 RTP</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="g in filteredGames" :key="g.gameCode">
              <td>
                <strong class="cell-main">{{ g.name }}</strong>
                <span class="cell-sub mono">{{ g.gameCode }} · {{ g.category || '默认' }}</span>
              </td>
              <td>
                <StatusBadge
                  :tone="g.comingSoon ? 'warn' : g.enabled ? 'win' : 'danger'"
                  dot
                >
                  {{ g.comingSoon ? '即将上线' : g.enabled ? '开放中' : '维护中' }}
                </StatusBadge>
              </td>
              <td>
                <span class="cell-main">{{ formatNumber(g.minBet) }} – {{ formatNumber(g.maxBet) }}</span>
                <span class="cell-sub">单局封顶 {{ formatNumber(g.maxPayout) }}</span>
              </td>
              <td class="num">
                <span class="cell-main">{{ formatNumber(g.rounds) }}</span>
                <span class="cell-sub">{{ formatNumber(g.uniquePlayers) }} 人参与</span>
              </td>
              <td class="num">
                <span class="cell-main">{{ formatNumber(g.totalBet) }}</span>
                <span class="cell-sub">派奖 {{ formatNumber(g.totalPayout) }}</span>
              </td>
              <td class="num">
                <span :class="g.houseNet >= 0 ? 'txt-win' : 'txt-loss'">
                  {{ g.houseNet > 0 ? '+' : '' }}{{ formatNumber(g.houseNet) }}
                </span>
              </td>
              <td class="num">
                <StatusBadge :tone="rtpTone(g.actualRtp)">
                  {{ g.actualRtp.toFixed(1) }}%
                </StatusBadge>
              </td>
              <td>
                <div class="row-actions">
                  <button type="button" class="btn mini" @click="rulesGame = g">
                    {{ auth.can('system:config') ? '概率与规则' : '查看规则' }}
                  </button>
                  <button
                    v-if="auth.can('system:config')"
                    type="button"
                    class="btn mini primary"
                    @click="startEditGame(g)"
                  >
                    调整限额
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">{{ loading ? '正在加载游戏目录…' : '暂无匹配的游戏记录' }}</p>
    </section>

    <!-- Game Rules Wide Drawer -->
    <GameRulesPanel
      :open="!!rulesGame"
      :game-code="rulesGame?.gameCode ?? ''"
      :game-name="rulesGame?.name ?? ''"
      @close="rulesGame = null"
    />

    <!-- Edit Bet/Payout Limits Modal -->
    <WzModal
      :open="!!editingGame"
      :title="editingGame ? `调整游戏配置 · ${editingGame.name}` : '调整游戏配置'"
      max-width="520px"
      @close="editingGame = null"
    >
      <form v-if="editingGame" class="limit-form" @submit.prevent="saveGameConfig">
        <p class="notice-gold">
          游戏编码 <code class="mono">{{ editingGame.gameCode }}</code>。关闭「开放游玩」后，玩家大厅将显示为维护中，已在进行中的对局不受影响。
        </p>

        <p v-if="gameError" class="alert" role="alert">{{ gameError }}</p>

        <label class="switch-row">
          <div>
            <strong>开放游玩</strong>
            <small class="tip">控制该游戏是否对玩家开放入口</small>
          </div>
          <input v-model="gameForm.enabled" type="checkbox" class="toggle-input" />
        </label>

        <div class="form-grid">
          <label>
            最小下注
            <input v-model.number="gameForm.minBet" type="number" min="1" />
          </label>
          <label>
            最大下注
            <input v-model.number="gameForm.maxBet" type="number" min="1" />
          </label>
          <label class="wide">
            单局最高赔付
            <input v-model.number="gameForm.maxPayout" type="number" min="1" />
          </label>
        </div>

        <div class="modal-foot">
          <button type="button" class="btn ghost" :disabled="gameBusy" @click="editingGame = null">取消</button>
          <button type="submit" class="btn primary" :disabled="gameBusy">
            {{ gameBusy ? '保存中…' : '保存配置' }}
          </button>
        </div>
      </form>
    </WzModal>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.limit-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  cursor: pointer;
}

.switch-row strong {
  display: block;
  font-size: 13px;
  color: var(--text-primary);
}

.toggle-input {
  appearance: none;
  -webkit-appearance: none;
  width: 36px;
  height: 20px;
  margin: 0;
  position: relative;
  border-radius: 999px;
  border: 1px solid var(--border-default);
  background: rgba(255, 255, 255, 0.06);
  cursor: pointer;
  transition: background var(--dur-base) ease, border-color var(--dur-base) ease;
}

.toggle-input::after {
  content: '';
  position: absolute;
  top: 2px;
  left: 2px;
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: var(--text-muted);
  transition: transform var(--dur-base) var(--ease-snappy), background var(--dur-base) ease;
}

.toggle-input:checked {
  border-color: var(--border-win);
  background: var(--accent-win-soft);
}

.toggle-input:checked::after {
  transform: translateX(16px);
  background: var(--accent-win);
}

.modal-foot {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 6px;
}
</style>
