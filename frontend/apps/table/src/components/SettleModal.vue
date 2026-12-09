<script setup lang="ts">
import { WzCoinBadge, WzIcon } from '@wz/ui'

export interface SettleRow {
  seat: number
  nickname: string | null
  role: string
  delta: number
  self: boolean
  win: boolean
}

defineProps<{
  open: boolean
  didWin: boolean
  isLandlord: boolean
  landlordWon: boolean
  baseScore: number
  coin: number
  multiplier: number
  bombCount: number
  springTag: string
  hasServerSeed: boolean
  rows: SettleRow[]
}>()

const emit = defineEmits<{
  ready: []
  verify: []
  hide: []
  leave: []
}>()
</script>

<template>
  <div v-if="open" class="tbl-overlay">
    <div class="tbl-modal settle" :class="{ win: didWin }">
      <div class="settle-crest" :class="{ win: didWin }">
        <WzIcon :name="didWin ? 'trophy' : 'spade'" :size="24" />
      </div>
      <p class="eyebrow">{{ didWin ? '本局获胜' : '本局落败' }}</p>
      <h2>{{ didWin ? '你赢了' : '你输了' }}</h2>
      <p class="tbl-modal-sub">
        {{ isLandlord ? '地主' : '农民' }}身份 · {{ landlordWon ? '地主获胜' : '农民获胜' }}
      </p>

      <div class="settle-chips tabular">
        <span>底注 {{ baseScore }}</span>
        <WzCoinBadge :value="coin" compact />
        <span>倍数 ×{{ multiplier }}</span>
        <span v-if="bombCount">炸弹 {{ bombCount }}</span>
        <span v-if="springTag" class="spring">{{ springTag }}</span>
      </div>

      <ul class="settle-list">
        <li v-for="row in rows" :key="row.seat" :class="{ self: row.self, win: row.win }">
          <span class="who">
            {{ row.nickname }}
            <em>{{ row.role }}{{ row.self ? ' · 我' : '' }}</em>
          </span>
          <span class="pts tabular" :class="{ minus: row.delta < 0 }">
            {{ row.delta > 0 ? '+' : '' }}{{ row.delta }}
          </span>
        </li>
      </ul>

      <div class="settle-actions">
        <button class="tbl-btn primary wide" type="button" @click="emit('ready')">再来一局</button>
        <button v-if="hasServerSeed" class="tbl-btn ghost wide" type="button" @click="emit('verify')">一键验牌</button>
        <button class="tbl-btn ghost wide" type="button" @click="emit('hide')">查看牌桌</button>
        <button class="tbl-btn ghost wide" type="button" @click="emit('leave')">返回大厅</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.settle-crest {
  width: 54px;
  height: 54px;
  margin: 0 auto 12px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(255, 93, 108, 0.35);
  background: rgba(255, 93, 108, 0.12);
  color: #ff9ba4;
}

.settle-crest.win {
  border-color: rgba(245, 196, 105, 0.65);
  background: radial-gradient(circle, rgba(245, 196, 105, 0.28), rgba(245, 196, 105, 0.08));
  color: var(--accent-gold-hi);
  animation: wz-win-burst 1.6s ease infinite;
}

.settle.win {
  border-color: var(--border-win);
  box-shadow: 0 0 46px rgba(46, 229, 157, 0.2), var(--shadow-lg);
}

.settle.win h2 {
  color: var(--accent-win);
}

.settle:not(.win) h2 {
  color: #ff9ba4;
}

.settle-chips {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin-bottom: 16px;
}

.settle-chips > span {
  padding: 4px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  color: var(--text-secondary);
  font-size: 12px;
}

.settle-chips > span.spring {
  border-color: var(--border-gold);
  color: var(--accent-gold-hi);
}

.settle-list {
  margin: 0 0 18px;
  padding: 0;
  list-style: none;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  overflow: hidden;
  text-align: left;
}

.settle-list li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 11px 14px;
  border-bottom: 1px solid var(--border-subtle);
  font-size: 13px;
}

.settle-list li:last-child {
  border-bottom: 0;
}

.settle-list li.self {
  background: rgba(245, 196, 105, 0.08);
}

.who em {
  margin-left: 6px;
  font-style: normal;
  color: var(--text-muted);
  font-size: 11.5px;
}

.pts {
  color: var(--accent-win);
  font-weight: 800;
}

.pts.minus {
  color: var(--accent-loss);
}

.settle-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
</style>
