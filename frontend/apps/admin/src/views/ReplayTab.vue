<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type HandPage, type HandRow, type ReplayResult } from '../api'
import CopyChip from '../components/ui/CopyChip.vue'
import StatusBadge from '../components/ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useDashboardStore } from '../stores/dashboard'
import { useUiStore } from '../stores/ui'
import {
  actionLabel,
  cardRed,
  cardText,
  ddzzModeLabel,
  formatTime,
  playSourceLabel,
  replaySeatLabel,
  statusLabel
} from '../utils/format'

const auth = useAuthStore()
const dashboard = useDashboardStore()
const ui = useUiStore()

const PAGE_SIZE = 12
const hands = ref<HandRow[]>([])
const handTotal = ref(0)
const handOffset = ref(0)
const listLoading = ref(false)

const manualId = ref(dashboard.selectedHandId)
const replay = ref<ReplayResult | null>(null)
const replaying = ref(false)
const replayCardRef = ref<HTMLElement | null>(null)
const timelineSeatFilter = ref<string>('ALL')
const timelineSourceFilter = ref<string>('ALL')
let replaySequence = 0

async function loadHands(offset = 0) {
  listLoading.value = true
  try {
    const page = await api<HandPage>(`/api/admin/hands?limit=${PAGE_SIZE}&offset=${offset}`)
    hands.value = page.items
    handTotal.value = page.total
    handOffset.value = offset
  } catch (e) {
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    listLoading.value = false
  }
}

