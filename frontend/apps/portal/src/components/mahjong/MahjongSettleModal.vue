<script setup lang="ts">
import { WzBadge, WzButton, WzFairVerifier } from '@wz/ui'
import type { MahjongTableView } from '../../composables/mahjong/types'
import MahjongTile from './MahjongTile.vue'

defineProps<{
  table: MahjongTableView
  busy: boolean
}>()

const emit = defineEmits<{
  ready: []
  collapse: []
  leave: []
}>()
</script>

<template>
  <div class="settle-overlay">
    <div class="settle-modal">
      <div class="settle-head">
        <h3>
          {{
            table.winType === 'DRAW'
              ? '荒庄流局'
              : `${table.seats[table.winnerSeat ?? 0]?.nickname ?? '胜者'} ${table.winType === 'ZIMO' ? '自摸胡' : '点炮胡'} · ×${table.multiplier}`
          }}
        </h3>
        <div v-if="table.fanNames.length" class="fan-tags">
          <WzBadge v-for="f in table.fanNames" :key="f" tone="gold">{{ f }}</WzBadge>
        </div>
      </div>

      <div class="settle-seats">
        <div v-for="s in table.seats" :key="s.seat" class="settle-seat">
          <div class="ss-top">
            <strong>{{ s.nickname ?? `座位 ${s.seat + 1}` }}</strong>
            <span class="tabular" :class="{ win: s.delta > 0, loss: s.delta < 0 }">
              {{ s.delta > 0 ? '+' : '' }}{{ s.delta }}
            </span>
          </div>
          <div class="ss-hand">
            <MahjongTile
              v-for="(t, i) in s.hand"
              :key="i"
              :code="t"
              size="tiny"
            />
          </div>
        </div>
      </div>

      <WzFairVerifier
        v-if="table.seedCommit"
        encoding="hex"
        :seed-commit="table.seedCommit"
        :server-seed="table.serverSeed"
        title="本局麻将牌墙 SHA-256 验算"
      />

      <div class="settle-actions">
        <WzButton variant="primary" :disabled="busy" @click="emit('ready')">再来一局</WzButton>
        <WzButton variant="ghost" @click="emit('collapse')">查看桌面</WzButton>
        <WzButton variant="secondary" :disabled="busy" @click="emit('leave')">返回大厅</WzButton>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* 居中结算遮罩弹窗 */
.settle-overlay {
  position: absolute;
  inset: 0;
  z-index: 25;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(4, 8, 12, 0.72);
  backdrop-filter: blur(8px);
}

.settle-modal {
  width: min(640px, 100%);
  max-height: 90%;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 22px;
  border-radius: 22px;
  border: 1.5px solid rgba(245, 196, 105, 0.55);
  background: radial-gradient(480px 140px at 50% 0%, rgba(245, 196, 105, 0.14), rgba(9, 13, 17, 0.96));
  box-shadow: 0 24px 60px rgba(0, 0, 0, 0.72);
  animation: wz-pop 200ms var(--ease-snappy);
}

.settle-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.settle-head h3 {
  margin: 0;
  font-size: 18px;
  font-weight: 800;
  color: var(--accent-gold-hi);
}

.fan-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.settle-seats {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.settle-seat {
  padding: 10px 12px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.ss-top {
  display: flex;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 12.5px;
}

.ss-top .win {
  color: var(--accent-win);
  font-weight: 700;
}

.ss-top .loss {
  color: var(--accent-loss);
  font-weight: 700;
}

.ss-hand {
  display: flex;
  flex-wrap: wrap;
  gap: 3px;
}

.settle-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

@media (max-width: 640px) {
  .settle-seats {
    grid-template-columns: 1fr;
  }
}
</style>
