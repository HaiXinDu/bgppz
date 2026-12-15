<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import { api, type HandRow, type ReplayResult } from '../api'
import { can } from '../composables/useAdminSession'
import { notify } from '../composables/useToast'
import { actionLabel, cardRed, cardText, formatTime, playSourceLabel, replaySeatLabel, statusLabel } from '../utils/format'

const props = defineProps<{
  hands: HandRow[]
  handTotal: number
  handOffset: number
  pageSize: number
  initialHandId: string
}>()

const emit = defineEmits<{
  loadPage: [offset: number]
}>()

const manualId = ref(props.initialHandId)
const replay = ref<ReplayResult | null>(null)
const replaying = ref(false)
const replayCardRef = ref<HTMLElement | null>(null)
let replaySequence = 0

async function openReplay(handId: string) {
  const cleanId = handId.trim()
  if (!cleanId) return
  if (!can('hand:replay')) {
    notify('没有对局复盘权限', 'error')
    return
  }
  manualId.value = cleanId
  const sequence = ++replaySequence
  replaying.value = true
  try {
    const result = await api<ReplayResult>(`/api/admin/hands/${encodeURIComponent(cleanId)}/replay`)
    if (sequence !== replaySequence) return
    replay.value = result
    await nextTick()
    replayCardRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } catch (e) {
    if (sequence !== replaySequence) return
    replay.value = null
    notify(e instanceof Error ? e.message : String(e), 'error')
  } finally {
    if (sequence === replaySequence) replaying.value = false
  }
}

watch(
  () => props.initialHandId,
  (next) => {
    if (next) void openReplay(next)
  },
  { immediate: true }
)
</script>

<template>
  <div class="tab-stack">
    <section class="card">
      <header class="card-head">
        <h3>历史牌局列表</h3>
        <div class="filters">
          <input v-model="manualId" placeholder="输入局号 ID 直接复盘" @keyup.enter="openReplay(manualId)" />
          <button type="button" class="btn primary" :disabled="replaying" @click="openReplay(manualId)">
            {{ replaying ? '加载中…' : '调取复盘' }}
          </button>
        </div>
      </header>

      <div v-if="hands.length" class="table-wrap">
        <table class="tabular">
          <thead>
            <tr>
              <th>局号</th>
              <th>桌号 / 轮次</th>
              <th>底分 · 倍数</th>
              <th>策略命中</th>
              <th>开始时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in hands" :key="row.id">
              <td class="mono">#{{ row.id }}</td>
              <td>{{ row.table_id }} · 第 {{ row.round_no }} 局</td>
              <td>{{ row.base_score }} · ×{{ row.multiplier }}</td>
              <td>
                <span class="tag" :class="row.synthetic_count > 0 ? 'warn' : 'muted'">
                  {{ row.synthetic_count > 0 ? `${row.synthetic_count} 席` : '纯随机' }}
                </span>
              </td>
              <td>{{ formatTime(row.started_at) }}</td>
              <td>
                <button
                  v-if="can('hand:replay')"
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
      <p v-else class="empty">暂无对局记录</p>

      <div v-if="handTotal > 0" class="pager tabular">
        <button type="button" class="btn mini" :disabled="handOffset <= 0" @click="emit('loadPage', Math.max(0, handOffset - pageSize))">
          上一页
        </button>
        <span>{{ handOffset + 1 }}–{{ Math.min(handTotal, handOffset + pageSize) }} / {{ handTotal }}</span>
        <button type="button" class="btn mini" :disabled="handOffset + pageSize >= handTotal" @click="emit('loadPage', handOffset + pageSize)">
          下一页
        </button>
      </div>
    </section>

    <section v-if="replay" ref="replayCardRef" class="card replay-card">
      <header class="card-head">
        <h3>局号 #{{ replay.handId }} 完整复盘（桌号 {{ replay.tableId }} · 第 {{ replay.roundNo }} 局）</h3>
        <span class="tag" :title="replay.status">{{ statusLabel(replay.status) }}</span>
      </header>

      <div class="seed-box mono">
        <div><span>Commit</span><code>{{ replay.commit }}</code></div>
        <div><span>Seed</span><code>{{ replay.seed }}</code></div>
      </div>

      <div class="hands-box">
        <div v-for="(cards, sIdx) in replay.hands" :key="sIdx" class="seat-row">
          <div class="seat-title">
            <strong>{{ replaySeatLabel(sIdx, replay) }}</strong>
            <span v-if="sIdx === replay.landlordSeat" class="tag warn">地主</span>
          </div>
          <div class="cards-wrap">
            <span v-for="c in cards" :key="c" class="mini-card" :class="{ red: cardRed(c) }">{{ cardText(c) }}</span>
          </div>
        </div>
        <div class="seat-row">
          <div class="seat-title"><strong>底牌</strong></div>
          <div class="cards-wrap">
            <span v-for="c in replay.bottom" :key="c" class="mini-card" :class="{ red: cardRed(c) }">{{ cardText(c) }}</span>
          </div>
        </div>
      </div>

      <div v-if="replay.swaps.length" class="swaps-box">
        <h4>策略置换明细（{{ replay.swaps.length }} 次）</h4>
        <div class="swap-list">
          <span v-for="(sw, idx) in replay.swaps" :key="idx" class="tag warn">
            座位 {{ sw.targetSeat + 1 }} {{ cardText(sw.targetOut) }} ⇄ {{ sw.donorSeat >= 0 ? `座位 ${sw.donorSeat + 1}` : '底牌' }} {{ cardText(sw.donorIn) }}
          </span>
        </div>
      </div>

      <div class="timeline-box">
        <h4>出牌流水时间线</h4>
        <div v-if="replay.actions.length" class="table-wrap">
          <table class="tabular">
            <thead><tr><th>#</th><th>座位</th><th>动作</th><th>来源</th><th>时间</th></tr></thead>
            <tbody>
              <tr v-for="a in replay.actions" :key="a.seq">
                <td>{{ a.seq }}</td>
                <td>{{ replaySeatLabel(a.seatNo, replay) }}</td>
                <td>{{ actionLabel(a) }}</td>
                <td><span class="tag muted" :title="a.source">{{ playSourceLabel(a.source) }}</span></td>
                <td>{{ formatTime(a.createdAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无出牌流水</p>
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

.replay-card {
  display: flex;
  flex-direction: column;
  gap: 14px;
  border-color: var(--border-gold);
}

.seed-box {
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 11.5px;
}

.seed-box div {
  display: flex;
  gap: 10px;
}

.seed-box span {
  width: 64px;
  flex: none;
  color: var(--text-muted);
}

.seed-box code {
  flex: 1;
  word-break: break-all;
  color: var(--accent-win);
}

.hands-box {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.seat-row {
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.seat-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  font-size: 12.5px;
}

.cards-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 3px;
}

.swaps-box h4,
.timeline-box h4 {
  margin: 0 0 8px;
  font-size: 13px;
  color: var(--accent-gold-hi);
}

.swap-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
</style>