async function openReplay(handId: string) {
  const cleanId = handId.trim().replace(/^#/, '')
  if (!cleanId) return
  if (!auth.can('hand:replay')) {
    ui.notify('没有对局复盘权限', 'error')
    return
  }
  manualId.value = cleanId
  dashboard.selectedHandId = cleanId
  const sequence = ++replaySequence
  replaying.value = true
  timelineSeatFilter.value = 'ALL'
  timelineSourceFilter.value = 'ALL'
  try {
    const result = await api<ReplayResult>(`/api/admin/hands/${encodeURIComponent(cleanId)}/replay`)
    if (sequence !== replaySequence) return
    replay.value = result
    await nextTick()
    replayCardRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } catch (e) {
    if (sequence !== replaySequence) return
    replay.value = null
    ui.notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    if (sequence === replaySequence) replaying.value = false
  }
}

function isSwappedIn(seatIdx: number, card: string): boolean {
  if (!replay.value?.swaps.length) return false
  return replay.value.swaps.some((sw) => sw.targetSeat === seatIdx && sw.donorIn === card)
}

const filteredActions = computed(() => {
  if (!replay.value) return []
  return replay.value.actions.filter((a) => {
    const matchSeat = timelineSeatFilter.value === 'ALL' || String(a.seatNo) === timelineSeatFilter.value
    const matchSource = timelineSourceFilter.value === 'ALL' || a.source === timelineSourceFilter.value
    return matchSeat && matchSource
  })
})

watch(
  () => dashboard.selectedHandId,
  (next) => {
    if (next && next !== replay.value?.handId) {
      void openReplay(next)
    }
  }
)

onMounted(() => {
  void loadHands(0)
  if (dashboard.selectedHandId) {
    void openReplay(dashboard.selectedHandId)
  }
})

defineExpose({ reload: () => loadHands(handOffset.value) })
</script>

<template>
  <div class="view-stack">
    <section class="card">
      <header class="card-head">
        <div>
          <h3>历史牌局列表</h3>
          <p class="card-sub">共 {{ handTotal }} 局 · 输入局号或点击「复盘」重建整桌发牌与出牌流水</p>
        </div>
        <div class="filters">
          <input
            v-model="manualId"
            class="input tabular"
            placeholder="输入局号 ID 直接复盘"
            @keyup.enter="openReplay(manualId)"
          />
          <button type="button" class="btn primary" :disabled="replaying" @click="openReplay(manualId)">
            {{ replaying ? '加载中…' : '调取复盘' }}
          </button>
          <button type="button" class="btn mini" :disabled="listLoading" @click="loadHands(handOffset)">
            <WzIcon name="refresh" :size="13" />
          </button>
        </div>
      </header>

      <div v-if="hands.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>局号</th>
              <th>桌号 / 轮次</th>
              <th>模式</th>
              <th>底分 · 倍数</th>
              <th>策略命中</th>
              <th>开始时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="row in hands"
              :key="row.id"
              :class="{ clickable: auth.can('hand:replay'), 'active-row': replay?.handId === row.id }"
              @click="auth.can('hand:replay') && openReplay(row.id)"
            >
              <td class="mono"><strong>#{{ row.id }}</strong></td>
              <td>桌 {{ row.table_id }} · 第 {{ row.round_no }} 局</td>
              <td>
                <StatusBadge :tone="row.game_mode === 'NO_SHUFFLE' ? 'gold' : 'muted'">
                  {{ ddzzModeLabel(row.game_mode) }}
                </StatusBadge>
              </td>
              <td>{{ row.base_score }} · ×{{ row.multiplier }}</td>
              <td>
                <StatusBadge :tone="row.synthetic_count > 0 ? 'warn' : 'muted'">
                  {{ row.synthetic_count > 0 ? `命中 ${row.synthetic_count} 席` : '纯随机' }}
                </StatusBadge>
              </td>
              <td>{{ formatTime(row.started_at) }}</td>
              <td @click.stop>
                <button
                  v-if="auth.can('hand:replay')"
                  type="button"
                  class="btn mini primary"
                  :disabled="replaying"
                  @click="openReplay(row.id)"
                >
                  复盘
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">{{ listLoading ? '正在加载牌局列表…' : '暂无对局记录' }}</p>

      <div v-if="handTotal > 0" class="pager tabular">
        <span>显示第 {{ handOffset + 1 }}–{{ Math.min(handTotal, handOffset + PAGE_SIZE) }} 条，共 {{ handTotal }} 条</span>
        <div class="pager-actions">
          <button type="button" class="btn mini" :disabled="handOffset <= 0" @click="loadHands(Math.max(0, handOffset - PAGE_SIZE))">
            上一页
          </button>
          <button type="button" class="btn mini" :disabled="handOffset + PAGE_SIZE >= handTotal" @click="loadHands(handOffset + PAGE_SIZE)">
            下一页
          </button>
        </div>
      </div>
    </section>

    <!-- Visual Replay Workspace -->
    <section v-if="replay" ref="replayCardRef" class="card replay-desk">
      <header class="card-head">
        <div class="replay-head-meta">
          <h3>局号 #{{ replay.handId }} 完整复盘</h3>
          <StatusBadge :tone="replay.gameMode === 'NO_SHUFFLE' ? 'gold' : 'muted'">
            {{ ddzzModeLabel(replay.gameMode) }}
          </StatusBadge>
          <StatusBadge tone="gold">桌号 {{ replay.tableId }} · 第 {{ replay.roundNo }} 局</StatusBadge>
          <StatusBadge :tone="replay.status === 'SETTLED' ? 'win' : 'info'" :title="replay.status">
            {{ statusLabel(replay.status) }}
          </StatusBadge>
          <StatusBadge v-if="replay.swaps.length" tone="warn" dot>
            发生策略换牌 {{ replay.swaps.length }} 次
          </StatusBadge>
        </div>
        <button type="button" class="btn mini ghost" @click="replay = null">收起复盘</button>
      </header>

      <!-- Provably Fair Seed / Commit -->
      <div class="seed-grid">
        <div class="seed-item">
          <span>Server Commit</span>
          <CopyChip :value="replay.commit" label="Commit" truncate />
        </div>
        <div class="seed-item">
          <span>Deal Seed</span>
          <CopyChip :value="replay.seed" label="Seed" truncate />
        </div>
      </div>

      <!-- Visual 4-slot Table Hands -->
      <div class="seats-grid">
        <article v-for="(cards, sIdx) in replay.hands" :key="sIdx" class="seat-panel">
          <header class="seat-head">
            <div>
              <strong>{{ replaySeatLabel(sIdx, replay) }}</strong>
              <span class="seat-sub">座位 {{ sIdx + 1 }} · {{ cards.length }} 张</span>
            </div>
            <div class="seat-tags">
              <StatusBadge v-if="sIdx === replay.landlordSeat" tone="warn">地主</StatusBadge>
              <button
                v-if="auth.can('user:read') && replay.players.find((p) => p.seatNo === sIdx)?.userId"
                type="button"
                class="btn mini ghost"
                @click="dashboard.openUserById(replay.players.find((p) => p.seatNo === sIdx)!.userId!)"
              >
                查玩家
              </button>
            </div>
          </header>
          <div class="cards-wrap">
            <span
              v-for="(c, idx) in cards"
              :key="`${c}-${idx}`"
              class="mini-card"
              :class="{ red: cardRed(c), 'swapped-in': isSwappedIn(sIdx, c) }"
              :title="isSwappedIn(sIdx, c) ? '策略换入牌' : undefined"
            >
              {{ cardText(c) }}
            </span>
          </div>
        </article>

        <article class="seat-panel bottom-panel">
          <header class="seat-head">
            <div>
              <strong>三张底牌</strong>
              <span class="seat-sub">归属地主</span>
            </div>
          </header>
          <div class="cards-wrap">
            <span v-for="(c, idx) in replay.bottom" :key="`${c}-${idx}`" class="mini-card" :class="{ red: cardRed(c) }">
              {{ cardText(c) }}
            </span>
          </div>
        </article>
      </div>

      <!-- Swaps Detail -->
      <div v-if="replay.swaps.length" class="swaps-panel">
        <div class="sub-head">
          <h4>策略换牌记录（{{ replay.swaps.length }} 次）</h4>
          <span class="tip">绿色外框手牌为策略换入牌</span>
        </div>
        <div class="swap-list">
          <div v-for="(sw, idx) in replay.swaps" :key="idx" class="swap-pill">
            <span class="tag warn">座位 {{ sw.targetSeat + 1 }}</span>
            <span class="mini-card swapped-out" :class="{ red: cardRed(sw.targetOut) }">{{ cardText(sw.targetOut) }}</span>
            <span class="swap-arrow">⇄</span>
            <span class="tag muted">{{ sw.donorSeat >= 0 ? `座位 ${sw.donorSeat + 1}` : '底牌' }}</span>
            <span class="mini-card swapped-in" :class="{ red: cardRed(sw.donorIn) }">{{ cardText(sw.donorIn) }}</span>
          </div>
        </div>
      </div>

      <!-- Filterable Action Timeline -->
      <div class="timeline-panel">
        <div class="sub-head">
          <h4>出牌流水时间线（{{ filteredActions.length }} / {{ replay.actions.length }} 步）</h4>
          <div class="filters">
            <select v-model="timelineSeatFilter" class="select">
              <option value="ALL">全部座位</option>
              <option v-for="p in replay.players" :key="p.seatNo" :value="String(p.seatNo)">
                {{ replaySeatLabel(p.seatNo, replay) }}
              </option>
            </select>
            <select v-model="timelineSourceFilter" class="select">
              <option value="ALL">全部来源</option>
              <option value="HUMAN">玩家手动</option>
              <option value="BOT">机器人</option>
              <option value="TIMEOUT">超时托管</option>
            </select>
          </div>
        </div>

        <div v-if="filteredActions.length" class="table-wrap">
          <table class="tabular">
            <thead>
              <tr>
                <th>步序</th>
                <th>座位玩家</th>
                <th>动作明细</th>
                <th>触发来源</th>
                <th class="num">时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="a in filteredActions" :key="a.seq">
                <td class="mono">#{{ a.seq }}</td>
                <td>
                  <strong>{{ replaySeatLabel(a.seatNo, replay) }}</strong>
                  <StatusBadge v-if="a.seatNo === replay.landlordSeat" tone="warn" style="margin-left: 6px">地主</StatusBadge>
                </td>
                <td>
                  <span v-if="a.isPass" class="txt-muted">不出</span>
                  <span v-else-if="a.playType === 'BID'" class="txt-gold">{{ actionLabel(a) }}</span>
                  <div v-else class="inline-cards">
                    <span v-for="(c, idx) in a.cards" :key="`${a.seq}-${idx}`" class="mini-card" :class="{ red: cardRed(c) }">
                      {{ cardText(c) }}
                    </span>
                  </div>
                </td>
                <td>
                  <StatusBadge :tone="a.source === 'HUMAN' ? 'info' : a.source === 'TIMEOUT' ? 'warn' : 'muted'">
                    {{ playSourceLabel(a.source) }}
                  </StatusBadge>
                </td>
                <td class="num">{{ formatTime(a.createdAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">当前筛选条件下暂无出牌记录</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.filters {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.active-row td {
  background: rgba(226, 181, 102, 0.08);
}

.replay-desk {
  display: flex;
  flex-direction: column;
  gap: 16px;
  border-color: var(--border-gold);
}

.replay-head-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.seed-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.seed-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  min-width: 0;
}

.seed-item > span {
  flex: none;
  font-size: 11px;
  font-weight: 600;
  color: var(--text-muted);
}

.seats-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.seat-panel {
  padding: 12px 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.seat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.seat-head strong {
  font-size: 13px;
  color: var(--text-primary);
}

.seat-sub {
  margin-left: 8px;
  font-size: 11px;
  color: var(--text-muted);
}

.seat-tags {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.cards-wrap,
.inline-cards {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.swaps-panel,
.timeline-panel {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.sub-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.sub-head h4 {
  margin: 0;
  font-size: 13px;
  color: var(--accent-gold-hi);
}

.swap-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.swap-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.swap-arrow {
  color: var(--accent-gold);
  font-weight: 700;
}

@media (max-width: 900px) {
  .seed-grid,
  .seats-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
